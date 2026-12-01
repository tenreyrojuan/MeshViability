# AGENTS.md

Guía para agentes de código (y personas) que trabajan en este repositorio. El README de
[`meshViability/README.md`](meshViability/README.md) explica qué hace la app y cómo probarla; este
archivo explica cómo trabajar en el código sin romper nada. El estado actual del proyecto está en
[`STATUS.md`](STATUS.md).

## Qué es

TFI de Comunicación de Datos (UTN-FRT). App Kotlin Multiplatform que habla el protocolo Meshtastic con
nodos LoRa (Heltec V3) y evalúa si un enlace directo A–B es viable: compara la predicción teórica
(ruido, sensibilidad, pérdida de espacio libre, margen) con el RSSI/SNR medidos en cada paquete.

```
Teléfono (app) --Bluetooth--> Nodo A --LoRa--> Nodo B --USB--> Notebook (app de escritorio)
```

## Estructura

El proyecto Gradle está en `meshViability/` (no en la raíz del repo).

| Ruta | Contenido |
|---|---|
| `shared/src/commonMain/.../data/protocol` | `MeshProtocolClient`: handshake, envío, recepción, estado (`MeshState`). |
| `shared/src/commonMain/.../data/transport` | `RadioTransport`, `MultiTransport` (elige el medio activo), `SimulatedNodeTransport`, framing serie. |
| `shared/src/commonMain/.../data/repository` | `MeshRepository` (mensajes, ACK/NAK, timeout), `LinkSettingsRepository` (parámetros, umbrales, nodo B). |
| `shared/src/commonMain/.../data/mapper` | Protobuf de Meshtastic → entidades del dominio. |
| `shared/src/commonMain/.../data/log` | `MeshLog`: registro por consola del protocolo. |
| `shared/src/commonMain/.../domain` | Entidades y cálculos del enlace (`LinkCalculations`, `LinkPrediction`, `LinkMeasurement`). Sin dependencias de plataforma. |
| `shared/src/commonMain/.../ui` | Pantallas Compose + ViewModels (Mensajería, Predicción, Medición), formato, tema, previews. |
| `shared/src/commonMain/proto` | `.proto` de Meshtastic; Wire genera el código Kotlin al compilar. No editar a mano. |
| `shared/src/jvmMain` | `SerialTransport` (USB, jSerialComm). |
| `shared/src/androidMain` | `BleTransport`, `BleDiscovery` (Bluetooth LE). |
| `shared/src/iosMain` | Entrada iOS; sin transporte real (solo nodo simulado). |
| `shared/src/commonTest` | Tests de lógica, protocolo y ViewModels; `FakeTransport` y `TestSession` son los dobles de prueba. |
| `desktopApp`, `androidApp`, `iosApp` | Puntos de entrada de cada plataforma. |

Flujo de datos: `RadioTransport` (bytes) → `MeshProtocolClient` (protobuf, `MeshState`) →
`MeshRepository` (mensajes y estados) → ViewModels (`*Snapshot.toUiState()`, funciones puras) → pantallas.

## Comandos

Todos desde `meshViability/`:

```bash
./gradlew :desktopApp:run                          # app de escritorio
./gradlew :shared:jvmTest                          # tests (ver "Entorno" antes de correrlos)
./gradlew :shared:jvmTest --tests "*MeshRepositoryTest"
./gradlew :desktopApp:compileKotlin                # chequeo rápido de compilación
./gradlew :androidApp:assembleDebug                # APK (necesita SDK de Android: local.properties o ANDROID_HOME)
```

iOS solo compila en macOS.

## Entorno: problemas conocidos

- **Ruta con "ñ" (`3er año`)**: el worker de tests de Gradle no encuentra las clases en Windows
  (`ClassNotFoundException` en todas las clases de test). Compilar y correr la app funciona. Para correr
  los tests, copiar el proyecto (sin `build/`, `.gradle/`, `.kotlin/`) a una ruta solo ASCII y correrlos
  ahí, o mover el repo fuera de esa carpeta.
- **OneDrive**: convierte archivos de `build/` en marcadores en la nube y Gradle falla con
  `Cannot snapshot ...: not a regular file`. Solución: borrar `shared/build` y `desktopApp/build` y
  recompilar. Mejor: repo fuera de OneDrive o "Mantener siempre en este dispositivo".
