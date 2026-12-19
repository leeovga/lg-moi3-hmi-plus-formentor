# CarPlay — simulación del ciclo de vida y recuperación

**Fecha:** 19/12/2026. **Estado:** investigación offline; no instalable.
**Rama:** feature/carplay-cluster, base HMI+ v1.3.
**Vehículo objetivo:** CUPRA Formentor 2022, LG MOI3 1989, HMI H42.325.153.

Esta fase se apoya en la [especificación](../../../docs/CARPLAY-CLUSTER.md)
y en el [banco de pruebas del parser](README.md). No modifica el supervisor,
Android Auto, los servicios del vehículo, los ejecutables ni el firmware.

## Qué se ha probado

El harness [test_carplay_session.py](test_carplay_session.py) importa
[carplay_trial.py](../../hmi-oncar/usb_install/carplay_trial.py) real
(blob `0d5cc70bc8372193b675d01eec01b008d850b5da`).
Ejercita `Trial.initialize`, `payload`, `acquire`, `start`, `tick`,
`stop`, `restore_route` y la selección de superficie con un dispositivo
en memoria. Las operaciones de ficheros del vehículo, reloj, procesos,
señales, servicios, HTTP local y montajes son dobles estrictos; únicamente
se importa el código público. La etapa de staging y los métodos de
activación nativa están simulados, pues los activos específicos de firmware
no están disponibles públicamente. No se certifican la verificación
criptográfica real, las operaciones privilegiadas ni la presentación del
vídeo. Las llamadas de integridad se prueban como contrato de error, no se
desactivan en el producto.

## Resultado reproducible

Desde la raíz del repositorio:

```sh
python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_carplay_session.py' -v
```

Entorno local Python 3.12.16: **21 pruebas ejecutadas, 18 correctas,
3 fallos esperados de aceptación y 0 fallos inesperados**. Las 10 familias
de pruebas C del parser también pasan en una nueva compilación estricta
con GCC 14.2.0. No se repitió la comprobación de sanitizadores en esta fase.

| Área | Casos que pasan |
| --- | ---: |
| Inicialización y rechazo de perfil, manifest, integridad o firmware incorrectos | 5 |
| Bloqueo de instalación y rechazo de ruta sin dueño conocido | 2 |
| Inicio, Ready/Live, parada, ciclos repetidos y guard de vídeo válido | 3 |
| Restauración por guard terminado, excepción del gate o timeout del receptor | 3 |
| Retención de recibos ante propietario, timeout de guard o error de ruta | 3 |
| Caracterización del comportamiento de AA y del estado Live en upstream | 2 |
| Total | 18 |

### Diferencias respecto a la especificación

| ID | Escenario reproducido | Comportamiento observado en el supervisor público con dobles | Resultado de aceptación |
| --- | --- | --- | --- |
| CP-SESS-01 | Pérdida del gate con guard todavía activo | `Trial.tick()` conserva el estado `live`; no solicita restauración por ese dato aislado. | Fallo esperado |
| CP-SESS-02 | Guardia informa `waiting_stream` y `cluster_routed=0` tras Live | `Trial.tick()` conserva `live` hasta que termina el guard o aparece una excepción. | Fallo esperado |
| CP-SESS-03 | Android Auto activo con guard coincidente | `Trial.start()` pausa AA y el flujo de parada lo restaura. | Fallo esperado para nuestra política de no interrumpir AA |

Estos resultados son reproducibles en la simulación del controlador, no
demuestran pérdida de indicaciones ni interferencia real con el cuadro:
el guard nativo puede gestionar el restablecimiento por su cuenta.
Sin su código/activos verificados no se puede certificar ese comportamiento.
Los tres casos se mantienen como `expectedFailure` para que sean visibles
y una futura corrección los convierta en pruebas de aceptación ordinarias.

## Contrato de la siguiente iteración

1. **Arbitraje previo a la activación:** si otro proveedor es dueño de la
   ruta, rechazar la nueva solicitud sin modificarlo. No confundir un
   servicio AA activo que está esperando teléfono con una sesión de
   navegación AA realmente en curso: verificar el indicador de propiedad
   del guard exacto antes de elegir una política definitiva. Mientras esa
   señal no sea conocida, la aceptación offline es conservadora.
2. **Ready no equivale a Live:** exigir confirmación positiva de gate,
   ruta y estado de guard. La validez y frescura de fotogramas y sesión
   se verificará con el contrato real del guard; no inventar campos o
   tiempos de espera. Un estado `live_idle` merece verificación separada.
3. **Pérdida confirmada de ruta o autorización:** no mostrar Live como
   estado actual. Coordinar con el propietario del guard una restauración
   ordenada; si el guard ya está restaurando, no iniciar una segunda
   operación de recuperación. Si la ruta no se verifica, conservar el
   recibo y bloquear nuevos intentos.
4. **Pruebas previas a modificar el producto:** auditar la coordinación
   con el guard exacto, revisar recepción y estados, hacer que las tres
   pruebas de aceptación pasen, añadir pruebas de regresión de fuentes
   y validar casos de desconexión y fallo en banco.

La prioridad de apps se mantiene: Apple Maps, Google Maps y Waze, USB
primero y después inalámbrico en ambos iPhone objetivo. Las 12 pruebas
de compatibilidad real permanecen pendientes. No se ha instalado nada
ni se autoriza el uso en carretera.
