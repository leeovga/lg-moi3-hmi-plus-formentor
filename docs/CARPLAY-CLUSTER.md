# Integración CarPlay en Digital Cockpit — HMI+ Formentor

**Estado:** propuesta de arquitectura y plan de validación (no instalable).  
**Base:** HMI+ v1.3, commit upstream `1eee4194bc80f4925e7ae8f879ab1845f819caad`, importado en `develop`.  
**Rama:** `feature/carplay-cluster`.

## 1. Objetivo y alcance

Mostrar el mapa secundario de Apple CarPlay en el Digital Cockpit de CUPRA Formentor (2022, 1.5 TSI 150 CV), LG MOI3, firmware 1989 y HMI H42.325.153. El mapa debe proceder de una sesión CarPlay compatible con pantalla secundaria, no de duplicar la pantalla central. La resolución de 1280 × 480 es la que acepta el código experimental upstream; debe comprobarse en la unidad objetivo.

La primera entrega se limita a Apple Maps y activación experimental explícita; Google Maps, Waze y modos automáticos se evaluarán después. La pantalla principal de CarPlay, las funciones originales del cuadro y Android Auto deben permanecer intactos. No se modificarán otras funciones del vehículo ni se implantarán cambios que interfieran con la información de seguridad.

## 2. Arquitectura propuesta

```mermaid
flowchart TD
  A[iPhone: CarPlay secundario] --> B[Receptor autorizado y verificado]
  B --> C[IPC local AIDM]
  C --> D[Validación de flujo H.264]
  D --> E[Decodificador y superficie HMI+]
  E --> F[Ruta gráfica MOI3 existente]
  F --> G[Digital Cockpit: área de navegación]
  H[Control experimental HMI+] --> I[Supervisor de sesión y fuente exclusiva]
  I --> C
  I --> F
  I --> J[Restauración de fuente nativa]
```

Esta arquitectura reutiliza la canalización del repositorio original. No se introducirá un transmisor de red alternativo ni se capturará la imagen principal. El receptor de sesión se considera una dependencia de firmware, no una pieza genérica intercambiable. El contrato IPC y la presentación se validarán de forma aislada antes de conectar dicho receptor.

## 3. Inventario de código existente

| Componente | Ruta (relativa a la raíz) | Uso previsto |
| --- | --- | --- |
| Ajustes experimentales | [CarplayTrialSettings.java](../Tools/hmi-local/overlay/performance/src/moi3/performance/CarplayTrialSettings.java) | Reutilizar el menú y los estados de prueba; no duplicar el controlador Java. |
| Ajustes del mapa | [ClusterMapSettings.java](../Tools/hmi-local/overlay/performance/src/moi3/performance/ClusterMapSettings.java) y [MapSourceSettings.java](../Tools/hmi-local/overlay/performance/src/moi3/performance/MapSourceSettings.java) | Conservar el comportamiento normal de fuentes; CarPlay sigue siendo experimental. |
| Supervisor | [carplay_trial.py](../Tools/hmi-oncar/usb_install/carplay_trial.py) | Validaciones de firmware, ciclo de vida, propiedad de la sesión y restauración. |
| Receptor IPC | [carplay_input.h](../Tools/moi3-aa-cluster/carplay_input.h) | Mantener el contrato de identidad del proceso y la recepción acotada. |
| Validación de vídeo | [carplay_stream.h](../Tools/moi3-aa-cluster/carplay_stream.h) | Pruebas independientes del parser y de los límites del protocolo AIDM. |
| Geometría y presentación | [cluster_video_geometry.h](../Tools/moi3-aa-cluster/cluster_video_geometry.h), [cluster_config.h](../Tools/moi3-aa-cluster/cluster_config.h), [cluster_surface.c](../Tools/moi3-aa-cluster/cluster_surface.c) | Respetar perfiles separados: AA 1280 × 720 con recorte, CarPlay 1280 × 480 sin recorte. |
| Coordinación | [carplay-receiver-control.py](../Tools/moi3-aa-cluster/carplay-receiver-control.py), [carplay-vehicle-trial.py](../Tools/moi3-aa-cluster/carplay-vehicle-trial.py) | Conservar comprobaciones y parada ordenada. |

