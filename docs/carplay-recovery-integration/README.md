# CarPlay Digital Cockpit — contrato V2, diagnóstico y ciclo de vida

**Estado:** candidato incremental offline, no instalable.
**Rama:** feature/carplay-cluster.
**Base:** [19177fc](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/commit/19177fc24adc668c663d0e48da466ea17ef79f21).
**Objetivo:** CUPRA Formentor 2022, LG MOI3, firmware 1989 SE, HMI H42.325.153.

## Alcance

Esta fase resuelve dos limitaciones del [prototipo asíncrono anterior](../carplay-async-recovery):
el menú recién abierto no distinguía un registro pendiente de un puerto no
disponible, y no era posible correlacionar el ACK de START cuando se había
perdido el snapshot exacto de aceptación.

- [native-recovery-menu.patch](native-recovery-menu.patch): tercer parche
  incremental, después de los dos parches de menú anteriores. Modifica seis
  archivos (contrato, puente, presentador, fachada y traducciones ES/EN).
- [AsyncSessionMailbox.java](AsyncSessionMailbox.java),
  [DurableSessionGate.java](DurableSessionGate.java) y
  [RecoveryJournal.java](RecoveryJournal.java): candidatos V2 para el
  transporte asíncrono, el gate y el formato persistente; quedan **fuera**
  del árbol de construcción nativo.
- [OfflineSessionRuntime.java](OfflineSessionRuntime.java): propietario de
  un worker serializado y del journal; factory de pruebas, arranque y cierre.
- [SimulatedManagerV2.java](SimulatedManagerV2.java): receptor/gestor inventado
  que emite binding y respuesta correlacionada; exclusivamente fixture.
- [RecoveryIntegrationTest.java](RecoveryIntegrationTest.java) y
  [MenuRecoveryRowsTest.java](MenuRecoveryRowsTest.java): pruebas de contrato,
  ciclo de vida y filas Java reales del candidato.
- [async-v2-regression.patch](async-v2-regression.patch): adapta las pruebas
  de la fase anterior al contrato V2 sin alterar el original.
- [test-recovery-integration.py](test-recovery-integration.py): runner
  reproducible; aplica todo en una copia temporal.

## Integración propuesta

```text
CarplayMenuPresenter -> MenuSessionBridge -> LocalPort
       |                                      |
       | diagnóstico ES/EN                    | LocalObservation atómica
       |                                      v
       |                              OfflineSessionRuntime
       |                             (worker de pruebas único)
       |                                      |
       |                             AsyncSessionMailbox
       |                                      |
       |                             DurableSessionGate <-> journal V2
       |                                      |
       +-- fachada nativa inerte               +-- SimulatedManagerV2
               UnavailablePort                      (fixture; NO USB67)
```

El contrato de prueba incorpora Binding = {incarnation, session, transport}.
Transport contiene WIRED, WIRELESS o UNKNOWN, pero UNKNOWN no puede integrar
un binding aceptado. El gestor (no el menú ni la configuración del teléfono)
debe determinarlo con evidencia independiente. El fixture lo parametriza:
no crea sockets, USB, Bluetooth ni Wi-Fi, ni ejecuta CarPlay.

Disposition incluye binding obligatorio para START aceptado y para STOP
aceptado o rechazado, y nulo para START rechazado. ACK de START tardío puede
reconciliarse al ver READY/LIVE/RESTORING con el mismo binding, o tras
restauración nativa confirmada de ese binding y comprobante posterior al ACK
y al suelo de revisión. No adopta una sesión distinta, aunque reutilice
la parte textual de la identidad. Cambiar de cable a inalámbrico no cambia
una sesión existente: exige terminar y restaurar la anterior y confirmar
un nuevo START. Los IDs de sesión no se deben reutilizar en una encarnación.

La UI lee LocalObservation (status y snapshot coherentes, juntos). El estado
local no fabrica pruebas del gestor, nunca se incorpora como evidencia de
propiedad, vídeo o restauración. En ausencia de snapshot fresco se suprime
el transporte y la fuente. Las filas nuevas son diagnósticas, no accionables:

| ID | Fila | Valores |
| --- | --- | --- |
| 156 | Gestor local de sesión | Inicializando, No disponible, Observación actualizada, Respuesta pendiente, Recuperación requerida (bloqueado), Cerrado. |
| 157 | Tipo de conexión de la sesión | Sin verificar, Por cable, Inalámbrica. |

El transporte es el tipo asociado al binding observado, no una confirmación
de que el enlace físico siga conectado mientras se restaura. El estado local
y el cambio de revisión invalidan la proyección, incluso si se mantiene el
mismo texto. No se muestran tokens, estado personal, VIN, teléfono ni posición.
El chequeo de colisión existente se amplía al nuevo intervalo 120–157 y
rechaza antes de instalar las filas. El render y las acciones siguen
usando la lógica del segundo parche; no se modifica TileSettingsPanel.

