# Gestor aislado de sesiones y contrato del receptor

**Fecha:** 19/12/2026. **Rama:** feature/carplay-cluster.
**Resultado:** aceptación offline del modelo aprobada; integración nativa
todavía bloqueada. No se incluye este código en el runtime ni instalador.
Referencia: [simulación del supervisor](SESSION-SIMULATION.md) y
[especificación](../../../docs/CARPLAY-CLUSTER.md).

## 1. Diseño implementado

[session_policy.py](session_policy.py) es una máquina de estados Python pura
y experimental. No importa funciones del vehículo ni ejecuta operaciones
externas. Sus decisiones abstractas son START_OWN_SESSION y
REQUEST_ORDERED_RESTORE. No concede permisos ni sustituye las verificaciones
nativas. El adaptador futuro deberá ejecutar exclusivamente órdenes de la
sesión cuya propiedad haya comprobado por los mecanismos originales.

| Estado | Condición / comportamiento |
| --- | --- |
| IDLE / UNAVAILABLE | Esperar solicitud explícita; rechazar precondiciones no verificadas. |
| STARTING | Perfil exacto y activos comprobados, ruta original confirmada, AA libre verificado, recibos sin pendiente. |
| READY | Guard esperando flujo, gate verificado, ruta nativa. No equivale a mapa presentado. |
| LIVE | Guard Live, ruta perteneciente a la sesión, gate y vídeo actual verificados. |
| RESTORING | Una sola solicitud de restauración al propietario; si ya restaura, observar sin duplicar la orden. |
| ERROR | Restauración por fallo confirmada; nunca reiniciar automáticamente. |
| RECOVERY_REQUIRED | Una prueba de recuperación falla, hay recibo retenido o vence la restauración; bloquear solicitudes. |

La admisión es deliberadamente conservadora ante AA ocupado/desconocido o
ruta desconocida. Los tickets secuenciales en memoria descartan eventos de
sesiones anteriores y las observaciones fuera de orden; no equivalen a IDs de
arranque ni tokens de autorización reales. El reloj no se inventa: el modelo
recibe expiraciones verificadas del futuro adaptador. La pérdida confirmada
de cualquier evidencia Live conduce a restauración, incluida la señal
`live_idle` hasta que se aclare su semántica. Una decisión de restaurar no
autoriza actuar sobre una ruta ajena.

Para cerrar una sesión, el adaptador deberá confirmar conjuntamente guard
detenido, receptor liberado, ruta nativa, recibo limpio y otros proveedores
sin alteración. Toda evidencia ausente, negativa o dudosa bloquea nuevos
intentos. Un recibo retenido requiere recuperación autorizada e independiente;
no hay reset automático en el modelo.

## 2. Resultados y reproducibilidad

```sh
python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_*.py' -v
cc -std=c11 -Wall -Wextra -Werror -pedantic Tools/moi3-aa-cluster/tests/test_carplay_stream.c -o /tmp/test-carplay-policy-regression
/tmp/test-carplay-policy-regression
```

Entorno: Python 3.12.16 y GCC 14.2.0. Se ejecutaron **66 pruebas Python**:
63 correctas, 3 fallos esperados del supervisor original, 0 inesperados.
Las **10 familias C** del parser siguen correctas en compilación estricta.
No se repitieron sanitizadores ni pruebas de hardware.

| Suite | Correctas | Fallos esperados |
| --- | ---: | ---: |
| [Gestor aislado](test_session_policy.py) | 30 | 0 |
| [Contrato público del receptor](test_receiver_contract.py) | 15 | 0 |
| [Supervisor upstream sin modificar](test_carplay_session.py) | 18 | 3 |
| Parser AIDM C | 10 familias | 0 |

El gestor cubre, entre otros casos, 144 combinaciones de admisión, 128
combinaciones de entrada a Live, 128 combinaciones de pérdida o conservación
de Live y 32 combinaciones de evidencias de restauración. También simula
20 ciclos de conexión/parada y descarta eventos tardíos y órdenes duplicadas.
Los 432 subcasos combinatorios están incluidos en las 30 pruebas del gestor.