## 4. Contrato de integración

- CarPlay permanecerá desactivado por defecto. Un perfil desconocido, una versión distinta o una dependencia sin verificar mantienen el menú no disponible.
- Distinguir la fuente **preferida** (configuración) de la fuente **activa** (sesión realmente válida). En la primera fase se utilizará el control experimental existente; no se añadirá todavía un tercer valor a los parsers de fuentes de mapas.
- Solo un proveedor controlará el área de navegación del cuadro en cada momento: navegación original, Android Auto o CarPlay. Ante una operación simultánea, el supervisor rechazará la nueva solicitud y no alterará una sesión ajena.
- La ruta de vídeo CarPlay solo se considerará preparada después de comprobar el receptor y la superficie. La transición a Live requiere vídeo válido y una sesión activa; un estado Ready no equivale a mapa visible.
- Mantener la geometría y los recortes de Android Auto. La integración no modificará la fuente del tile de navegación de Home en esta primera fase.
- Validar el flujo antes de decodificar: tamaño limitado, configuración de códec, SPS/PPS, IDR inicial, generación de sesión y tiempo monotónico. Ante errores de predicción no presentar fotogramas parciales ni antiguos. El flujo debe recuperarse con una configuración válida o finalizar de forma limpia.
- Desconexión, error de decodificación, caducidad de vídeo o pérdida de propiedad de la ruta deben provocar restauración de la navegación original; si no puede verificarse, detener la prueba y reflejar el estado de recuperación pendiente. No reintentar en bucle.
- Usar únicamente dependencias legítimas, con comprobación de versión e integridad. No desactivar controles de autenticación ni de aislamiento, ni modificar protecciones del firmware.

### Máquina de estados (conceptual)

| Estado | Entrada / condición | Acción de diseño |
| --- | --- | --- |
| Unavailable | Firmware, perfil o dependencias no válidos | No permite iniciar. |
| Idle | Compatibilidad y dependencias verificadas | Permite solicitar prueba. |
| Checking / Starting | Solicitud explícita | Verifica precondiciones y propiedad exclusiva. |
| Ready | Canal preparado, sin vídeo válido | Conserva la ruta nativa hasta disponer de vídeo. |
| Live | Sesión y vídeo válidos | Presenta el mapa secundario. |
| Restoring | Parada, error, desconexión o pérdida de vídeo | Libera recursos y verifica retorno a la fuente nativa. |
| Error / RebootRequired | Fallo o restauración no confirmada | Bloquea nuevas pruebas hasta revisión. |

La tabla documenta el comportamiento deseado; antes de implementar cambios debe cotejarse con los estados y transiciones del supervisor upstream. Los tiempos de espera y métricas se definirán con mediciones de banco, no con suposiciones sobre el coche.

## 5. Dependencias y bloqueo actual

[BUILD.md](../BUILD.md) indica que la rama v1.3 utiliza la referencia interna USB67 y activos específicos del receptor. Los siguientes nombres están referenciados por el código, pero no se encontraron en el árbol público de la revisión base: `cp_activation.py`, `cp_elf.py`, `carplay-receiver-profile.json`, `carplay-supervisor.sh`, `cluster-live-carplay`, `cp_native_contracts` y `cp_patch_probe`.

Además, la construcción completa requiere los JAR del firmware exacto, recursos de fábrica, un paquete HMI+ de referencia verificado y el constructor de release aplicable. Consultar [BUILD.md](../BUILD.md) y obtener esos elementos por vías autorizadas. El perfil experimental `MOI3-LG-SE-1989` no está disponible públicamente en esta revisión: la coincidencia del número de firmware por sí sola no certifica el vehículo. No se deben importar binarios de otros firmwares o sustituir las validaciones para saltar este bloqueo.

## 6. Plan de pruebas y criterios de aceptación

Todas las pruebas iniciales serán offline, sin sesión real de CarPlay y sin red del vehículo. Utilizar fixtures sintéticos o permitidos y dobles de prueba de las interfaces. Registrar resultados reproducibles, versión, commit, entorno y hash de fixtures, sin VIN, ubicaciones, datos del iPhone ni secretos.

