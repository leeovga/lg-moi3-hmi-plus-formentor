# CarPlay Digital Cockpit — comunicación asíncrona y recuperación persistente

**Estado:** prototipo Java aislado, no instalable.
**Rama:** feature/carplay-cluster.
**Base:** [534c2db](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/commit/534c2dbb723e2585f7a2fc9c058042dbb45a4bd0).
**Objetivo:** CUPRA Formentor 2022, LG MOI3, firmware 1989 SE, HMI H42.325.153.

Esta fase se apoya en el [contrato previo](../carplay-session-contract) y el
[binding experimental del menú](../carplay-menu-binding). Usa el DTO original
y extrae exactamente el puente del segundo parche en el runner, sin cambiarlo.
El receptor/gestor de las pruebas sigue siendo **SimulatedManager**, no USB67.
Nada se añade al árbol de construcción o instalación de HMI+.

## Arquitectura

```text
UI / MenuSessionBridge (confirmación START/STOP ligada al snapshot)
        |  read / submit (memoria atómica; sin I/O)
        v
AsyncSessionMailbox implements SessionContract.Port
        |  exactamente una petición en cola o en vuelo
        |  pump() exclusivamente desde un worker
        v
DurableSessionGate  <---->  RecoveryJournal (directorio de prueba)
        |  relectura, revalidación; intención persistida ANTES de submit
        v
SessionContract.Port  -->  SimulatedManager (fixture offline)
                              X  receptor real NO conectado
```

| Archivo | Responsabilidad |
| --- | --- |
| [AsyncSessionMailbox.java](AsyncSessionMailbox.java) | Cache de snapshot inmutable con edad máxima local; una ranura CAS; publicación correlacionada; cierre de UI; estado local de disponibilidad. |
| [DurableSessionGate.java](DurableSessionGate.java) | Serializar observación y despacho; journal antes de acción; validar identidad, revisión, respuesta y comprobante; no repetir órdenes ambiguas. |
| [RecoveryJournal.java](RecoveryJournal.java) | Formato acotado y canónico, checksum SHA-256, propietario exclusivo, compare-and-save, temporal + force + renombrado atómico + force del directorio. |
| [AsyncRecoveryTest.java](AsyncRecoveryTest.java) | Pruebas de concurrencia, I/O, caídas, reanudación, rechazo, frescura y puente anterior. |
| [CrashProbe.java](CrashProbe.java) | JVM hija desechable que termina abruptamente tras persistir la intención y escribir un efecto inventado. |
| [test-async-recovery.py](test-async-recovery.py) | Compila y ejecuta todos los fixtures en un directorio temporal; extrae el puente del parche sin modificar el checkout. |

## Política de recuperación

| Registro | Significado y transición |
| --- | --- |
| CLEAN | Sin sesión conocida. Una sesión activa inexplicada bloquea. START requiere snapshot exacto y admisión positiva del gestor. |
| START_PENDING | Intención con encarnación, id y revisión esperada. Se escribe antes de enviar. Solo rechazo correlacionado con ruta nativa libre y recibo limpio, o ACK aceptado con binding explícito en el snapshot STARTING de esa revisión, permite progresar. |
| BOUND | Identidad lógica de la sesión aceptada y suelo de revisión; **no** prueba por sí sola la propiedad física. STOP solo se dirige al binding exacto. Desconexión exige recuperación del mismo binding. |
| STOP_PENDING | Intención STOP persistida antes del envío. Mantiene el binding hasta ACK y recibo correlacionados con restauración nativa; rechazo explícito sin efecto conserva BOUND. |
| locked (ortogonal) | Conflicto de encarnación/revisión, propiedad sin explicación o recuperación fallida. No autoriza despacho, incluso tras reapertura. |

