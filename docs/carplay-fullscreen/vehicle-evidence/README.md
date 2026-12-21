# Fase de evidencias del vehículo: USB19 / pantalla central

Herramienta offline para revisar copias de exportaciones HMI+ y cotejar la
aceptación de módulos con el manifiesto USB19 validado. No ejecuta binarios de
HMI+, no cambia el vehículo y no concede permiso de integración.

El formato de reporte se contrasta con [ModuleDiscovery.java (origen del
proyecto)](https://github.com/jilleb/lg-moi3-hmi-plus/blob/256ae1b1c13ddefe3c61e41f770b86bbe19bc9bc/Tools/hmi-oncar/src/moi3/oncar/ModuleDiscovery.java):
las líneas CANDIDATE/ACCEPTED identifican módulos en el descubrimiento previo
al arranque. No prueban la ejecución de tick, disponibilidad de callbacks
ni la propiedad de la pantalla en una sesión real. Un informe es una copia
local no autenticada, no telemetría en directo.

## Revisión local

Desde la raíz del proyecto (Python 3, biblioteca estándar):

```sh
python3 -B docs/carplay-fullscreen/vehicle-evidence/review_exports.py /ruta/local/USB19.zip /ruta/local/diagnostico1.zip /ruta/local/diagnostico2.zip
python3 -B docs/carplay-fullscreen/vehicle-evidence/test_review_exports.py
```

El lector solo admite la referencia USB19 del auditor existente. No reutilizar
la regla fija de 16 módulos para USB53. Reconoce un reporte oficial o un
archivo temporal de exportación si contiene un reporte estricto, y marca
ambigüedades, rejections y divergencias. Solo devuelve conteos y estados;
no vuelca texto, hashes de módulo, rutas privadas ni datos del coche.
No se incluyen archivos de diagnóstico. Regresiones del lector: 14 casos.

## Prueba de campo siguiente — FS02/FS03

Vehículo estacionado, sin modificación del software ni menús de ingeniería.
Con CarPlay habitual en Apple Maps (sin destino privado):

1. iPhone conectado por cable: sin tocar la pantalla, esperar diez segundos.
2. Acercar la mano sin contacto, mantenerla cerca unos dos segundos y retirarla.
3. Repetir tres veces, dejando diez segundos entre aproximaciones. Anotar
   si cambia la barra izquierda CUPRA, sus iconos o el ancho real de CarPlay.
   Si se observa un cambio, anotar el retardo aproximado y retorno.
4. Si todo sigue normal, repetir la secuencia inalámbricamente.
5. Confirmar que la salida normal, el audio y el acceso a climatización no
   presentan anomalías. Si alguna aparece, detener el ejercicio.
6. Opcional: un vídeo corto de la pantalla sin datos personales ni rutas.
   Solo si la instalación oficial tiene la opción habitual de exportar
   diagnósticos, exportar una copia tras una sesión estable. No instalar
   firmware o paquetes experimentales para conseguir los registros.

Un resultado visual sin cambios no descarta que exista la señal de
proximidad en Full Link. El ejercicio permite caracterizar el comportamiento
OEM y evita confundir la prueba previa CP01–CP04 con la función a desarrollar.
No se considera ensayo de la expansión ni se solicita instalar un prototipo.

## Gate pendiente

Necesitamos la referencia original autorizada o la API documentada del
receptor y una prueba en banco de las dos áreas, del tacto y del retorno
independiente. La falta de datos no se convierte en evidencia favorable.
