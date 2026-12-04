# meshViability

App Kotlin Multiplatform (Android + escritorio JVM; iOS compila la UI común) para mandar mensajes por
Meshtastic y evaluar si un enlace LoRa directo entre dos nodos es viable: compara la predicción teórica
(Unidad 3, Comunicación de Datos, UTN-FRT) con el RSSI y SNR medidos en cada paquete.

```
Teléfono (app) --Bluetooth--> Nodo A --LoRa--> Nodo B --USB--> Notebook (app de escritorio)
```

Hardware: Heltec WiFi LoRa 32 V3 (SX1262), región US, preset Long Fast (SF11, 250 kHz, CR 4/5).

## Módulos

| Módulo | Qué tiene |
|---|---|
| `shared/commonMain` | Protocolo Meshtastic (protobuf con Wire), repositorios en memoria, cálculos del enlace, ViewModels y pantallas Compose. Sin dependencias de plataforma. |
| `shared/androidMain` | Transporte Bluetooth LE (`BleTransport`, `BleDiscovery`). |
| `shared/jvmMain` | Transporte por puerto serie USB (`SerialTransport`, con jSerialComm). |
| `androidApp` | Activity, permisos de Bluetooth. |
| `desktopApp` | Ventana de escritorio. |
| `iosApp` | Entrada iOS (solo nodo simulado, sin transporte real). |

## Compilar y probar

```bash
./gradlew :shared:jvmTest :shared:testAndroidHostTest   # tests (cálculos, protocolo, ViewModels)
./gradlew :androidApp:assembleDebug                      # APK en androidApp/build/outputs/apk/debug
./gradlew :desktopApp:run                                # app de escritorio
```

Los tests verifican los valores de referencia: N = −120 dBm, S = −131,5 dBm, L0 = 91,7 dB,
Prx = −71,7 dBm y M = 59,8 dB (los "≈ 60 dB" del enunciado), además de los límites del semáforo.

## Cálculos

- Ruido N = kTB (T = 290 K), equivalente a −174 + 10·log10(B).
- Sensibilidad S = N + NF + SNRmin(SF). NF = 6 dB por defecto, editable (≈ 9 dB según la hoja de datos de la Heltec V3).
- L0 = 32,45 + 20·log10(f MHz) + 20·log10(d km); Prx = Ptx − cables + antenas − L0; M = Prx − S.
- Alcance máximo: distancia donde M = 0.
- Medición: margen por potencia = RSSI − S, margen por SNR = SNR − SNRmin; manda el peor.
  Semáforo: Sólido ≥ 20 dB, Aceptable 10–20, Frágil 0–10, No confiable < 0. Los 20 dB son un criterio
  propio (variación en exteriores), editable en la pantalla de Medición.
- Comparación: pérdida extra = RSSI esperado − RSSI medido.

Solo cuenta como medición un paquete **directo** (hop_start − hop_limit = 0) que no llegó por MQTT. En uno
retransmitido, RSSI y SNR son del último salto: se muestra como "no válido para medición". Si después llega la
copia directa del mismo mensaje (mismo id y origen), esa reemplaza su señal: el mensaje cuenta una sola vez. Con firmware
anterior a 2.3 los saltos no se conocen (hop_start = 0) y esos paquetes no cuentan, salvo que se active la
opción en Medición.

Se mide con dos tipos de paquete que cruzan el enlace por radio: los **mensajes de texto que llegan** del
nodo B y los **ACK que manda el nodo B** al confirmar un mensaje nuestro (aparecen como "Nodo B (ACK)" y,
en la burbuja del mensaje enviado, como "ACK: RSSI …"). Así se puede medir aunque del otro lado nadie
conteste: alcanza con enviarle mensajes directos (unicast) al nodo B. En broadcast no hay ACK del nodo B.

Además, solo cuentan los paquetes **del nodo B**: el destino elegido en Mensajería (o el primer nodo
conocido si no se eligió ninguno). Un paquete de cualquier otro nodo de la malla mide otro enlace, a otra
distancia, y se descarta como "no es el nodo B del enlace". Medición muestra con qué nodo se está midiendo.

