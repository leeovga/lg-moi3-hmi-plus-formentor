# Preparación de la fase 4 — Evidencia de geometría y retorno para banco offline

**No es integración nativa ni un instalador.** La fase 3B continúa bloqueada
por las interfaces de proveedor no verificadas. Se prepara el contrato de
aceptación en paralelo, sin modificar la rama principal, Digital Cockpit,
HMI del vehículo o el receptor. No se cargan clases originales ni se ejecutan
instaladores. La herramienta solo lee un JSON local de observaciones normalizadas.

## Por qué es necesario

El controlador de fase 2 usa afirmaciones de geometría, zona segura y mapeo
real de entrada. Una respuesta positiva del receptor no demuestra ninguna
de ellas. El adaptador de USB19 sigue devolviendo capacidad desconocida. Este
validador proporciona una forma reproducible de revisar los datos **cuando se
obtengan de un banco compatible y autorizado**, no una fuente de tales datos.

Apple describe múltiples áreas visuales y seguras y una transición coordinada
por el sistema del vehículo en [WWDC19](https://developer.apple.com/videos/play/wwdc2019/252/)
y [WWDC23](https://developer.apple.com/videos/play/wwdc2023/10150/).
El esquema de este directorio es propio, **no es el formato de mensajes de
Apple**, ni envía peticiones a CarPlay. Los valores sintéticos no son dimensiones
del Formentor, parámetros del receptor ni ajustes de firmware.

## Contrato de aceptación

Un documento `fullscreen-bench-v1` declara referencia/candidato SHA-256,
perfil 1989 / H42.325.153 / MQB37_SE_HIGH_EU, identidad opaca de arranque,
pantalla principal, transporte y dos sesiones distintas. La identidad y el
hash son campos declarados, no verificación criptográfica de procedencia.

- Dos perfiles de área: `normal` a la derecha de una barra nativa izquierda;
  `expanded` ocupa **todos los límites de presentación aprobados**, no
  necesariamente el panel físico completo (no se invaden zonas reservadas).
  Área segura contenida en cada vista y región recuperada con una muestra
  táctil posible. Las dimensiones de vídeo visible de ambos perfiles son
  distintas y proporcionales al destino; no se acepta estirar una misma imagen.
- Cada sesión comienza con una observación del layout original. Primero se
  exige una expansión y retorno manual, con señal de proximidad desconocida,
  y **luego una sesión nueva** para el ciclo automático FAR → NEAR. Esto
  conserva el bloqueo de la fase 2 después de una salida manual. Cada transición
  correlaciona la petición, confirmación y lectura posterior con id y secuencia;
  nunca se acepta la confirmación como prueba de renderizado.
- Se contrastan destino gráfico, zona segura, extensión visible del frame
  (se admite padding del códec fuera del área visible), y visibilidad de la
  barra CUPRA original. No se confunde el control propio de Apple con esa barra.
- Se exigen 9 puntos de entrada distribuidos en la zona segura, más una
  muestra en la región recuperada cuando se amplía; en el modo original se
  comprueba además una entrada destinada a CUPRA en su barra. Las coordenadas
  se comparan con el mapeo lógico → píxeles visibles usando aritmética racional,
  con una tolerancia experimental de 2 px. No se inyectan toques. El caso
  presupone un mapa ortogonal, sin rotación; otro mapa requiere un contrato
  adaptado y medido. El muestreo no prueba cada píxel ni certifica que el
  compositor o el origen de la captura sean genuinos.
- Los datos de renderizado, entrada, controles y respuesta se declaran de
  canales distintos; el verificador comprueba correlación y consistencia,
  no la independencia real o autenticidad de dichos canales. Se requieren
  propietario de la vista, salida independiente, controles esenciales, audio,
  prioridad libre, vehículo estacionado e interacción inactiva antes de cada
  solicitud; no se permite sustituir esos datos por inferencias de símbolos.
- FAR exige una ventana continua de muestras saludables (espaciadas como
  máximo 500 ms), de la sesión exacta y fuente estable. NEAR exige una
  muestra saludable actual de la nueva sesión. La antigüedad de lectura y
  la vigencia de la observación previa se limitan a 500 ms; el retardo FAR
  propuesto es 3 s y el límite de transición 5 s. Son valores de trabajo,
  **no** tiempos verificados/calibrados del vehículo. No se genera ninguna
  solicitud real desde un JSON, ni se restaura a base de repetir peticiones.

## Reproducción

Desde la raíz del repo, sin dependencias externas (Python 3.11+):

```sh
python3 -B docs/carplay-fullscreen/bench/test_qualify_trace.py
# Crear una traza sintética de ejemplo; nunca un paquete USB.
PYTHONPATH=docs/carplay-fullscreen/bench python3 -B -c 'import json; from test_qualify_trace import fixture; print(json.dumps(fixture("WIRED"),indent=2))' > /tmp/fullscreen-fixture.json
python3 -B docs/carplay-fullscreen/bench/qualify_trace.py /tmp/fullscreen-fixture.json
```

La función `fixture()` documenta exactamente el esquema y permite crear
casos `WIRED` o `WIRELESS`, con escalas de píxel inventadas de 1x o 2x.
Secuencia de cada documento: baseline A, manual expand/retorno; baseline B
(distinta sesión), FAR/NEAR; 14 eventos y 4 transiciones completas.
No se deben recopilar tokens de sesión reales, VIN, rutas, capturas ni datos
personales en el repositorio. Normalizar y seudonimizar en el banco antes de
compartir resultados; los valores `BENCH_DECLARED` no autentican el origen.

## Resultados (21 de diciembre de 2026)

54 grupos nuevos de prueba, incluyendo 100 pares de ciclos sintéticos (50
con cada transporte, alternando dos escalas ficticias), es decir 400
transiciones y 5.600 observaciones de coordenadas táctiles CarPlay de ese
conjunto parametrizado. También se ensayan errores de resolución, mapeo,
área segura, barra, fuente de señal, sesión, fuente de lectura, dueño,
proximidad, caducidad, orden temporal y retorno. Los 122 grupos previos se
han revalidado. No se han ejecutado pruebas de hardware ni cargas de CarPlay.

El resultado positivo es únicamente `TRACE_CONSISTENT`. Incluso un documento
con etiqueta de banco declarado y todas las comprobaciones correctas devuelve
`native_resize_verified:false`, `native_return_verified:false` y
`vehicle_test_allowed:false`. Un rechazo no demuestra que la HMI real haya
recuperado su layout; el validador no tiene control del vehículo.

## Qué falta todavía

1. Cerrar N01–N03 de la investigación de fase 3B: interfaz autorizada del dueño
   del Full Link principal y capacidad real de dos áreas dinámicas en 1989.
2. Implementar un productor de observaciones de banco con dichas interfaces,
   no con supuestas llamadas ni recursos inventados. Probar manual antes de
   proximidad, medir y revisar el mapa real de coordenadas, identidad y canales.
3. Ensayar independientemente los casos negativos del controlador y **la
   recuperación real**: desconexión a mitad de transición, sensor perdido,
   vistas de prioridad, reinicio, fallo de retorno y restauración del sistema.
   Rechazar una traza defectuosa no prueba esa recuperación. Probar accesos
   nativos esenciales y demás fuentes, revisión de seguridad y enlace ARM.
4. Solo una vez aceptadas esas evidencias y la compilación autorizada, generar
   el candidato USB, con función desactivada por defecto y recuperación ensayada
   fuera del coche. Pruebas iniciales únicamente en vehículo estacionado.

Por ahora no hay fichero que instalar. El trabajo no depende de solicitar
acceso a releases privadas de HMI+ ni de redistribuir firmware.