## Persistencia y ciclo de vida

CPRECOVERY-2 conserva transport junto al binding conocido. Se comprueba
el esquema completo y la identidad en acknowledgements y comprobantes.
No se migra automáticamente CPRECOVERY-1, ni siquiera CLEAN: si aparece
un marcador anterior, ausente, incoherente o corrupto se bloquea, se
conserva el archivo y no se despacha. La resolución requiere una política
de migración/recuperación verificada, no reinstalar creando un marker limpio.
El journal usa el mecanismo de exclusión cooperativa, checksum, escritura
atómica y fsync del prototipo anterior, en directorios de fixture.
No es un recibo físico, autenticación ni una garantía frente a pérdida eléctrica.

OfflineSessionRuntime utiliza un executor programado único. La apertura,
lectura, dispatch, escritura y cierre del journal ocurren en el worker;
no se inicia ni se conecta desde la fachada nativa. El owner inyecta la
factory y el intervalo y edad del cache **de prueba**. Cerrar el owner
cierra la admisión UI de inmediato, descarta trabajo no reclamado y conserva
la intención si el despacho fue reclamado. Conserva el lock del journal
hasta que la operación termina. No fuerza interrupción, no envía STOP
automático, ni borra un marker incierto. Salir de la página de ajustes
solo cancela una confirmación no enviada: no cierra el owner.

## Resultados reproducibles

Desde el checkout de la rama:

```sh
python3 docs/carplay-recovery-integration/test-recovery-integration.py
```

También admite --source-root con el árbol original compatible. Resultado del
19/12/2026:

| Grupo | Escenarios | Comprobaciones |
| --- | ---: | ---: |
| Nuevos contrato y ciclo de vida | 21 | 82 |
| Nuevas filas ES/EN y revisión | 8 | 170 |
| Regresión asíncrona V2 WIRED | 35 | 779 |
| Regresión asíncrona V2 WIRELESS | 35 | 779 |
| Total ejecuciones (29 nuevos + 70 repetidos por transporte) | 99 | 1810 |

Cada regresión del transporte incluye 50 ciclos de journal en disco,
32 solicitudes concurrentes (una única admisión), fallos de escritura,
corrupción, timeout/ACK perdido, reapertura y terminación abrupta de JVM
hija. El caso que antes bloqueaba necesariamente el ACK tardío cambia
de expectativa: ahora un binding explícito y correlacionado permite
recuperación. Los casos con binding/transport ajeno siguen bloqueando.
Se ha probado además el cierre mientras la factory o submit están
bloqueados, la conservación del lock y la ausencia de reenvío.

Se vuelven a ejecutar por separado los candidatos anteriores:
23 escenarios/784 comprobaciones del binding, 34/573 del contrato adaptado,
183 comprobaciones Java del menú, 24 pruebas Node y 116 Python (113 correctas
y 3 fallos esperados preexistentes). La sintaxis de ocho clases nativas
se analizó en una copia temporal; el runner compila las clases puras y
fixtures con bytecode 52 (Java 8). El JDK disponible no proporciona firmas
para --release 8; se empleó -source 8 -target 8. No se ha enlazado el runtime
LG ni renderizado en el cockpit real.

## Límites / próxima fase

- No se ha aplicado ningún parche al árbol de runtime. La única instancia
  de la fachada nativa sigue siendo UnavailablePort, sin factory, worker,
  rutas de journal ni mecanismo de inyección activable en el coche.
  Ni los fixtures ni el owner de pruebas forman parte de ese árbol.
- El contrato V2 es una propuesta interna, no una descripción del protocolo
  Apple, las estructuras USB67 ni la compatibilidad de cada iPhone. No se
  garantiza que el receptor 1989 pueda proporcionar la identidad de
  transporte requerida. Hasta verificarla no se acepta UNKNOWN.
- El worker no puede garantizar plazo de cierre si el backend se bloquea
  permanentemente. La interfaz queda cerrada y el journal retenido; no se
  debe liberar el lock desde otro hilo ni lanzar otro owner. Falta política
  de watchdog, cancelación ordenada segura y recuperación del gestor nativo.
- El siguiente paso recomendado es formalizar el contrato del adaptador
  USB67/1989: inventario autorizado, interfaz de capacidades, transporte y
  binding, esquema de ACK/recibos y plan de validación en banco. No se
  habilita el receptor, no se modifica Android Auto ni se genera USB
  instalable. Las pruebas físicas se planifican para el Formentor detenido,
  con ambos iPhone y ambas conexiones, tras verificar activos y recuperación.