| ID | Escenario | Criterio de aceptación |
| --- | --- | --- |
| CP-01 | Perfil ausente, erróneo o versión distinta | Activación denegada; nada cambia en la fuente nativa. |
| CP-02 | Configuración válida y primer IDR de un fixture H.264 | Parser acepta el flujo previsto; solo se considera listo tras datos válidos. |
| CP-03 | Cabecera truncada, tamaño excesivo, códec o geometría incorrectos | Rechazo acotado y sin caída del proceso. |
| CP-04 | Fragmentación de registros y PTS fuera de orden | Manejo determinista sin pérdida de límites ni publicación de vídeo obsoleto. |
| CP-05 | Pérdida de SPS/PPS, IDR o interrupción de sesión | No presentar fotogramas inválidos; recuperación o parada coherente. |
| CP-06 | Iniciar, detener y reconectar repetidamente; competidor AA | Sin recursos retenidos, sesiones duplicadas ni ruta ajena modificada. |
| CP-07 | Caída simulada de receptor, decodificador o GUI | Restauración comprobada o estado de recuperación pendiente; sin reintento automático. |
| CP-08 | Valores inválidos y cambios de ajustes | CarPlay deshabilitado por defecto; ajustes y fuentes AA/nativa sin regresión. |
| CP-09 | Simulador gráfico con distintas pieles y márgenes | No recortar información crítica; conservar instrumentación original y evitar imagen distorsionada. |
| CP-10 | Banco de hardware compatible (solo tras CP-01 a CP-09) | Verificar recursos, reinicios, impacto en Full Link y reversión con un procedimiento de recuperación validado. |
| CP-11 | Validación estacionaria en dispositivo objetivo, con aprobación específica | Apple Maps, desconexión y retorno a original; conservar avisos, testigos y controles. No autorizar uso en carretera desde este documento. |

Google Maps y Waze constituyen pruebas adicionales: cada aplicación debe proporcionar su propio mapa secundario; no se promete compatibilidad hasta comprobarla. No se considerará una implementación apta para distribución hasta superar revisión técnica independiente y todas las etapas aplicables.

## 7. Hoja de ruta del desarrollo

- [x] Importar v1.3 en develop y crear feature/carplay-cluster sin tocar main.
- [x] Definir arquitectura, alcance, estados, dependencias y aceptación.
- [ ] Crear fixtures offline y pruebas unitarias para carplay_stream.h; usar un harness sin software del coche.
- [ ] Validar el modelo de estados y arbitraje con dobles del supervisor y del renderizador.
- [ ] Auditar regresiones de MapSourceSettings y geometría de AA.
- [ ] Conseguir y verificar la referencia USB67 y el receptor exacto mediante su proveedor autorizado.
- [ ] Ejecutar pruebas de compilación y enlace en el entorno apropiado.
- [ ] Validar banco, recuperación y luego funcionamiento estacionario (con autorización específica).
- [ ] Revisar integración completa y decidir si se abre PR hacia develop.

## 8. Referencias y atribución

- [Repositorio original HMI+ v1.3](https://github.com/jilleb/lg-moi3-hmi-plus/tree/v1.3) y [solicitud de CarPlay #11](https://github.com/jilleb/lg-moi3-hmi-plus/issues/11).
- [MIB3 MOI3 LG Research](https://github.com/lipedesign/mib3-moi3-lg-research): documentación de la ruta de vídeo; no asumir que las medidas de otros firmwares se aplican al nuestro.
- [MIB3 MOI3 AltScreen](https://github.com/lipedesign/mib3-moi3-altscreen) y [MOI3 NAR CarPlay Maps](https://github.com/tehfalcon-vw/moi3-nar-carplay-maps): referencias experimentales; no utilizar binarios de MU0803/0883/0841 en 1989.
- Mantener [LICENSE.MD](../LICENSE.MD), la atribución original y los avisos de licencia de cualquier componente externo reutilizado. No distribuir binarios propietarios.

Esta especificación es una propuesta inicial fundamentada en el código público. No acredita que CarPlay funcione en el coche, no cambia código ejecutable y no constituye una instrucción de instalación.
