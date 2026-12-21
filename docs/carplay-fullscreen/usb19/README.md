# Fase 3A — Referencia USB19 y adaptador de observación offline

**Estado: bloqueo de integración nativa.** No es un módulo para instalar, no hay
hooks ni conexión a un coche, no se modifica ni se ejecuta ningún binario del
paquete original. Las comprobaciones son locales y reproducibles sobre un ZIP
de referencia obtenido por vías autorizadas. No se distribuye el ZIP, sus
recursos, binarios, registros ni ningún dato del vehículo.

## Qué se ha podido comprobar

Referente a HMI+ `20261204-usb19` con HMI `H42.325.153`:

| Evidencia estática | Qué acredita y qué no |
|---|---|
| `package.json`, `manifest.json`, `modules.properties` | Consistencia interna de 40 archivos y 16 módulos; no certifica el origen/firmas ni el estado de un sistema en ejecución. |
| `NativePerformanceGate$Handler` | Lectura booleana de propiedad 1647, valor de reserva false, suscripción y cancelación del observador durante el ciclo de vida de un widget. No demuestra publicación/actualización en primer plano Full Link, ni que false represente una mano alejada con certeza. |
| `GeneralService` | Referencia a `SmartphoneIntegrationBaseService.isFullLinkActive()`. Es un indicador genérico y no distingue por sí solo CarPlay de Android Auto. |
| `ConfigurationManagerImpl` | Consultas de ancho/alto de canvas de CarPlay con valores de reserva 800/480. Consulta `info.txt` del diseño activo y puede usar propiedades en caché. Los valores de configuración no son una medida de geometría negociada. No se ha identificado una operación autorizada de cambio de área en sesión. |
| `CarStatusEntry` | Identifica TABBAR_MAIN bajo ScreenArea_CarDesktopTabbar (escritorio). No demuestra la propiedad de la barra lateral en Full Link. |

Se han confirmado siete comprobaciones de símbolos/bytecode en el paquete de
referencia, utilizando javap para lectura estática; no se cargan clases del
proveedor. El inventario no contiene los JAR originales de proveedor ni el
receptor nativo. No es válido sustituirlos por los módulos de HMI+ o tratar una
configuración estática como una transición autorizada.

El exportador USB19 recopila registros HMI+ y AA, no una instantánea del área de
presentación activa de CarPlay. No podemos convertir una exportación vacía en
prueba de estado de sesión. Incluso si en una exportación futura aparecen
registros, la capacidad de redimensionamiento y recuperación debe comprobarse
independientemente.

## Archivos propios

- `audit_usb19.py`: inspecciona el ZIP local sin extraerlo como paquete,
  excluye metadatos de macOS, comprueba los hashes internos, verifica el
  inventario exacto y desensambla cuatro clases en tres JARs temporales. No
  ejecuta instaladores, scripts, classes del proveedor ni llama al coche.
  El resultado nunca autoriza una prueba en vehículo. La autenticidad del ZIP
  original debe verificarse por separado; los hashes de un manifiesto no
  constituyen una prueba de firma o procedencia.
- `Usb19ReadOnlyAdapter.java`: contrato de observación sintético conectado
  al controlador de fase 2. Full Link genérico no significa CarPlay activo,
  una muestra false por defecto no significa FAR, y la configuración de
  canvas (incluido un valor de reserva) no equivale a área real. Las señales
  de dueño, geometría, capacidades, salida OEM y controles permanecen
  desconocidas; la función permanece desactivada. No hay adaptador nativo.
- `test_audit_usb19.py` y `Usb19ReadOnlyAdapterTest.java`: pruebas con
  archivos y muestras sintéticos. No requieren el ZIP privado.

## Ejecución local

Desde la raíz del repositorio:

```sh
python3 -B docs/carplay-fullscreen/usb19/audit_usb19.py /ruta/local/USB19.zip
python3 -B docs/carplay-fullscreen/usb19/test_audit_usb19.py
python3 docs/carplay-fullscreen/usb19/test-adapter.py
python3 docs/carplay-fullscreen/controller/test-controller.py
```

El auditor usa Python 3.11+ y javap del JDK. Lee un ZIP con límites de
tamaño/entradas, valida las rutas y analiza las clases sin instalar código.
Código Java compilado a versión 52; en el entorno de trabajo JDK 21 necesitó
`-source 8 -target 8` porque no tenía el catálogo para `--release 8`.
Esto no acredita compatibilidad del runtime ARM nativo.

Resultados de la fase (21 de diciembre de 2026): 40/40 comprobaciones de
payload, 16/16 módulos, 7/7 comprobaciones de símbolos; 21 pruebas del auditor
y 19 grupos del adaptador, incluyendo 200 muestras plausibles de ambos
transportes y cero órdenes de layout. Fase 2: 60 grupos y 100 ciclos simulados
revalidados por separado. No hay una prueba real de pantalla ni una beta.

## Puertas de paso pendientes (fase 3B y posteriores)

1. Obtener la referencia legítima de proveedor para el HMI/firmware exactos:
   JAR principal, DSI, OSGI, recursos/identidad del dueño de la vista, receptor
   y entorno ARM/simulador conforme a [BUILD.md](https://github.com/jilleb/lg-moi3-hmi-plus/blob/main/BUILD.md).
   No extraer firmware mediante métodos no autorizados.
2. En un banco compatible, confirmar la lectura actualizada del sensor durante
   CarPlay, sesión/protocolo y transporte exactos, propietario de Full Link,
   área real, safe area y mapa táctil. Verificar que existe una operación OEM
   autorizada de expansión/retorno en la sesión y una salida nativa independiente
   de proximidad. Si no existen o son desconocidas, mantener el diseño original.
3. Integrar el puerto de efectos condicionales del controlador únicamente
   después de esas verificaciones. Probar pérdida de sensor, desconexión,
   prioridad de cámaras/avisos, acceso a clima/desempañado, toque activo,
   supervisión y recuperación en banco. No estirar/cortar pantalla ni ocultar
   controles esenciales como sustituto de un cambio de área real.
4. Menú por defecto OFF, compatibilidad y activación solo si pruebas y
   recuperación se han completado. Generar paquete únicamente con el
   constructor autorizado y coincidencia de referencias y enlace ARM.
5. Prueba en coche estacionado solo tras aceptación independiente de los
   pasos previos. No instalar archivos de esta carpeta. No se autoriza
   funcionamiento en circulación.

Estas comprobaciones no afectan al desarrollo separado de Digital Cockpit.
La función está bloqueada entre fase 3A (referencia estática) y 3B (contrato
nativo verificado); no ensayar cambios de firmware en el vehículo para
averiguar las interfaces que faltan.
