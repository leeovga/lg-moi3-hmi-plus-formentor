# Fase de contrato de vida del host — firmware 1989 / H42.325.153

**Código y pruebas offline. Sin proveedor real, sin inscripción de módulo,
sin candidato para instalación.** Esta fase no da por cierta la hipótesis
visual de que la señal sigue publicándose durante CarPlay.

## Resultado de la investigación

Fuente fijada en el fork a [`9f93abef`](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/tree/9f93abefb4e6b8fa1388f8f5ccb653305a20c229).

| Punto | Evidencia y límite |
|---|---|
| [OnCarMain](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/9f93abefb4e6b8fa1388f8f5ccb653305a20c229/Tools/hmi-oncar/src/moi3/oncar/OnCarMain.java) | Delega el arranque al main de fábrica; programa un tick cada segundo si se habilitó el cargador. No hay un contrato de cierre de la sonda. |
| [OnCarPump](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/9f93abefb4e6b8fa1388f8f5ccb653305a20c229/Tools/hmi-oncar/src/moi3/oncar/OnCarPump.java) | Busca FrameworkEventDispatcher y usa invoke para ejecutar el tick en el hilo HMI. Puede quedar deshabilitado. No entrega CommonHmiServices ni garantiza un último tick. |
| [ModuleRegistry](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/9f93abefb4e6b8fa1388f8f5ccb653305a20c229/Tools/hmi-oncar/src/moi3/oncar/ModuleRegistry.java) | El contrato existente es public static void tick(); deshabilita un módulo tras una excepción. No ofrece callback de cierre ordenado ni administración de leases. |
| [NativePerformanceGate](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/9f93abefb4e6b8fa1388f8f5ccb653305a20c229/Tools/hmi-local/overlay/performance/src/moi3/performance/NativePerformanceGate.java) | CommonHmiServices entra por constructor y se usa en el handler visible. No acredita su vigencia tras cambiar/destruir una vista. |

Se revalidó localmente el paquete USB19 aportado por el usuario: 40/40 hashes
de payload y 16/16 módulos coinciden con sus manifiestos. Se inspeccionaron
las tablas de constantes de 397 clases (17 JAR, sin ejecutar ninguna).
`OnCarPump` referencia `FrameworkEventDispatcher.invoke(Runnable)` y
`ModuleRegistry.tick()`. `OnCarMain` referencia `Timer.schedule` y el registro
expone `tick` sin método de cierre de módulo. Se observaron constructores que
reciben CommonHmiServices en `NativePerformanceGate`, `NativeCarScreenGate`,
`TopStatemachineImpl` y otros consumidores. `NativePerformanceGate$Handler`
referencia los getters y registro/desregistro del datapool. Hay referencias a
`LocalDataSet.getGlobalAslDatapool` en los consumidores ya identificados.

Las clases proveedoras `CommonHmiServices` y `GlobalAslDatapool` no están en
los JAR de esa referencia. Las referencias estáticas no son prueba de una
adquisición independiente de la vista, de identidad de hilo en el coche,
de registro OSGi del servicio ni de una suscripción viva en Full Link. No
se conserva la instancia de un widget, no se hace reflexión ni se sustituye
el cargador existente. El paquete USB19 del usuario no se redistribuye.

## Contrato nuevo

`HostProximitySession` necesita un `LeaseProvider` externo que se compruebe
con la API original. Este componente aún no existe en el firmware integrado.
Una lease entrega un CommonHmiServices y acredita la vigencia de la misma
identidad/generación mientras dure el ensayo; debe permitir retirar el
observador exacto incluso tras la revocación lógica, y liberar después la
referencia prestada. No se reacquiere automáticamente. Ninguna bandera o marca
manual de pantalla puede servir como prueba de vigencia.

- Inicio explícito, una única adquisición, un único observador y mismo hilo.
- Tick esperado aproximadamente cada segundo; tolerancia de 3 s, elegida como
  límite experimental conservador, no una especificación OEM. Una pausa mayor
  impide nuevas lecturas cuando llega otro callback o tick. No hay hilo propio.
- Se comprueba la lease antes y después de cada getter; una pérdida de
  vigencia no publica una observación y no permite inferir FAR.
- Máximo 120 s/512 filas (de la fase anterior). Los contextos de Home, USB y
  Wi-Fi siguen siendo marcas de operador y no identifican CarPlay por sí solos.
- Cierre y desregistro en el hilo propietario, antes de liberar la lease.
  Si el desregistro falla queda cuarentena (sin liberar, reintentar o
  reactivar); si falla la liberación tampoco se reintenta. No se reclama
  recuperación automática ni que una lease real pueda cumplir ese contrato.
- Si el pump deja de ejecutarse por completo, un callback posterior puede
  rechazar la lectura, pero **no se garantiza desregistrar** hasta que el host
  vuelva a ejecutar tick/close. Si no hay ni tick ni callback no se puede
  certificar ningún cierre. Por ello no se añade al ModuleRegistry existente.
- Sin API de instalación, búsqueda de servicios, escritura, red, geometría,
  eventos táctiles, controles del coche ni receptor CarPlay.

## Pruebas

```sh
python3 -B docs/carplay-fullscreen/proximity-probe/test-probe.py
```

La suite incluye los 20 grupos anteriores y 25 grupos nuevos de ciclo de
vida del host. Usa las mismas firmas mínimas de prueba, una lease y un reloj
simulados. Se comprueba el orden de retirada/liberación, revocación antes y
durante el getter, pérdida del pump, límite de duración, fallo de registro,
fallo de retirada, ausencia de servicio, no-reinicio, hilos y cambios de
contexto. No genera ningún módulo ni prueba el proveedor ARM.

## Siguiente gate técnico

1. Obtener la referencia original autorizada del mismo firmware y comprobar
   el hash de `MIBHMI-STD-H42.325.153-bin.jar` frente a USB19. Para cualquier
   otro JAR de proveedor, incluido `osgi.jar`, usar un hash fiable separado.
   No confundir un JAR de overlay con ese firmware original.
2. Verificar las firmas reales, identificar y documentar el propietario de
   CommonHmiServices y su ciclo de vida independiente de la vista. No asumir
   que CommonHmiServices se registra como servicio OSGi.
3. Verificar compilación/enlace con los originales y ejecución ARM en banco.
   Demostrar que el host ofrece invalidación y cierre ordenado incluso cuando
   falla el pump o se destruye la sesión. Si no, no activar la sonda.
4. Solo con lo anterior acreditado, diseñar una prueba read-only supervisada
   en banco y después con el coche estacionado. Registrar 3 ciclos de mano
   cerca/lejos en Home, USB, Wi-Fi y regreso; cierre limpio y sin alteración
   del audio, proyección, cámara, cuadros, climatización o retorno normal.
5. La autorización del redimensionamiento sigue bloqueada por otro gate: dos
   áreas negociadas, coordenadas táctiles consistentes y retorno nativo probado.

No se necesitan los componentes USB67 para probar este contrato offline;
la implementación real del receptor y el mapa del cockpit son otra línea.
No se pide al propietario extraer firmware mediante métodos no autorizados.
