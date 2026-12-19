# Validación de superficies y contrato del adaptador CarPlay

19/12/2026 · Rama experimental `feature/carplay-cluster`.
**Resultado: aceptación aislada aprobada; integración nativa pendiente.**
Objetivo: CUPRA Formentor 2022, LG MOI3, firmware 1989 / HMI H42.325.153.
No se modifica el supervisor original, el instalador ni componentes del vehículo.

## 1. Identidad de la superficie

[Modelo de superficies](surface_policy.py) basado en la lectura pública
`Trial.surface()/route()` de
[carplay_trial.py](../../hmi-oncar/usb_install/carplay_trial.py)
(blob `0d5cc70bc8372193b675d01eec01b008d850b5da`).
Se exige que ambas respuestas estén verificadas y correlacionadas:

- Exactamente un identificador interno de tipo texto `33`, UUID canónico
  y no duplicado (también se detectan duplicados con mayúsculas).
- Lectura de detalle del mismo UUID e identificador, pantalla
  `navi-kombi-display` y geometría entera 1280 × 480.
- Nombre de ruta nativa `navi-kombi-renderingsurface` o proyección
  `surfaceid://7005`; si la colección aporta nombre, debe coincidir
  con el detalle. Un conflicto de nombre nativo en otra superficie se rechaza.
- Propiedad comprobada mediante evidencia independiente: el nombre de la
  superficie no demuestra que CarPlay sea su dueño. La proyección sin
  propiedad demostrada nunca equivale a Live.
- Estabilidad de UUID y arranque durante la sesión. La lectura inválida
  devuelve UNKNOWN; el propietario ajeno confirmado devuelve OTHER.
  Sin comprobación positiva no se inicia ni se confirma una proyección.

Ninguna de estas funciones consulta la ECU, cambia rutas o crea permisos.
La representación de propiedad es una condición abstracta de aceptación,
no un campo que hayamos observado en el guard nativo.

## 2. Contrato entre gestor y receptor

[receiver_adapter_model.py](receiver_adapter_model.py) une las decisiones de
[session_policy.py](session_policy.py) con un puerto simulado.
No se importa ni ejecuta ningún binario de receptor.

| Contrato | Evidencia obligatoria |
| --- | --- |
| Preflight | Arranque y perfil exacto verificados, activos autorizados, superficie nativa sin dueño, AA libre y ausencia de recibo pendiente. |
| Binding | Ticket local, identidad de arranque y UUID de superficie. |
| START_OWN_SESSION | Orden de esa sesión aún en STARTING; repetir preflight inmediatamente antes de autorizar despacho; una sola vez. |
| ReceiverObservation | Binding actual, arranque verificado, secuencia creciente, guard, ruta, gate, generación de vídeo activa. |
| VideoEvidence | Misma sesión y generación, configuración válida, primer IDR, fotograma presentado y vigencia demostrada; recibir metadatos/bytes no basta. |
| REQUEST_ORDERED_RESTORE | Orden para la sesión en RESTORING; prueba vigente de arranque y recibo de propiedad del mismo dueño. Una sola vez. |
| RecoveryReadback | Posterior a la restauración, mismo UUID, arranque confirmado, ruta nativa sin dueño, guard parado, receptor liberado, recibo limpio y otros proveedores intactos. |

Secuencia funcional:

```text
Solicitud explícita -> preflight -> STARTING -> READY (ruta nativa)
                                    |
                     guard + propiedad + gate + vídeo vigente
                                    v
                                   LIVE
                                    |
                   parada / desconexión / pérdida de evidencia
                                    v
                                RESTORING
                                    |
         lectura independiente, completa y posterior a la restauración
                          /                         \
           IDLE (parada) o ERROR (fallo)       RECOVERY_REQUIRED
```

El cambio/no verificación de arranque invalida un binding: no se emite
ninguna orden a la identidad anterior. Tampoco se autoriza el despacho de
una orden pendiente tras abandonar su fase. Un timeout de restauración,
un recibo retenido o una lectura incompleta deja RECOVERY_REQUIRED.
No se reintenta automáticamente ni se toca un proveedor ajeno.

El [puerto de pruebas](test_receiver_adapter_model.py) ejecuta las funciones
públicas `check/enable/disable` del
[controlador existente](../carplay-receiver-control.py) (blob
`fdfc677fb90500168367b9e52f158b95e14f5f88`) con ReceiverWorld, el doble
estricto de memoria de la fase anterior. Valida ciclo de vida, identidad,
uso único y estado de recibo, y simula lecturas posteriores a la parada.
No es un adaptador instalado, no llama a main, syscalls ni servicios.
El orden real del supervisor/guard sigue sin implementar aquí;
la función check del controlador presupone un receptor cargado, y no
representa el preflight de firmware.