| ID de aceptación | Modelo aislado | Supervisor upstream |
| --- | --- | --- |
| CP-SESS-01: pérdida del gate | Pasa: Live cambia a Restoring. | Fallo esperado, sin modificar. |
| CP-SESS-02: pérdida de ruta | Pasa: Live cambia a Restoring. | Fallo esperado, sin modificar. |
| CP-SESS-03: AA en uso | Pasa: no emite orden de inicio. | Fallo esperado, sin modificar. |

Esta separación es intencionada: aprobar el modelo no corrige automáticamente
el código de producción. Se conservan las pruebas de caracterización del
supervisor hasta que exista una integración revisada con el guard real.

## 3. Primera validación del contrato del receptor

El harness importa [carplay-receiver-control.py](../carplay-receiver-control.py)
real (blob `fdfc677fb90500168367b9e52f158b95e14f5f88`) y ejecuta sus
funciones `check`, `enable`, `disable` sobre dobles estrictos en memoria.
No invoca `main`, no carga `cp_activation` o `cp_elf`, no abre sockets,
no modifica procesos ni permisos y no altera los controles de identidad.
Pruebas: precondiciones del receptor, identidad y disponibilidad del
colector, exclusión de propietario ajeno, orden de recibo/gate, gate ajeno,
recibos incompletos y errores de rollback o parada. Las 15 pasan.

Hallazgo relevante: el retorno de disable sin recibo puede informar
`owned_gate=False` aunque exista un gate ajeno (el controlador no lo toca,
correctamente). Por tanto, ni ese retorno ni un simple estado de menú bastan
para producir RecoveryEvidence; se necesita comprobación independiente
de propiedad y estado. No se debe intentar limpiar el gate ajeno.

## 4. Adaptador de receptor: siguiente fase (no conectado)

| Evidencia abstracta del modelo | Fuente real que debe verificarse |
| --- | --- |
| profile_verified / receiver_verified | Inventario y huellas del perfil exacto 1989 y activos de referencia; se trata de preflight de activos, no de receptor ya cargado. |
| route / aa / receipt | Lectura de ruta, identidad de dueño, exclusión bajo bloqueo y recibos del supervisor/guard. No deducir AA libre por un nombre de servicio. |
| guard / gate_verified | Contrato del guard exacto y estado verificado del gate. check del controlador presupone receptor ya cargado y capacidad habilitada; no usarlo como sustituto del preflight. |
| current_video_verified | Señal fresca comprobada de stream configurado y primer IDR / vídeo presentado; el campo nativo y su cadencia son desconocidos. |
| RecoveryEvidence | Parada y liberación ordenadas del dueño, comprobación posterior de ruta, gate/recibos y servicios intactos. |

Las estructuras Admission, Observation y RecoveryEvidence son contratos de
prueba propios; no son supuestos campos de guard.status ni datos de red.
El adaptador real deberá serializar eventos, establecer identidad de sesión
real, comprobar vigencia y revalidar admisión bajo el bloqueo original.
Cualquier operación privilegiada seguirá siendo responsabilidad de la ruta
upstream verificada. La unión con el receptor no se ha implementado.

El 19/12/2026 se volvió a consultar tanto nuestra rama como upstream v1.3:
`carplay-receiver-profile.json`, `carplay-supervisor.sh` y
`cluster-live-carplay` no están en las rutas públicas de
Tools/moi3-aa-cluster. [BUILD.md](../../../BUILD.md) exige la referencia
USB67 y los activos específicos de la versión; también se necesitan los
módulos de activación que esa referencia proporciona. No se fabricarán
perfiles, binarios, comprobaciones o equivalencias para el firmware, ni se
saltará autenticación, validación de huellas o controles del vehículo.

**Gate de integración:** conseguir por vía autorizada la referencia y el
perfil correspondiente a MOI3-LG-SE-1989, verificar integridad e inventario,
leer el contrato de estados/propiedad del guard, y mapear transparencia y
frescura de evidencias al adaptador aislado. Solo entonces revisar los tres
casos de upstream y ejecutar pruebas de banco. Las 12 pruebas de los iPhone
18 Pro y 15 Plus (iOS 27.3 según los datos facilitados), Apple Maps/Google
Maps/Waze, USB e inalámbrico, permanecen pendientes. No se ha tocado el coche.
