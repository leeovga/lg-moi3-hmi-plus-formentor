# CarPlay Digital Cockpit — binding Java del menú a snapshots

**Estado:** candidato incremental aislado; no instalable.
**Rama:** feature/carplay-cluster.
**Base:** [ac0d65f](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/commit/ac0d65f0299c1923ac8ab807d5e31e095763f9c1).
**Objetivo:** CUPRA Formentor 2022, LG MOI3, firmware 1989 SE, HMI H42.325.153.

Esta fase enlaza el [menú aprobado y adaptado](../carplay-menu-adaptation)
con el [contrato Java de sesiones](../carplay-session-contract).
El resultado es un **segundo parche** de código real, no aplicado al
árbol de ejecución del fork. Para revisarlo se necesita primero el
parche original; el script lo hace automáticamente en una copia
temporal. Ningún código ejecutable del vehículo se ha modificado.

## Diseño

```text
Ajustes del sistema → HMI+ → Navegación y mapas → CarPlay Digital Cockpit
                      |                                     |
                      |                                  Diagnóstico
                      v
TileSettingsPanel (filas, ciclo de vida, render y revisión)
                      |
CarplayMenuSettings (fachada fija; UnavailablePort por defecto)
                      |
CarplayMenuPresenter (proyección coherente de filas + acciones)
                      |
MenuSessionBridge (confirmación START/STOP + solicitud correlacionada)
                      |
SessionContract.Port (lectura actual / solicitud)
                      + UnavailablePort: única instancia del parche, sin receptor
                      + TestPort / SimulatedManager: pruebas externas al parche
                      + Puerto real: pendiente, no implementado
```

[El parche incremental](native-menu-binding.patch) contiene siete archivos
nuevos/modificados (cinco Java y dos recursos ES/EN):

- `CarplayMenuSettings.java`: fachada de filas, IDs 120–155 y puerto
  permanente indisponible. No tiene método para introducir un puerto de
  pruebas en esa fachada. La única implementación incluida rechaza
  cualquier `submit` y nunca puede admitir START/STOP, incluso con
  la preferencia experimental activada. La identidad local fija solo
  etiqueta este puerto inerte, no es una identidad válida del receptor.
- `CarplayMenuPresenter.java`: proyecta una fila de forma coherente
  (texto, capacidad, interruptor, revisión), mantiene preferencia y
  eventos locales de memoria, actualiza estados, razones y pruebas
  triestado. Los eventos enumerados se limitan a 30 (últimos 5 visibles).
  No muestra identidades de sesión, posición, VIN, datos de teléfono
  ni mensajes arbitrarios del receptor.
- `carplaycontract/SessionContract.java`: copia byte a byte del contrato
  anterior, sin cambiar el esquema de snapshots ni la política de
  aceptación. No hay un segundo gestor.
- `carplaycontract/MenuSessionBridge.java`: añade confirmación separada
  de STOP, elimina la entrada directa de parada de la API anterior y
  proyecta frescura, propiedad y evidencia de vídeo. Una aprobación de
  START no confirma STOP ni al revés. Ambas quedan ligadas al snapshot
  exacto y son canceladas por un cambio de revisión o identidad.
- `TileSettingsPanel.java`: conecta filas nativas a la proyección; las
  acciones verifican live/active/página/capacidad y revisión de la fila
  sincronizada. Se actualiza el puente en el tick de la página CarPlay
  activa y al entrar/reactivar. Las nuevas filas se habilitan o retiran
  de la lista en el refresh del tick, fuera del evento de liberación.
  Al salir, desactivar o desmontar se cancela únicamente la aprobación
  abierta, nunca una orden pendiente ni el recibo de recuperación.
- Recursos ES/EN: 59 claves nuevas por idioma, incluido todo enum Phase,
  Source, Reason, Proof, confirmaciones, diagnóstico y eventos. Las
  traducciones originales y el resolver TileText/HmiLanguage permanecen
  intactos. Las demás lenguas no han sido renderizadas/verificadas.

Los IDs nuevos 147–155 se comprueban con la detección de colisiones
existente antes de instalar el árbol. Se conservan las páginas 30/31.
El parche anterior ya aisló las llamadas al controlador de prueba
original; esta fase no modifica ClusterMapSettings, MapSourceSettings,
CarplayTrialSettings, el supervisor, el guard, el instalador ni Android Auto.

## Comportamiento de filas

| Aspecto | Comportamiento |
| --- | --- |
| Preferencia | Desactivada inicialmente; solo memoria HMI, no permiso de receptor. |
| Inicio | Fila deshabilitada sin preflight válido; solicitar abre confirmación, no despacha. |
| Parada | Fila separada en Starting/Ready/Live; requiere propiedad y una confirmación independiente. |
| Confirmar/cancelar | Filas distintas para START y STOP, solo visibles mientras corresponda. Se revisa el snapshot de nuevo antes de despachar. |
| Estado y fuente | Ready = navegación original; CarPlay solo en Live con pruebas. Restoring/recovery/lectura perdida = fuente no verificable. |
| Indicador de solicitud | Sin solicitud, confirmar manualmente o respuesta no confirmada; intento no es aceptación. |
| Restablecer | Solo preferencia local; deshabilitado durante confirmación, sesión, restauración o incertidumbre. |
| Diagnóstico | Perfil, activos, estacionado, disponibilidad AA, ruta nativa libre, propietario, vídeo, recibo y frescura del snapshot. |
| Gate y geometría | Siguen sin evidencia independiente. No se infieren del estado Live; no hay nuevos datos reales. |
| Navegación | Vuelve al menú padre; cierra confirmación sin detener automáticamente ni desbloquear. |