### Requisitos pendientes del puerto real

- Serializar bajo el mecanismo de exclusión original comprobación y acción
  (evitar carrera entre lecturas, despacho y otros proveedores). El fixture
  tiene una única secuencia de eventos; no mide concurrencia real.
- Asociar binding a identidad de instancia del gestor que no se repita ni
  tras reiniciar el proceso, identidad de arranque y propietario nativo.
  Los tickets del modelo son solo locales y se reinician al recrearlo.
  No reutilizar tickets ni recibos de una encarnación anterior.
- Obtener del guard y del receptor la prueba de propiedad, gate, generación
  activa, presentación de vídeo y frescura. No inferir esos campos ni
  inventar intervalos/temporizadores; tampoco confiar en orden de llegada
  si la muestra de origen es antigua.
- Correlacionar todas las lecturas con la misma operación; demostrar
  causalidad de la lectura de recuperación y preservar recibos dudosos.
  El modelo recibe estas afirmaciones como evidencia abstracta, no las
  autentica físicamente. No saltar verificaciones del firmware.
- Revisar los tres fallos caracterizados del supervisor con activos
  autorizados y pruebas de banco antes de cualquier intervención real.
  No equiparar el modelo aprobado con una corrección de producción.

## 3. Pruebas ejecutadas

Python 3.12.16; GCC 14.2.0. Ejecución offline:

```sh
python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_*.py' -v
cc -std=c11 -Wall -Wextra -Werror -pedantic Tools/moi3-aa-cluster/tests/test_carplay_stream.c -o /tmp/test-carplay-surface-adapter
/tmp/test-carplay-surface-adapter
```

| Suite | Correctas | Fallos esperados |
| --- | ---: | ---: |
| Nuevas pruebas de superficies | 20 | 0 |
| Nuevas pruebas del adaptador/puerto simulado | 30 | 0 |
| Gestor aislado anterior | 30 | 0 |
| Receptor público con dobles | 15 | 0 |
| Supervisor original caracterizado | 18 | 3 |
| **Total Python** | **113** | **3** |

**116 Python ejecutadas; 50 nuevas superadas; 0 fallos inesperados.**
El parser C mantiene sus **10/10 familias** de regresión correctas con las
opciones estrictas mostradas. No se repiten sanitizadores en esta fase.

| Escenario | Resultado del modelo/fixture |
| --- | --- |
| Desconexión en Starting, Ready o Live | Restoring; una sola orden, liberación comprobada, Error sin reconexión automática. |
| Pérdida de gate o ruta con guard vivo | Sale de Live. |
| Identificador/UUID/pantalla/medidas o propiedad dudosos | Rechazo de admisión o restauración. |
| Generación anterior, IDR ausente, presentación no demostrada o vídeo obsoleto | No se declara Live; pérdida de evidencia provoca restauración. |
| Eventos duplicados/antiguos y reconexión | Se descartan por binding/secuencia; 20 ciclos simulados, 20 aperturas y 20 cierres. |
| Cambio de identidad de arranque | Recovery required sin ejecutar contra dueño anterior. |
| Gate sustituido, recibo ajeno o rollback fallido | No se libera ajeno ni se declara recuperado; el recibo permanece. |
| Lectura posterior incompleta, UUID distinto o timeout | Recovery required, bloquea nuevo inicio. |
| AA ocupado o perfil/receipt cambian antes de despacho | Orden de inicio rechazada, sin llamadas al receptor. |
| Órdenes abandonadas antes de despacho | Bloqueadas por vigencia de sesión, fase e identidad. |

Los fallos esperados permanecen CP-SESS-01 (gate), CP-SESS-02 (ruta),
CP-SESS-03 (AA). Ver [SESSION-POLICY.md](SESSION-POLICY.md).
No son fallos corregidos en el supervisor upstream.

## 4. Próxima puerta de integración

Pendiente acceso autorizado al build de referencia USB67 y a los activos
y perfil específicos de 1989/SE, comprobación de integridad e inventario,
y lectura del contrato real del guard. Solo entonces implementar el
adaptador nativo bajo los controles existentes, hacer una revisión de
seguridad y validar en banco. Las pruebas físicas de Apple Maps, Google Maps
y Waze por cable e inalámbrico con los dos iPhone aportados por el usuario
siguen pendientes. No se ha tocado el coche ni se ha probado vídeo real.
