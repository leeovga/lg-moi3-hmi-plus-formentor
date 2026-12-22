# Fase de sonda global de proximidad — H42.325.153

**Fuente y pruebas aisladas. Sin módulo instalable, sin activación en el coche.**
El objetivo es medir si se siguen publicando eventos de proximidad cuando
CarPlay está en primer plano, no ocultar o redimensionar todavía ninguna vista.

## Evidencia y límites

- [NativePerformanceGate.java, origen público](https://github.com/jilleb/lg-moi3-hmi-plus/blob/256ae1b1c13ddefe3c61e41f770b86bbe19bc9bc/Tools/hmi-local/overlay/performance/src/moi3/performance/NativePerformanceGate.java#L419-L485):
  usa `CommonHmiServices.getGlobalAslDatapool()`, registra un
  `ModelDatapoolObserver` de `APPROXIMATED` al activar el widget y lo
  elimina al desactivarlo.
- Se comprobó estáticamente el mismo ABI de llamadas del consumidor en
  USB19: ID 1647, `getBoolean(int,boolean)`,
  `registerObserver(int,ModelDatapoolObserver,boolean)`,
  `unregisterObserver(int,ModelDatapoolObserver)`, callback de un int.
  El JAR proveedor original no está en esta referencia.
- Otras pistas de la misma referencia: `LocalDataSet.getGlobalAslDatapool()`
  se usa desde TopStatemachineImpl y AbstractNodeController. Que existan
  esos consumidores no acredita una API de adquisición global del servicio,
  sus reglas de vida ni que sea seguro retener un objeto de una vista.
- [OnCarPump.java](https://github.com/jilleb/lg-moi3-hmi-plus/blob/256ae1b1c13ddefe3c61e41f770b86bbe19bc9bc/Tools/hmi-oncar/src/moi3/oncar/OnCarPump.java)
  muestra un pump de módulos en el hilo de eventos. Es una posible ubicación
  del ciclo de vida, **no** evidencia de que CommonHmiServices esté registrado
  en OSGi o disponible durante Full Link.

El comportamiento visual comunicado en el Formentor al regresar de CarPlay al
menú nativo confirma una referencia útil, no que la HMI entregue callbacks
durante la proyección. La sonda no intenta usar otro proceso, acceder al
hardware, buscar servicios por reflexión ni sustituir clases del proveedor.

## Diseño

- `GlobalProximityProbe`: sesión explícita de una sola suscripción, sin
  vincularla a la visibilidad de un widget. Máximo 120 s y 512 filas; reloj
  monotónico. El host debe llamar a tick y close en su hilo de eventos,
  incluso si se cambia la vista. No hay temporizadores propios.
- `Moi3ProximitySource`: enlace tipado de solo lectura al datapool que
  entregue un host autorizado. No incluye módulo de arranque, manifiesto,
  instalador ni método para adquirir el servicio por rutas no verificadas.
- Cada callback válido permite contrastar dos lecturas usando valores por
  defecto distintos. Si discrepan: UNKNOWN. Si coinciden: observación
  NEAR/FAR, aún no prueba de salud, atomicidad, movimiento o disponibilidad.
  Un callback síncrono durante el registro no se contabiliza como cambio.
- Si no llegan callbacks, no hay lecturas ni se deduce FAR. No se toman
  repeticiones como prueba de movimiento. Se rechazan hilos ajenos, errores
  de lectura, callbacks reentrantes, propiedad incorrecta, reloj inválido.
- Se desactiva inmediatamente la aceptación de callbacks al acabar. La
  desuscripción exacta se realiza en tick/close del host, no dentro de una
  entrega del datapool. Solo un intento de retirada; si no se acredita la
  retirada, el estado termina en FAILED y nunca se vuelve a registrar.
- Las marcas HOME/CARPLAY_USB_REPORTED/CARPLAY_WIFI_REPORTED son indicaciones
  externas del operador. No prueban la identidad de la sesión.
- traceTsv devuelve en memoria seis campos fijos: secuencia, milisegundos,
  tipo, contexto comunicado, valor, razón. No contiene rutas, ubicaciones,
  identificadores, audio, texto del sistema ni datos de navegación. El host
  futuro decidirá una exportación autorizada; no hay escritura ni red.

## Pruebas

```sh
python3 -B docs/carplay-fullscreen/proximity-probe/test-probe.py
```

20 grupos ejecutados en entorno aislado con firmas mínimas de prueba, sin
clases propietarias; bytecode 52 (Java 8). El script crea y elimina sus
fixtures temporales y no genera JAR ni candidato para instalar.
No confundir la prueba de las firmas de prueba con enlace/ejecución ARM.

## Gate para la siguiente fase

1. Confirmar un host de servicio real con duración que exceda la vista Home,
   acceso autorizado a la dependencia original y hilo de eventos apropiado.
2. Verificar el enlace con los JAR originales de la misma referencia; no
   usar las firmas de prueba fuera de las pruebas.
3. En banco, una misma suscripción explícita atraviesa Home, Full Link y
   regreso, sin perder eventos. Correlacionar tres ciclos observados
   mano cerca/lejos por transporte. Verificar retirada y ausencia de efectos.
4. Si queda probado el acceso, evaluar un módulo diagnóstico opt-in por
   tiempo limitado; mantener la ampliación y el receptor totalmente bloqueados.

El ensayo de proximidad no exige modificar geometría, touch, cámara, cuadros,
alertas, ajustes de seguridad, Android Auto o mapa del Digital Cockpit.
La autenticación, capacidad de redimensionado y recuperación siguen separadas.

## Continuación del host

[Contrato de vida del host y pruebas adicionales](HOST-INTEGRATION.md).

[Verificador offline de las dependencias originales](PROVIDER-PREFLIGHT.md).

### Alternative proximity declarations

See [CATALOG-PROXIMITY.md](CATALOG-PROXIMITY.md) for the read-only, pinned USB19
catalog investigation, six exact DSI/RSI declarations and the reason the
standard observation sweep excludes them. This is static evidence only;
it does not alter the provider or vehicle-test gates.

### Projection visibility and stream parameters

See [CATALOG-PROJECTION.md](CATALOG-PROJECTION.md) for the exact ASL/DSI
declaration inventory and isolated stream-evidence comparison contract.
No measurement of the actual display or resize capability is implied.

### FS05 and display composition

See [CATALOG-COMPOSITION.md](CATALOG-COMPOSITION.md) for the owner-reported
factory UI observation, 22 exact RSI display-management declarations, isolated
surface-comparison contract and remaining provider/renderer gates.

### FS09–FS12 correlated diagnostic and remaining admission criteria

See [CORRELATED-EVIDENCE.md](CORRELATED-EVIDENCE.md) for the combined
projection, composition and callback comparison, actual provider preflight
result and the explicit distinction between offline progress and a vehicle
test. No supplier integration, installer, or vehicle permission is implied.