- `android.overridePathCheck=true` en `gradle.properties` existe por la ruta no ASCII; no sacarlo.

## Convenciones

- **Idioma**: textos de UI, comentarios, mensajes de log y nombres de tests en español (rioplatense).
  Comentarios cortos, en minúscula, que explican el *por qué*. Identificadores de código en inglés salvo
  los tests (`ackTardioDelDestinatarioGanaAlTimeout`).
- **Sin dependencias nuevas** sin necesidad clara. Lo específico de plataforma va con `expect`/`actual`
  (ver `localUtcOffsetMs`).
- **ViewModels**: el estado de pantalla sale de una función pura `Snapshot.toUiState()`; los previews la
  usan sin ViewModel. Lo que dispara una acción (botón, tecla) llama al ViewModel, que valida.
- **Tiempo inyectable**: `now`, `utcOffsetMsAt`, timeouts (`ackTimeoutMs`, `handshakeTimeoutMs`) se
  reciben por constructor para que los tests sean deterministas (`runTest`, `advanceTimeBy`).
- **Logs**: todo evento del protocolo pasa por `MeshLog.log(TAG, ...)` con los tags `CONEXION`, `TX`,
  `RX`, `MENSAJE`, `TRANSPORTE`. Los cambios de estado de un mensaje van por `setStatus` para que queden
  registrados con su motivo.
- **Commits**: mensaje corto en español, en infinitivo o descriptivo ("Exportar la sesión a CSV").

## Reglas del dominio que no hay que romper

- **Estados de un mensaje enviado**: `PENDING` → `DELIVERED` o `FAILED`. No hay estado intermedio.
  - `DELIVERED` en unicast solo con ACK (`Routing.error_reason = NONE`) **del destinatario**; un ACK de
    nuestro nodo o de un repetidor solo dice que salió a la malla. En broadcast vale cualquier ACK.
  - `FAILED` por: NAK (cualquier error), timeout de la app (`ACK_TIMEOUT_MS`), conexión perdida o error
    al escribir al nodo.
  - Un ACK tardío del destinatario pasa `FAILED` → `DELIVERED` (es prueba de entrega). Un error nunca
    pisa un `DELIVERED`. Ver `MeshRepository.appliesTo` y sus tests.
- **El mensaje se registra como `PENDING` antes de transmitirlo**, para que una confirmación que llega
  durante el envío no se pierda.
- **Medición**: miden los textos recibidos (`signalQuality`) y los ACK del destinatario de un mensaje
  propio (`ackSignal`); `linkSample()` elige cuál. Solo cuenta un paquete **directo**
  (hop_start − hop_limit = 0), no MQTT, y **del nodo B** elegido. Lo demás se descarta con su motivo
  (`MeasurementValidity`).
- **Radio coherente**: SF y ancho de banda salen siempre de un `ModemPreset` (no se editan sueltos). Con
  nodo conectado que informa su preset, `LinkSettingsRepository.setPreset` lo rechaza. Cada medición
  guarda su preset (`LinkQuality.preset`) y las de otro preset se descartan (`OTHER_PRESET`).
- **Distancia**: `LinkParameters.distanceKm` es null hasta que el usuario la ingresa; sin distancia no hay
  RSSI esperado, pérdida extra ni margen previsto. Nunca usar un valor por defecto.
- **Paquetes salientes**: `want_ack = true` y `hop_limit` explícito (config del nodo o 3), como las apps
  oficiales.
- **Solo el medio activo habla**: `MultiTransport` descarta lo que llega de otros medios; al cambiar de
  nodo el historial se borra.

## Antes de dar algo por terminado

1. `./gradlew :desktopApp:compileKotlin` compila.
2. Los tests pasan (en ruta ASCII, ver "Entorno"). Todo cambio de lógica trae su test; un bug se
   reproduce primero con un test que falla.
3. Si cambia el comportamiento visible, actualizar `meshViability/README.md` y `STATUS.md`.
4. No tocar `BleTransport` sin poder compilar Android; no editar código generado por Wire.
