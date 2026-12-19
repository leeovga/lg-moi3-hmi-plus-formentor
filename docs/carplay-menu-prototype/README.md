# CarPlay Digital Cockpit — propuesta de menú HMI+ Formentor

**Estado:** maqueta interactiva aislada, no instalable.
**Rama:** feature/carplay-cluster.
**Objetivo:** CUPRA Formentor 2022, LG MOI3, firmware 1989 (SE),
HMI H42.325.153. La compatibilidad del receptor CarPlay sigue pendiente
de USB67 y los activos autorizados.

## Ver la propuesta

Descargar [preview.html](preview.html) (botón Download raw file de GitHub)
y abrir el archivo local con Safari, Chrome o Firefox modernos.
No necesita instalar paquetes, servidor, conexión al vehículo, Internet,
recursos externos ni permisos. Las preferencias existen solo en memoria
y se reinician al recargar. No se guarda ningún archivo de configuración
del coche; el enlace de atribución es una navegación opcional iniciada
por el usuario.

Ruta prevista: **Ajustes del sistema → HMI+ → Navegación y mapas →
CarPlay Digital Cockpit**.

La maqueta utiliza un diseño propio, no es una captura ni una réplica
del aspecto de la HMI de fábrica. La adaptación futura debe usar los
controles existentes de HMI+ y verificarse en el simulador oficial del
firmware. La navegación del prototipo vuelve a la vista esquemática de
Navegación y mapas; no representa todos los ajustes existentes.

### Configuración

| Control | Valor inicial / comportamiento |
| --- | --- |
| Permitir prueba experimental | Desactivado. Guardar la preferencia nunca inicia CarPlay. |
| Activación | Manual, con confirmación y nueva comprobación de precondiciones. |
| Aplicación | Apple Maps, fase 1. Google Maps / Waze indicados como pendientes, sin fingir soporte ni controlar la app del iPhone. |
| Conexión | USB o inalámbrica; no se fuerza el transporte. |
| Restaurar navegación original | Siempre, no configurable. |
| Fuente activa | Lectura, independiente de preferencias. No confirmar CarPlay por un simple estado Ready. |
| Diagnóstico | Estado, precondiciones y eventos sintéticos en memoria. |
| Restablecer preferencia | Vuelve a desactivado; bloqueado mientras hay sesión activa o recuperación pendiente. |

La activación se bloquea por perfil o activos ausentes, estacionado
no confirmado, Android Auto ocupado, propiedad de superficie no verificada
o recuperación pendiente. Durante una sesión se permite solicitar parada,
sin permitir una segunda sesión ni cambiar las preferencias. Se requieren
evidencias independientes para confirmar Live y para cerrar la restauración.
Ante cambio de arranque o recuperación incompleta no se permite reiniciar.

El **Laboratorio de simulación** es solo para el navegador local, fuera
del área de la futura HMI. Permite seleccionar fixtures de admisión y
simular canal listo, presentación válida, desconexión, restauración
verificada/no verificada y arranque desconocido. Reiniciar simulación
limpia únicamente los datos inventados; no representa un reset de
RecoveryRequired ni una recuperación real del receptor. El estado inicial
muestra USB67 pendiente y no atribuye lecturas físicas al coche.

## Contrato de preferencias y vista

El modelo de presentación es el bloque JavaScript puro `menu-model` del
HTML. No tiene acceso a archivos del vehículo, receptor, procesos, sockets,
persistencia, red, comandos ni bibliotecas externas. El estado, los tickets,
las secuencias y las pruebas de vídeo son inventados para la interfaz.
No implementa ni sustituye las verificaciones del gestor y adaptador de
[la fase anterior](../../Tools/moi3-aa-cluster/tests/SURFACE-ADAPTER.md).

Objeto conceptual de preferencias v1, no fichero escrito por el prototipo:

```json
{"schema": 1, "allowTrial": false}
```

Se valida estrictamente (versión, tipo y claves exactas). Datos inválidos
vuelven a desactivado. El objeto no contiene activación automática,
transporte, geometría, timeouts, opciones de seguridad ni preferencias
de Android Auto. Una futura persistencia independiente deberá usar
lectura acotada, rechazo de archivos inválidos, comprobación de cambios
externos y escritura atómica; la ruta, formato definitivo y propietario
de archivo se definirán con el instalador autorizado. El reinicio de la
HMI nunca debe iniciar por sí solo una sesión CarPlay.

| Estado mostrado | Semántica propuesta |
| --- | --- |
| Unavailable | No hay dependencias verificadas; inicio bloqueado. |
| Idle | Sin sesión; preflight y preferencia determinan si se permite solicitar prueba. |
| Starting | Solicitud explícita pendiente de canal. |
| Ready | Canal preparado; fuente nativa, sin mapa confirmado. |
| Live | Propiedad, gate, generación, vídeo vigente y presentación verificados. |
| Restoring | Solicitud de restauración en curso, fuente no confirmada. |
| Error | La restauración del fallo terminó; no reintentar automáticamente. |
| RecoveryRequired | Restauración o identidad no demostradas; bloquear nuevos inicios. |

La UI consume un snapshot inmutable del futuro adaptador, con
estado, reason code, vigencia de sesión y capacidades de acción. Los
botones solo solicitarán una acción al dueño de la sesión cuando se
implemente el puerto autorizado. Los códigos de diagnóstico estarán
limitados a valores enumerados, no mensajes arbitrarios del receptor;
no se publicarán VIN, posición, datos del iPhone, identificadores nativos,
rutas internas sensibles ni imágenes. Los logs de la maqueta tienen
un máximo de 30 entradas y se pierden al recargar. No hay envío ni
persistencia de diagnóstico.

