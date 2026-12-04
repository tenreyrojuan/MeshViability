# STATUS.md

Estado del proyecto al **04/12/2026**. Rama principal: `main` (`feature/presets-coherentes` se unió con el
PR #1). Última versión publicada: `v1.0.0` (apunta al commit `c1fe5bc`, el último de esa rama).
Cómo trabajar en el código: [`AGENTS.md`](AGENTS.md). Qué hace la app y cómo probarla:
[`meshViability/README.md`](meshViability/README.md); resumen del proyecto en [`README.md`](README.md).

## Resumen

| Área | Estado |
|---|---|
| Mensajería (enviar, recibir, ACK/NAK, estados) | Funciona con nodo simulado; con placas, a validar las correcciones del 03/12/2026 |
| Predicción (balance de enlace, alcance) | Completa, verificada con los valores de referencia; preset en vez de SF/BW sueltos |
| Medición (márgenes, semáforo, gráfico, CSV) | Completa; filtra por nodo B y por preset, pide la distancia real |
| Escritorio por USB | Funciona (probado con Heltec V3, firmware 2.7.26) |
| Android por Bluetooth LE | Compila y se arma el APK de release firmado (03/12/2026); sin validar con un nodo real |
| Release | `v1.0.0`: zip de Windows (carpeta con el `.exe`, sin instalador) y APK de Android firmado |
| iOS | Solo UI común + nodo simulado; no se compila en Windows |
| Tests | 246 tests JVM, todos pasan (corridos en ruta ASCII, ver "Problemas conocidos"; 03/12/2026); los de Android no se pudieron correr |

## Hecho

Release `v1.0.0` (03/12/2026):
- **Escritorio**: `createDistributable` genera una carpeta con `meshViability.exe` y su propio runtime de
  Java; se distribuye en un zip. `desktopApp/build.gradle.kts` declara los módulos `java.instrument` y
  `jdk.unsupported` (salida de `suggestRuntimeModules`). Los instaladores `.msi` o `.exe` necesitan WiX
  Toolset 3.x, que no está instalado.
- **Android**: `assembleRelease` firma el APK con las propiedades `MV_KEYSTORE`, `MV_STORE_PASSWORD`,
  `MV_KEY_ALIAS` y `MV_KEY_PASSWORD` de `~/.gradle/gradle.properties`; sin ellas el release queda sin firmar.
  El keystore está fuera del repo y `*.jks` y `*.keystore` están en el `.gitignore`.
- Se verificó que el `.exe` arranca y que el APK compila, está firmado y pide los permisos de Bluetooth
  correctos. No se probó con una placa conectada.

Correcciones de estabilidad (03/12/2026, revisión de bugs):
- **Bluetooth LE** (`BleTransport`, `BleDiscovery`): el drenado de FromRadio ya no muere tras un timeout de
  GATT; un callback de una operación vencida no completa la siguiente; los callbacks de un gatt viejo se
  ignoran en una reconexión rápida; una conexión con error falla enseguida en vez de esperar 20 s; se
  registran los errores de lectura y el `status` de `onMtuChanged`.
- **Protocolo** (`MeshProtocolTransport`): al conectar el estado deja de ser `Ready` del nodo anterior; un
  `disconnect()` o un `connect()` nuevo durante la conexión no arranca el handshake; un `config_complete`
  tardío no vuelve a `Ready`; si `transport.disconnect()` lanza, el estado queda `Disconnected`; un handshake
  sin `my_info` falla en vez de quedar `Ready(0)`; se registran los paquetes descartados por buffer lleno.
- **Transportes**: `SerialTransport` asigna `Connected` antes de lanzar el lector; el simulado respeta un
  `disconnect()` durante el delay; `MultiTransport` conecta el nodo nuevo aunque falle el corte del anterior;
  el deframer serie busca el próximo inicio de trama byte a byte.
- **Mensajes** (`MessageRepository`): un error de escritura ya no pisa un `DELIVERED`.
- **UI**: los umbrales marcan su error por campo; "Listo" queda deshabilitado mientras haya error; el aviso
  de exportación se borra cuando llega un mensaje o una medición nueva; las etiquetas usan coma decimal.

Valores coherentes con la radio (01/12/2026, rama `feature/presets-coherentes`):
- **Causa del SF7 con Long Fast**: el mapeo del nodo funcionaba; el selector de SF nunca se bloqueaba y
  cualquier toque pisaba el SF del nodo (con el ancho de banda del nodo, una combinación inexistente).
- **Preset** en vez de SF y ancho de banda: tabla verificada con la documentación oficial y el firmware;
  bloqueado con "Informado por el nodo" si hay nodo conectado; manual (Long Fast por defecto) sin nodo.
  Suma Medium Turbo, Lite Fast/Slow y Narrow Fast/Slow (solo docs). Tiny y Very Long Slow quedan fuera:
  con esa radio el nodo queda bloqueado, sin predicción y sus mediciones se descartan (`UNKNOWN_PRESET`).
- **Distancia real entre nodos** (m o km) en Predicción y Medición, con validación. Sin distancia no hay
  margen previsto ni pérdida extra ("Ingresá la distancia para comparar"); antes se usaba 1 km fijo.
- Advertencias: pérdida extra negativa (más de 3 dB mejor que el espacio libre) y RSSI > −50 dBm (SNR
  saturado).
- Cada medición guarda su preset; las de otro preset no se mezclan (`OTHER_PRESET`) y se avisa.
- Factor de ruido con atajos "Típico (6 dB)" y "Heltec V3 (≈ 9 dB)"; rangos válidos en todos los campos.
- Se muestra la frecuencia y el preset con que se calcula, y de dónde salen.
- CSV: columnas `preset_medicion` y `preset`; `distancia_km` vacía si no se ingresó. Números en decimal plano
  (sin `5.0E-4`) y textos de terceros que empiezan con `= + - @` llevan una comilla simple adelante.

Cambios del 03/12/2026 (estimaciones por región y rótulos):
- **Potencia y frecuencia estimadas por región** (ver README): cada valor se rotula "informada", "estimada" o
  "no se pudo estimar: ingresala a mano". Sin nodo, el campo muestra su pista de siempre.
- **Distancia**: se escribe en m o km con coma decimal; se guarda en km, así que cambiar de unidad no cambia el
  cálculo.
- **Medición**: una copia directa de un mensaje que antes llegó retransmitido (mismo id y origen) reemplaza su
  señal; el mensaje no se cuenta dos veces (`MessageRepository`).
- **Transporte**: el framing serie rechaza cabeceras con largo mayor que 512 bytes y busca el próximo inicio de
  trama byte a byte; lo que llega de un medio inactivo se descarta.
- **Medición**: el aviso de descartes nombra también la radio que la app no conoce (`UNKNOWN_PRESET`).
- `formatPlainDecimal` pasó a `domain`: el CSV ya no depende de `ui`.

Cambios del 01/12/2026 (medición con ACKs, commit `00073ad`):
- **Medición con ACKs**: el ACK que manda el nodo B al confirmar un mensaje nuestro trae RSSI/SNR/saltos
  y cuenta como medición ("Nodo B (ACK)"; columna `medido_en` en el CSV). Antes solo contaban los textos
  recibidos, y si el otro nodo solo confirmaba, Medición quedaba vacía.
- Medición dice cuántos paquetes se descartaron aunque no haya ninguno válido.
- El log de RX muestra RSSI/SNR/saltos también en los ACK.

Hasta el commit `ae7bde8`:
- Protocolo Meshtastic sobre USB serie (escritorio) y Bluetooth LE (Android), con nodo simulado.
- Handshake, lista de nodos, config LoRa leída del nodo (SF, BW, potencia, frecuencia).
- Envío unicast/broadcast, recepción con RSSI/SNR/saltos y validez de cada medición.
- Cálculos del enlace (ruido, sensibilidad, L0, Prx, margen, alcance) y semáforo de cuatro niveles.
- Pantallas de Mensajería, Predicción y Medición, previews y exportación a CSV.

Cambios del 30/11/2026 (commit `a1653ed`):
- **Mensajería**: Enter envía y Shift+Enter hace salto de línea; la burbuja muestra la hora de reloj
  (HH:mm) en vez del tiempo de sesión; no se borra lo escrito mientras se envía; no hay doble envío.
- **Estados de entrega**: solo Pendiente → Entregado / Fallido. Timeout de la app de 60 s; un ACK tardío
  del destinatario corrige Fallido a Entregado (antes el primer evento ganaba y quedaba "Fallido" aunque el
  mensaje hubiera llegado). Al perder la conexión, los pendientes pasan a Fallido.
- **Carreras**: el mensaje se registra antes de transmitirlo, así un ACK que llega durante el envío no se
  pierde.
- **Paquetes salientes** con `hop_limit` explícito (antes salían con 0).
- **Transporte**: solo entra lo del medio activo (antes se colaban las respuestas del nodo simulado
  estando conectado a una placa); el simulado deja de responder al desconectarse; al cambiar de nodo se
  borra el historial del anterior.
- **Handshake** con timeout de 30 s y manejo de error al pedir la configuración; reconectar borra los
  datos del nodo anterior.
- **USB serie**: escrituras serializadas con un mutex; el puerto no queda abierto si falla la conexión.
- **Medición**: solo cuentan los paquetes del nodo B elegido; los de otros nodos se descartan
  (`OTHER_NODE`), también en el CSV. La pantalla muestra con qué nodo se mide.
- **Mensajes repetidos** (mismo id y origen) se ignoran.
- **Log del protocolo** por consola (`MeshLog`): conexión, TX, RX con ACK/NAK, y cada cambio de estado
  de un mensaje con su motivo.
- Limpieza: `FakeTransport` pasó a los tests; se borraron archivos sin uso de la plantilla
  (`Platform.kt` y sus `actual`, tests de ejemplo). Esos borrados están en el *stage* de git.

## Problemas conocidos

- **Tests en esta carpeta**: Gradle no encuentra las clases de test por la "ñ" de `3er año`
  (`ClassNotFoundException`). Hay que correrlos desde una copia en ruta ASCII o mover el repo.
- **OneDrive** rompe `build/` (`Cannot snapshot ...: not a regular file`). Borrar las carpetas `build` y
  recompilar; a futuro, sacar el repo de OneDrive.
- **Android**: compila y el APK de release se arma, pero el Bluetooth nunca se probó con un nodo real ni
  hay tests de Android. Probar el APK con un nodo antes de depender de él.
- **BLE, límites que quedan**: tras un timeout de GATT, Android puede seguir marcando la operación como
  ocupada y las siguientes fallan con la app todavía en `Connected`; un callback tardío puede completar la
  operación en curso (Android no lo identifica); los `CoroutineScope` de `BleTransport` y `SerialTransport`
  no tienen un `close()`.
- **`SerialTransport` no tiene test automático** (depende de jSerialComm): probarlo con la placa.
- **Deframer serie**: no distingue un falso frame con largo válido (hasta 512 bytes) dentro del texto de log
  del firmware; resolverlo exigiría un checksum o cambiar el formato.
- **Mediciones de la sesión anterior**: un paquete de la sesión anterior que el colector procesa después de
  que el nuevo handshake fijó la configuración puede guardarse con el preset equivocado (caso teórico).
- **Presets**: Lite, Narrow y Medium Turbo salen solo de la documentación de Meshtastic y no se probaron con
  hardware; Tiny y Very Long Slow no están soportados.
- **Potencia estimada**: no se sabe si el usuario es licenciado (el firmware entonces no recorta a la
  potencia de la región), por lo que la estimación puede quedar por debajo de la real. La frecuencia
  estimada usa el centro de la banda, no el canal que calcula el firmware.
- **Instaladores**: sin WiX Toolset 3.x no se pueden generar `.msi` ni `.exe` instalador; el `.exe` y el APK
  no están firmados por una entidad certificadora (SmartScreen y Play Protect avisan).
- **iOS no verificado** (`Format.ios.kt` usa APIs de Foundation; solo compila en macOS).
- Mientras el nodo no conoce ningún otro nodo, Medición no tiene nodo B y no filtra por origen.
- `MeshLog` (capa de datos) usa `localUtcOffsetMs`, que está en el paquete `ui`. Funciona; conviene
  moverla a un paquete neutro.
- Los tests imprimen el log por consola (no afecta los resultados).

## Próximos pasos

1. Instalar el APK de release en un teléfono y probar el Bluetooth con un nodo: conexión, envío, ACK y que
   la recepción siga después de un rato (es lo que corrige el cambio del drenado de FromRadio).
2. Probar con las dos placas las correcciones del 03/12/2026: entrega/fallo con el log abierto, reconexión,
   cambio entre simulado y placa, medición filtrada por nodo B, medición con ACKs y presets.
3. Mediciones de campo a distintas distancias y exportar los CSV para el informe.
4. Si hace falta un instalador de Windows: instalar WiX Toolset 3.x y correr `packageMsi`.
5. Opcional: sacar el repo de OneDrive y de la ruta con "ñ"; mover `localUtcOffsetMs` fuera de `ui`; que la
   app lea el nombre del canal primario para calcular la frecuencia exacta.