Si al conectar el nodo no completa el handshake en 30 s (por ejemplo, se eligió un puerto USB que no es un
nodo Meshtastic), la conexión falla con ese motivo en vez de quedar esperando.

**Preset en vez de SF y ancho de banda sueltos.** En Predicción se elige un preset de Meshtastic, y el
preset define SF, ancho de banda y SNR mínimo. Así no se puede armar una combinación que la radio no usa.
Valores verificados contra la documentación oficial y el firmware (`MeshRadio.h`). Lite y Narrow salen
solo de la documentación (el firmware master todavía no los mapea):

| Preset | SF | BW | CR |
|---|---|---|---|
| Short Turbo | 7 | 500 kHz | 4/5 |
| Short Fast | 7 | 250 kHz | 4/5 |
| Short Slow | 8 | 250 kHz | 4/5 |
| Medium Turbo | 9 | 500 kHz | 4/5 |
| Medium Fast | 9 | 250 kHz | 4/5 |
| Medium Slow | 10 | 250 kHz | 4/5 |
| Long Turbo | 11 | 500 kHz | 4/8 |
| **Long Fast** (por defecto) | 11 | 250 kHz | 4/5 |
| Long Moderate | 11 | 125 kHz | 4/8 |
| Long Slow (obsoleto desde 2.7) | 12 | 125 kHz | 4/8 |
| Lite Fast | 9 | 125 kHz | 4/5 |
| Lite Slow | 10 | 125 kHz | 4/5 |
| Narrow Fast | 7 | 62,5 kHz | 4/6 |
| Narrow Slow | 8 | 62,5 kHz | 4/6 |

No están Tiny (ancho de banda sin confirmar) ni Very Long Slow (obsoleto).