Un registro no limpio al abrir exige recuperación. Ni START ni STOP se
envían a partir de una sesión anterior a la apertura, aunque el gestor
conserve la identidad. Solo se vuelve a CLEAN al correlacionar el rechazo
seguro de un START o un comprobante de restauración del mismo binding en
la misma encarnación con evidencia nativa positiva y revisión posterior al
suelo persistido. Una etiqueta IDLE no basta. Cambio de encarnación,
recibo de otra sesión, evidencia incompleta o archivo ausente/corrupto
nunca aportan autoridad. No hay reset automático, repetición automática
ni bootstrap implícito. Un fallo de escritura previo al despacho significa
cero llamadas de efecto; pérdida de respuesta tras intención conserva la
incertidumbre. Una escritura que falla puede no permitir persistir el
propio latch: se bloquea el worker, y en el siguiente arranque se verifica
el archivo real; no se supone que un latch no escrito sobrevivió.

La UI lee el cache sin esperar al gestor ni al disco. Cada petición ocupa
una única ranura hasta una disposición correlacionada, sin reintento por
timeout o excepción. La frescura local comienza antes de leer; un cache
vencido no confirma fuente o autoridad. Un cierre gana contra una orden
no reclamada; una orden ya reclamada sigue conservando su intención.
No hay cancelación forzada de un I/O activo. Un rechazo local no fabrica
un ACK: el prototipo bloquea el mailbox hasta revisión/reapertura.

## Reproducir

Desde el checkout de la rama, con Python 3, Git y JDK instalado:

```sh
python3 docs/carplay-async-recovery/test-async-recovery.py
```

Validado localmente el 19/12/2026:

- **35 escenarios / 779 comprobaciones** (incluidos 50 ciclos de inicio,
  desconexión y recuperación con journal real en disco; 32 envíos
  concurrentes, uno admitido; lectura y envío lentos simulados; I/O
  fallido, corrupción, pérdida de ACK START/STOP y cierre abrupto de JVM).
- Binding anterior: 23 escenarios / 784 comprobaciones; contrato adaptado
  y original: 34 escenarios / 573 comprobaciones cada uno.
- Adaptación de menú: 183 comprobaciones Java; modelo de menú Node: 24
  pruebas aprobadas; Python adaptador/política AA: 116 pruebas (113 pasan,
  3 fallos esperados preexistentes).
- Clases con bytecode Java 8 (52). El JDK disponible no ofrece las firmas
  de `--release 8`; se utilizó `-source 8 -target 8`. No es verificación de
  la API ni de las dependencias del runtime LG MOI3.

## Límites / próxima fase

- El journal opera solo en un directorio dedicado de pruebas, creado
  explícitamente para un fixture nuevo. No es un comprobante nativo,
  autenticación, ni protección contra un adversario con acceso al disco.
  El lock es cooperativo. No guarda VIN, teléfono, posición ni consentimiento.
  No existe propuesta de ruta del filesystem, servicio, IPC o permiso en
  el vehículo. El test de terminación de JVM no equivale a corte eléctrico,
  y no verifica durabilidad del almacenamiento del vehículo.
- El contrato original de Disposition carece de binding del START. Si se
  pierde el snapshot exacto de aceptación, el gate no adopta READY/LIVE
  posteriores: permanece bloqueado, incluso si aparece un recibo no
  correlacionable. Próximo diseño: respuesta explícitamente ligada al
  binding, revisiones y recibos verificables por el gestor.
- `status()`: AVAILABLE, UNAVAILABLE, COMMAND_PENDING, RECOVERY_REQUIRED,
  CLOSED. Es una proyección local separada del DTO; el puente anterior
  puede mostrar UNAVAILABLE al recibir null al reiniciar. Falta integrar
  el estado local explícito y sus traducciones sin mezclarlo con evidencia
  del receptor ni permitir que la UI limpie el registro.
- `pump()` lo programa el harness en un worker; la clase no inicia hilos.
  Deben demostrarse ciclo de vida, shutdown, política de polling/frescura
  y recuperación coordinada. Los tiempos/revisiones y tokens son datos
  sintéticos, no parámetros de producción validados.
- No se ha aplicado el parche del menú ni alterado su puerto inerte.
  Nada se cambia en la selección de Android Auto, instrumentación, receptor,
  guard, supervisor, firmware, instalador o rama principal. Antes de una
  integración física hacen falta componentes USB67 autorizados y verificados
  para 1989/H42.325.153, y un banco de pruebas fuera de la conducción.
