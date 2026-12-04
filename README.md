# MeshViability

Trabajo Final Integrador de Comunicación de Datos (UTN-FRT). App Kotlin Multiplatform que habla el
protocolo Meshtastic con nodos LoRa y evalúa si un **enlace directo entre dos nodos es viable**: compara la
predicción teórica (ruido, sensibilidad, pérdida de espacio libre y margen) con el RSSI y el SNR medidos en
cada paquete.

```
Teléfono (app) --Bluetooth--> Nodo A --LoRa--> Nodo B --USB--> Notebook (app de escritorio)
```

Hardware de referencia: Heltec WiFi LoRa 32 V3 (SX1262), región US, preset Long Fast.

## Qué hace

La app tiene tres pantallas:

| Pantalla | Para qué sirve |
|---|---|
| **Mensajería** | Conecta con un nodo, envía mensajes (unicast o broadcast) y muestra su estado: Pendiente, Entregado o Fallido. |
| **Predicción** | Calcula ruido, sensibilidad, pérdida de espacio libre, margen y alcance máximo del balance de enlace, con la distancia real entre los nodos. |
| **Medición** | Toma el RSSI y el SNR de los paquetes recibidos, calcula el margen medido, lo clasifica con un semáforo y lo compara con la predicción. Exporta la sesión a CSV. |

Lo que se tiene en cuenta para que la medición sea confiable:

- Solo cuenta un paquete **directo** (sin repetidores), que no haya llegado por MQTT y que sea **del nodo B** elegido.
- Se mide con los textos que llegan del nodo B y con los **ACK** que el nodo B manda al confirmar un mensaje
  nuestro, así que alcanza con enviarle mensajes aunque del otro lado nadie conteste.
- SF y ancho de banda salen siempre de un **preset de Meshtastic**, nunca sueltos, y las mediciones de otro
  preset no se mezclan.
- Potencia y frecuencia salen del nodo cuando las informa. Si las deduce de la región, la pantalla las rotula
  como **estimadas**. La distancia no tiene valor por defecto: la ingresa el usuario.

Las fórmulas, la tabla de presets y el detalle de cada regla están en [`meshViability/README.md`](meshViability/README.md).

## Descargar

Los instaladores están en [Releases](../../releases):

- **Windows**: `meshViability-<versión>-windows.zip`. Descomprimir y ejecutar `meshViability\meshViability.exe`.
  No hace falta instalar Java. El nodo se conecta por USB (en Windows puede hacer falta el driver USB-serie de la placa).
- **Android**: `meshViability-<versión>-android.apk`. Hay que permitir la instalación de apps desconocidas y
  conceder los permisos de Bluetooth al abrir la app.

Los archivos no están firmados por una entidad certificadora: Windows SmartScreen puede mostrar "Windows
protegió su PC" (Más información, Ejecutar de todas formas) y Android pide confirmar la instalación.

## Probarla sin hardware

En Android o escritorio: **Mensajería → Buscar nodos → "Nodo simulado (sin hardware)"**. El nodo simulado
confirma los mensajes y contesta con un eco con RSSI y SNR calculados a partir del balance teórico. La guía de
prueba pantalla por pantalla, y la preparación de las placas reales, está en
[`meshViability/README.md`](meshViability/README.md).

## Compilar

El proyecto Gradle está en `meshViability/`. Se necesita un JDK reciente (se probó con JDK 21); para Android,
además, el SDK y un `meshViability/local.properties` con `sdk.dir=...`.

```bash
cd meshViability
./gradlew :desktopApp:run                  # app de escritorio
./gradlew :shared:jvmTest                  # tests
./gradlew :androidApp:assembleDebug        # APK de debug
```

Para armar los archivos de un release:

```bash
./gradlew :desktopApp:createDistributable  # carpeta con el .exe (desktopApp/build/compose/binaries/main/app)
./gradlew :androidApp:assembleRelease      # APK firmado (androidApp/build/outputs/apk/release)
```

El APK de release se firma con las propiedades `MV_KEYSTORE`, `MV_STORE_PASSWORD`, `MV_KEY_ALIAS` y
`MV_KEY_PASSWORD` de `~/.gradle/gradle.properties`. Sin ellas el release queda sin firmar. El keystore y sus
contraseñas no se suben al repositorio. Los instaladores `.msi` o `.exe` (`packageMsi`) necesitan además WiX
Toolset 3.x. iOS solo compila en macOS.

Dos problemas conocidos del entorno en Windows: una ruta con caracteres no ASCII (por ejemplo "ñ") hace fallar
los tests de Gradle, y OneDrive rompe la carpeta `build/`. Lo más seguro es compilar desde una ruta ASCII
fuera de OneDrive. El detalle está en [`AGENTS.md`](AGENTS.md).

## Estructura

| Ruta | Contenido |
|---|---|
| `meshViability/shared` | Código común: protocolo Meshtastic, repositorios, cálculos del enlace, ViewModels y pantallas Compose. Por plataforma: Bluetooth LE (`androidMain`) y puerto serie USB (`jvmMain`). |
| `meshViability/androidApp` | App de Android. |
| `meshViability/desktopApp` | App de escritorio (Windows, Linux, macOS). |
| `meshViability/iosApp` | Entrada de iOS, solo con el nodo simulado. |

## Estado y límites

El estado detallado está en [`STATUS.md`](STATUS.md). Lo más importante:

- Probado con un nodo Heltec V3 en Long Fast. El nodo de escritorio por USB se probó con hardware; el
  Bluetooth de Android compila y pasa por la revisión de código, pero no se validó con un nodo real.
- Los presets Lite, Narrow y Medium Turbo se calculan con los valores de la documentación de Meshtastic y no
  se probaron con hardware. Tiny y Very Long Slow no están soportados: con esa radio la app no calcula ni mide.
- La frecuencia estimada usa el centro de la banda de la región; con US / Long Fast el firmware usa un canal
  cercano a 906,875 MHz, así que para más precisión conviene ingresar esa frecuencia.

## Para quien trabaje en el código

Las convenciones, las reglas del dominio que no hay que romper y las verificaciones previas a dar algo por
terminado están en [`AGENTS.md`](AGENTS.md). Textos de la interfaz, comentarios, logs y nombres de tests van
en español.

## Licencia

[MIT](LICENSE).