## Puntos reales de integración Java revisados

Referencia: fork en commit
`3ac7555a0fe86b93119c1baf69702b7dd7e8f9c9`. El código Java
existente **sigue sin modificar**. Las siguientes rutas son relativas a
la raíz; los blobs se comprobaron en esa revisión.

| Clase | Referencia y adaptación futura |
| --- | --- |
| [CarplayTrialSettings.java](../../Tools/hmi-local/overlay/performance/src/moi3/performance/CarplayTrialSettings.java) | `a9fb50923001cf0d3a4521d59a1ac9ab79e589e3`. Ya existe KIND=120, lectura de estado y dos opciones. Reutilizar un único controlador, no duplicar el worker ni la creación de solicitudes. |
| [ClusterMapSettings.java](../../Tools/hmi-local/overlay/performance/src/moi3/performance/ClusterMapSettings.java) | `711be0a9b71f7de5147ebf6df8713e5069f3d878`. Su `kinds()` incluye CarPlay y delega opciones/revisión; separar entrada de navegación de las opciones de geometría AA. |
| [MapSourceSettings.java](../../Tools/hmi-local/overlay/performance/src/moi3/performance/MapSourceSettings.java) | `ef277d9f1495ab9d63aedcb34e3bbb8efeec5e9c`. Solo acepta native_navigation/android_auto en cluster y navigation_tile. Mantener el contrato congelado; no añadir un tercer valor ni cambiar los defaults del original. |
| [TileSettingsPanel.java](../../Tools/hmi-local/overlay/performance/src/moi3/performance/TileSettingsPanel.java) | `d302e5412e59b9257cf8def791fdf7616729de40`. Construcción de filas, dispatch, filtrado por página y revisiones. Añadir la subpágina con IDs sin colisión tras estudiar todo el árbol y probar la navegación y ciclo de vida de widgets. |
| [HmiPlusSettings.java](../../Tools/hmi-local/overlay/performance/src/moi3/performance/HmiPlusSettings.java) | `668e90d90b60bdbe35d582cf33a6d71c11348219`. MAPS ya enruta a CLUSTER; conservar el hub. |
| [ClusterSettingsNavigation.java](../../Tools/hmi-local/overlay/performance/src/moi3/performance/ClusterSettingsNavigation.java) | `ac6b6c8e9fc195c9b78b37d068db87d969cab174`. Catálogo de páginas y vuelta al menú. Futuro registro único de subpágina CarPlay y back a CLUSTER, comprobando IDs libres, lifecycle y retorno. |
| [TileText.java](../../Tools/hmi-local/overlay/performance/src/moi3/performance/TileText.java) | `65e6ebf8f4287b59f2baa4b21f028d803f97473e`. Resolver claves a través de HmiLanguage en tile-runtime; ES/EN primero y fallback inglés de HMI+. El selector ES/EN es solo de la maqueta; el vehículo debe seguir el idioma de fábrica. |

Hallazgo: la implementación actual de `CarplayTrialSettings` confía en
una etiqueta de estado y elimina la solicitud pendiente al observar un
cambio de estado o tras 60 s. No demuestra por sí sola la propiedad o
presentación de vídeo. El adaptador futuro deberá correlacionar respuestas
con la sesión, la solicitud y el propietario, y gestionar timeouts/frescura
con pruebas reales. No se reutiliza el timeout de 60 s como parámetro de
seguridad nuevo. Debe mantener una sola orden en vuelo, sin permitir
reinicios ciegos ni efectuar operaciones por el nombre de una ruta.
El mockup no escribe las solicitudes del worker original.

Secuencia prevista al integrar: menú → snapshot de gestor → solicitud
manual y decisión de gestor → adaptador de receptor autorizado →
snapshot de resultado. La UI no toca la ruta, gate o binarios.
No se incluyen modificaciones de Java, traducciones de producción,
perfil ni empaquetado hasta contar con USB67 y sus JARs exactos.

## Validación reproducible

```sh
node --test docs/carplay-menu-prototype/test-menu.cjs
python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_*.py'
```

Node v24.24.0: **24/24 nuevas pruebas aprobadas**, incluyendo 20 del
modelo puro y 4 de binding de UI con un doble DOM (acciones, traducciones,
navegación, recuperación). Las 116 pruebas Python previas mantienen
113 aprobadas, 3 fallos upstream esperados y 0 inesperados. No se
repitió en esta fase la compilación C, que no ha cambiado.

Se incluye [test-browser.cjs](test-browser.cjs), prueba de navegador
local (requiere Playwright y Chromium instalado). El intento de ejecución
en el entorno de trabajo no pudo arrancar Chromium: faltaba su binario
real. **No se ha verificado el renderizado visual ni la prueba de
navegador real completa.** Los tests con doble DOM no sustituyen esa
comprobación. Tampoco se verificó la compilación Java, los layouts
nativos, los temas del vehículo o ninguna prueba física.

El próximo paso autorizado es probar visualmente la maqueta, luego
trasladar el contrato al Java existente con los JARs y perfil exactos,
revisar la integración del receptor y probar en banco antes de utilizar
el vehículo. Mantener los fallos de caracterización del supervisor
hasta corregirlos y validarlos con el puerto real.

Proyecto original: [HMI+ de jilleb](https://github.com/jilleb/lg-moi3-hmi-plus).
Se conserva la [licencia original](../../LICENSE.MD). No contiene archivos
o recursos propietarios del firmware ni instrucciones de instalación.