SNR mínimo por SF (hojas de datos de Semtech): SF7 −7,5 · SF8 −10 · SF9 −12,5 · SF10 −15 · SF11 −17,5 ·
SF12 −20 dB. Con un nodo conectado que informa su radio, el selector queda bloqueado ("Informado por el
nodo"). Sin nodo, se elige a mano. Si el nodo usa una radio que la app no soporta (Tiny, por ejemplo),
queda bloqueado, no se muestra predicción ni se miden sus paquetes, y se dice qué radio informó.

**Distancia real entre nodos** (en m o km, con coma decimal), en Predicción y en Medición. Se guarda en km:
cambiar la unidad no cambia el cálculo. Sin distancia no se calculan el
margen previsto, el RSSI esperado ni la pérdida extra. Si la pérdida extra da más de 3 dB negativa
(más señal que en espacio libre), se muestra una advertencia en vez del número. Con RSSI mayor que
−50 dBm se avisa que los nodos están muy cerca y que el SNR puede estar saturado.

**Medición no mezcla presets**: cada medición guarda el preset con que llegó. Las de otro preset se
descartan (motivo `OTHER_PRESET`, quedan en el CSV) y se avisa en pantalla. Si la radio no era un
preset que la app conoce, también se descartan (motivo `UNKNOWN_PRESET`).

Lo que el nodo informa (preset, potencia Tx, frecuencia) reemplaza lo ingresado, y la pantalla dice de dónde
sale cada valor:
- **Informada**: el valor literal de la configuración del nodo.
- **Estimada**: el nodo no lo dice, pero la región lo determina. `tx_power = 0` es la máxima de la región, con
  tope de 22 dBm (el chip SX1262 de la Heltec V3); si la potencia informada supera ese límite, se usa el límite.
  La frecuencia sin canal fijo se estima en el centro de la banda de la región (con US, 915 MHz).
- **No estimable** (región o preset desconocidos, o región con sub-bandas por canal, como MY_919): el campo
  conserva el valor de la app y dice que hay que ingresarlo a mano.

Un valor estimado o informado que se corrige a mano dura hasta que llegue otra configuración del nodo (por
ejemplo, al reconectar). Sin nodo conectado se usan los valores de la pantalla (20 dBm y 915 MHz por defecto).
Con US / Long Fast el firmware usa por defecto un canal cercano a 906,875 MHz, distinto del centro de la
banda: si se quiere precisión, ingresar esa frecuencia.

## Cómo probar cada pantalla

### Sin hardware (nodo simulado)

En Android o escritorio: **Mensajería → Buscar nodos → "Nodo simulado (sin hardware)"**. El simulado se
comporta como un nodo A con un nodo B a 1 km: confirma los mensajes y contesta con un eco; el ACK de B y el
eco traen un RSSI/SNR que sale del balance teórico más una pérdida extra al azar; ~20 % de las respuestas llegan retransmitidas (no
válidas). ~10 % de los mensajes se pierden ("Fallido") y otro ~10 % llega pero su ACK se demora:
primero se ve "Fallido" y, al llegar el ACK de B, "Entregado". Al pasar del nodo simulado a una placa real,
el historial de mensajes del otro nodo se borra.

1. **Mensajería**: enviar mensajes a "Nodo B (simulado)" con el botón o con Enter (Shift+Enter es salto de
   línea); ver Pendiente → Entregado / Fallido, la hora de envío y la señal de los ecos.
2. **Predicción**: con los valores por defecto y distancia 1 km debe dar S −131,5 dBm, Prx −71,7 dBm,
   M 59,8 dB. Probar un valor inválido (texto, distancia 0, potencia 40 dBm) y ver el error; desconectado,
   cambiar el preset o tocar "Heltec V3 (≈ 9 dB)" y ver el recálculo.
3. **Medición**: lista de ecos directos con semáforo, márgenes, RSSI esperado y pérdida extra; cambiar el
   umbral de "Sólido" y ver cómo cambian los colores; "Copiar sesión como CSV" y pegar en una planilla.

### Con hardware

Preparación (una vez):

1. Actualizar el firmware de las dos Heltec V3 a la última versión estable desde
   <https://flasher.meshtastic.org> (Chrome o Edge, cable USB de datos; en Windows instalar el driver CP210x).
   Elegir "Heltec V3", la versión estable más reciente y **Flash** (sin "Full erase" para conservar la config).
2. Con la app oficial de Meshtastic, en cada nodo: región **US**, preset **Long Fast**, mismo canal.
3. Linux (escritorio): `sudo usermod -aG dialout $USER` y volver a iniciar sesión para poder abrir `/dev/ttyUSB0`.

Prueba:

1. **Notebook**: conectar el nodo B por USB, `./gradlew :desktopApp:run`, Buscar nodos, elegir el puerto
   (CP2102 / ttyUSB0) y esperar "Conectado".
2. **Teléfono**: instalar el APK, Buscar nodos (acepta los permisos de Bluetooth), elegir el nodo A. La
   primera vez Android pide el PIN de emparejamiento que muestra la pantalla del nodo (o 123456 si se fijó así).
   Un nodo conectado a otro teléfono no aparece: cerrar la app oficial de Meshtastic.
3. Desde el teléfono enviar mensajes al nodo B (unicast): el estado pasa a Entregado cuando B confirma, o a
   Fallido si el nodo agota los reintentos o pasan 60 s sin ACK (timeout de la app). Un ACK que llega tarde
   lo corrige a Entregado.
4. Desde la notebook enviar al nodo A: en el teléfono aparece cada mensaje con RSSI/SNR y, en Medición, el
   semáforo. En la notebook, Medición se llena con los ACK del nodo A (con un solo equipo con la app
   alcanza: el otro nodo solo tiene que estar encendido). Cargar en Predicción la distancia real entre los nodos para que la comparación tenga sentido.

Errores que la app informa: Bluetooth apagado o sin permiso, nodo que no responde o que no es Meshtastic,
puerto USB que no abre (cable, permisos) o que se desconecta, paquetes que no se pueden decodificar
(se cuentan y se descartan sin cortar la recepción).
