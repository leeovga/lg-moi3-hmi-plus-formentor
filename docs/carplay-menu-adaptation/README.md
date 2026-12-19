# CarPlay Digital Cockpit — adaptación Java aislada

**Estado:** candidato de código, no instalado ni empaquetado.
**Base:** `a1cee7bf1a644e4aad2174692de2fffea36d4282` (feature/carplay-cluster).
**Objetivo:** CUPRA Formentor 2022, LG MOI3, firmware 1989 SE, HMI H42.325.153.

Tras la aprobación de la [maqueta](../carplay-menu-prototype), se prepara
[native-menu.patch](native-menu.patch), un cambio real de Java y recursos
ES/EN que se puede revisar sin aplicarlo al código ejecutado por HMI+.
El parche permanece fuera de la ruta de compilación/instalación. No
contiene componentes de USB67 ni binarios propietarios.

## Alcance del candidato

Ruta: Ajustes del sistema → HMI+ → Navegación y mapas →
CarPlay Digital Cockpit → Diagnóstico CarPlay. Vuelta al menú padre
desde ambas páginas. Se usan las plantillas ya disponibles de HMI+
para navegación, interruptor, acción y lectura; el layout exacto
requiere el simulador nativo.

- `CarplayMenuSettings.java`: presentación autónoma; estado permanentemente
  Unavailable, preferencia inicialmente desactivada, sin persistencia.
  Permitir prueba modifica solamente memoria de la instancia JVM, nunca
  el permiso del receptor. Restablecer preferencia no restaura el
  vehículo ni elimina un estado de recuperación.
- Apple Maps como objetivo de fase 1; Google Maps y Waze pendientes.
  USB e inalámbrica como transportes objetivo, sin forzar ni detectar
  conexión. Restauración nativa obligatoria como requisito, sin fingir
  que ya se ha ejecutado. Fuente y evidencias reales no verificadas.
- Inicio de prueba es una fila informativa, sin evento de activación.
  Cualquier número de alternancias, selección indirecta o reset deja
  el inicio bloqueado. Se limita el diagnóstico local a 30 eventos
  enumerados, con los últimos cinco visibles. No contiene datos
  personales, telemetría ni identificadores.
- `TileSettingsPanel.java`: navegación y despacho con comprobaciones
  live/active/página/acción habilitada, filas informativas no interactivas,
  revisión propia y detección de colisiones de IDs antes de instalar
  el árbol. IDs reservados 120–146; páginas 30 y 31.
- `ClusterSettingsNavigation.java`, `HmiPlusSettings.java`: páginas y
  encabezados localizados. Mantiene el hub.
- `ClusterMapSettings.java`: sustituye la vieja entrada de prueba 120
  por navegación y elimina las llamadas de esta UI al worker anterior.
  No se modifica `CarplayTrialSettings.java` ni se implementa un segundo
  worker. No aplicar el parche sobre una sesión de receptor activa o
  una recuperación pendiente. Se necesita comprobar el lifecycle del
  controlador original antes de cualquier migración.
- `MapSourceSettings.java` queda intacto: los únicos valores aceptados
  para cluster/tile siguen siendo android_auto y native_navigation;
  geometría, reset, restart, orden relativo y defaults AA se conservan.
- 27 claves nuevas en ES/EN, sin reemplazar traducciones existentes.
  Se mantiene el resolver HmiLanguage original y su fallback.

El puerto futuro deberá consumir un snapshot validado del gestor de
sesiones y contrastar cada solicitud con el adaptador autorizado:
[contrato previo](../../Tools/moi3-aa-cluster/tests/SURFACE-ADAPTER.md).
No se introducen estructuras de inferencia de estado nuevas en la UI.
Las transiciones Ready/Live/Restoring/RecoveryRequired continúan en el
modelo aislado anterior; no se simulan como datos reales en este menú.

## Validación reproducible

Desde la raíz del fork en la rama dada (Python 3, Git, JDK 9+ con
javac o módulo jdk.compiler):

```sh
python3 docs/carplay-menu-adaptation/test-native-menu.py
node --test docs/carplay-menu-prototype/test-menu.cjs
python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_*.py'
```

El primer script copia únicamente los ficheros necesarios a un
directorio temporal y aplica el parche allí. No aplica cambios al
checkout ni al vehículo. Si el código base cambia, el chequeo del
parche puede fallar: revisar y regenerar sobre la revisión correcta.

Resultado local, sobre los ficheros fuente obtenidos de la base indicada:

- Parche aplicado limpiamente en copia temporal; comprobaciones estáticas
  de navegación, separación del worker, preservación de los recursos
  originales y ausencia de accesos a archivos/receptor en el menú.
- 5 archivos Java nuevos/modificados analizados sintácticamente.
- 3 clases de lógica compiladas junto con un doble estricto de TileText
  y el test, con JDK 21, `-source 8 -target 8` (bytecode 52).
  El JDK disponible no admite `--release 8`; no se comprobó el boot
  classpath ni la compatibilidad binaria con los JARs del fabricante.
- 183 comprobaciones Java aprobadas: estados bloqueados, preferencia,
  reset, revisión, IDs, traducciones, orden de filas, parseo y
  preservación de los ficheros de ajustes de Android Auto.
- 24/24 pruebas Node de la maqueta.
- 116 pruebas Python: 113 aprobadas, 3 fallos upstream esperados,
  0 inesperados. No se repitió la compilación C (sin cambios).

**Pendiente:** compilación completa y linkage con JARs autorizados del
perfil exacto; verificación de IDs de todas las extensiones y clones;
pruebas de layouts/lifecycle, desplazamiento y navegación en el
simulador nativo en ES/EN, incluyendo retorno y cambio de idioma;
integración con snapshot y receptor autorizado; verificación de
propiedad, desconexión y recuperación en banco. No es una versión
instalable. No se ha probado en el CUPRA ni con ningún iPhone.

Se conserva la licencia y atribución del
[proyecto original](https://github.com/jilleb/lg-moi3-hmi-plus).