En particular, el readback del propietario determina la recuperación;
una etiqueta textual no basta. La vista `RECOVERY_REQUIRED` por
incertidumbre de comunicación no afirma que el gestor esté físicamente
en esa fase. No se presenta vídeo real. En el puerto indisponible una
lectura "actual" significa únicamente que conocemos su indisponibilidad,
no que la telemetría o el vehículo se hayan leído.

El estado dinámico se ensaya con la instancia de presenter fuera de
la fachada nativa, usando [TestPort.java](TestPort.java) y el
SimulatedManager anterior, exclusivamente como dobles. No se incluyen
en el parche ni en un paquete de producción.

## Validación reproducible

Desde la raíz del fork en la rama experimental, con Git, Python 3 y JDK 9+:

```sh
python3 docs/carplay-menu-binding/test-menu-binding.py
python3 docs/carplay-session-contract/test-java-contract.py
python3 docs/carplay-menu-adaptation/test-native-menu.py
node --test docs/carplay-menu-prototype/test-menu.cjs
python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_*.py'
```

[test-menu-binding.py](test-menu-binding.py) copia las fuentes necesarias
del checkout a un directorio temporal, verifica que ambos parches aplican
limpiamente en orden, comprueba preservación de los contratos y traducciones
originales, verifica estáticamente rutas y guardas del panel, analiza
sintaxis de 8 ficheros Java y compila la lógica pura con un doble estricto
de TileText basado en los recursos reales ES/EN y MessageFormat.
No ejecuta las clases de widgets propietarias. Usa bytecode 52 (Java 8)
con JDK 21; al no disponer de las firmas de --release 8 usa -source 8
-target 8. No certifica compatibilidad de las API ni linkage del fabricante.

**Resultado local: 23 nuevos escenarios de binding de filas y 784
comprobaciones aprobadas.** [CarplayMenuBindingTest.java](CarplayMenuBindingTest.java)
prueba el código del presenter, la fachada inerte y el contrato integrado,
no objetos de widget del fabricante.

| Familia nueva | Pruebas |
| --- | --- |
| Puerto default e IDs | Todos los eventos de control se intentan sin habilitar CarPlay; rango 120–155 y filas únicas. |
| Confirmación | START/STOP separados, cancelar, aprobar revisión nueva, rechazo de liberación de fila obsoleta. |
| Proyección | Ready nativa y Live únicamente con evidencia correspondiente; transición y capacidades coherentes. |
| Estado perdido | Pérdida de gate, lectura de gestor perdida, respuestas inciertas; se ocultan pruebas/fuente obsoletas. |
| Navegación | Cancelar confirmación al abandonar la vista; no eliminar solicitud ambigua ni preferencia, sin parada automática. |
| Recuperación | Desconexión Starting/Ready/Live, comprobante incompleto, reset y reintento bloqueados. |
| Repetición | 20 ciclos con 20 aperturas y 20 restauraciones lógicas, eventos antiguos inertes. |
| Localización | ES/EN, todas las enumeraciones, formato de valores, evento máximo 30 y sin identificadores. |

Regresión local adicional:

- Los 34 escenarios/573 comprobaciones del contrato anterior se ejecutan
  contra el puente adaptado. En la copia temporal del test se sustituyen
  7 llamadas al antiguo `requestStop()` por askStop + confirmStop; los
  escenarios y comprobaciones restantes se mantienen. El contrato previo
  en su carpeta no se modifica.
- Las 183 comprobaciones Java de la primera adaptación, 24/24 pruebas
  Node de la maqueta y 116 pruebas Python (113 correctas, 3 fallos upstream
  esperados y 0 inesperados) se repiten con éxito. No se recompila C
  (sin modificaciones).

## Pendiente antes de una integración real

- Compilar todos los Java con las bibliotecas autorizadas de 1989 y
  verificar inclusión de los nuevos subpaquetes en el build. Confirmar
  que no se incorpora TestPort/SimulatedManager al artefacto.
- Validar el render nativo (altura, texto, contraste, temas, idioma,
  navegación, foco, clonado de widgets, eventos diferidos/duplicados y
  carrera de liberación durante cambio de fila). La revisión de fila y
  el snapshot aportan dos barreras, pero no demuestran la identidad de
  un gesto táctil ya recapturado por un clon. No se ha ejecutado el
  simulador nativo. El doble TileText no prueba el resolver real.
- Implementar el único puerto autorizado, con recepción fuera del hilo
  gráfico, vistas coherentes y entrega no bloqueante al gestor. Las
  llamadas del candidato al Port son síncronas; solo el puerto inerte
  se invoca desde la ruta nativa propuesta. No se han añadido workers
  ni temporizadores de polling, no se ha medido concurrencia o latencia.
- Resolver correlación de solicitudes duradera, identidad irrepetible,
  propiedad real, frescura y recuperación tras reinicio **en el gestor**.
  La vista en memoria no puede garantizarlo. La validación en banco
  sigue condicionada a USB67, perfil 1989 exacto y activos autorizados.
  Revisar y corregir los tres fallos caracterizados del supervisor.
  Ningún ensayo con los dos iPhone o el CUPRA se ha realizado.

Proyecto original: [HMI+ de jilleb](https://github.com/jilleb/lg-moi3-hmi-plus).
Se mantiene su atribución y licencia.
