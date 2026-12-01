# STATUS.md

Estado del proyecto al **01/12/2026**. Rama de trabajo: `dev`. Cómo trabajar en el código: [`AGENTS.md`](AGENTS.md). Qué hace la app y cómo probarla:
[`meshViability/README.md`](meshViability/README.md).

## Resumen

| Área | Estado |
|---|---|
| Mensajería (enviar, recibir, ACK/NAK, estados) | Funciona con nodo simulado; con placas, a validar los cambios de esta fecha |
| Predicción (balance de enlace, alcance) | Completa, verificada con los valores de referencia |
| Medición (márgenes, semáforo, gráfico, CSV) | Completa; ahora filtra por nodo B |
| Escritorio por USB | Funciona (probado con Heltec V3, firmware 2.7.26) |
| Android por Bluetooth LE | Implementado; no se compiló en esta fecha (falta SDK en la terminal) |
| iOS | Solo UI común + nodo simulado; no se compila en Windows |
| Tests | 135 tests JVM, todos pasan (corridos en ruta ASCII, ver "Problemas conocidos") |

## Hecho

Cambios del 01/12/2026:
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
- **Android no verificado** desde la terminal (sin `local.properties`/`ANDROID_HOME`). Compilar desde
  Android Studio antes de entregar el APK.
- **iOS no verificado** (`Format.ios.kt` usa APIs de Foundation; solo compila en macOS).
- Mientras el nodo no conoce ningún otro nodo, Medición no tiene nodo B y no filtra por origen.
- `MeshLog` (capa de datos) usa `localUtcOffsetMs`, que está en el paquete `ui`. Funciona; conviene
  moverla a un paquete neutro.
- Los tests imprimen el log por consola (no afecta los resultados).

## Próximos pasos

1. Probar con las dos placas los cambios de esta fecha: entrega/fallo con el log abierto, cambio entre
   simulado y placa, medición filtrada por nodo B.
2. Compilar y probar el APK desde Android Studio (Bluetooth).
3. Probar con las placas la medición con ACKs (mandar unicast al nodo B y mirar Medición).
4. Mediciones de campo a distintas distancias y exportar los CSV para el informe.
5. Opcional: sacar el repo de OneDrive y de la ruta con "ñ"; mover `localUtcOffsetMs` fuera de `ui`.
