# Fase 3B — Localización de la interfaz nativa de pantalla principal

Estado: **investigación de la fase 3B iniciada; integración todavía bloqueada**.
No se han enlazado interfaces de proveedor, no se ha modificado la HMI, no hay
adaptador ejecutable en el coche, ni se solicita instalar nada.

## La capacidad de Apple y la cuestión pendiente

Apple describe el cambio de tamaño de CarPlay en sesión mediante varias áreas
visuales declaradas por el sistema del vehículo, con sus respectivas áreas
seguras, coordinación de la transición y un control de retorno. Véanse
[WWDC19, Advances in CarPlay Systems](https://developer.apple.com/videos/play/wwdc2019/252/)
y [WWDC23, Optimize CarPlay for vehicle systems](https://developer.apple.com/videos/play/wwdc2023/10150/).
Esto no demuestra que un MOI3 concreto admita esta opción, ni que pueda
activarse automáticamente por proximidad. La interfaz del vehículo debe
admitir ambas áreas y un mecanismo de transición soportado. No se debe
anunciar una capacidad que el receptor no pueda cumplir.

La investigación pública independiente de lipedesign en [MIB3 MOI3 LG,
HMI §3](https://github.com/lipedesign/mib3-moi3-lg-research/blob/e8efde797f24f7fb7b305d1a79649e5615580c45/docs/hmi.md)
distingue zonas de composición, vistas y geometría generada de las skins.
Es una referencia útil para decidir dónde buscar, pero sus ejemplos VW
MU0803/0841/0883 no son el SE/CUPRA 1989. Su proyecto
[AltScreen](https://github.com/lipedesign/mib3-moi3-altscreen/blob/455658b005d1544ab1f6d6e5c42f529c0381235f/README.md)
se refiere a otro vehículo y pantalla; declara pruebas en banco, no una prueba
real de fullscreen principal, y relata que una declaración incompleta de áreas
puede interrumpir una sesión. No se adoptan sus parches, binarios, métodos de
interceptación, ni valores de geometría.

## Investigación en el código público y referencia instalada

Revisión pública HMI+ principal observada el 21 de diciembre de 2026:
[`256ae1b1c13ddefe3c61e41f770b86bbe19bc9bc`](https://github.com/jilleb/lg-moi3-hmi-plus/tree/256ae1b1c13ddefe3c61e41f770b86bbe19bc9bc).
La última release pública observada es [USB53 / v1.21 Beta](https://github.com/jilleb/lg-moi3-hmi-plus/releases/tag/v1.21beta).

| Referencia | Resultado / límite |
|---|---|
| `NativePerformanceGate` | Sigue usando `APPROXIMATED` para visibilidad de elementos de widgets; no gestiona el tamaño de Full Link. |
| `CarStatusEntry` | La barra de escritorio está acotada a `ScreenArea_CarDesktopTabbar`; no es el dueño de la barra CUPRA durante Full Link. |
| `cluster_surface.h` y `cluster_video_geometry.h` | Interfaces del trabajo sobre vídeo del cluster; no son APIs de la pantalla central. |
| `BUILD.md` | Exige los JAR originales de la misma referencia, compilación Java compatible y comprobación ARM; los builders de release se proporcionan por separado. |

Se examinó la tabla de constantes de **397 clases Java en 17 JAR** (USB19:
loader + 16 módulos validados en fase 3A), con 0 clases sin interpretar por
este lector. El nuevo buscador encontró:

- Dos declaraciones de getters relacionados con dimensiones CarPlay
  (`ConfigurationManagerImpl`); 0 símbolos que el clasificador reconozca como
  operación de cambio de área de proyección.
- Dos referencias a clases de integración de smartphone en `GeneralService`;
  el servicio genérico Full Link no distingue CarPlay por sí solo.
- Cuatro referencias de proximidad en la tabla de constantes de los widgets.
- Diez pistas de clases en contexto de barras nativas y una declaración
  relacionada con el editor de tiles del Home. No se identificó un vínculo
  verificable con la barra de CarPlay ni un método de retorno nativo.

La búsqueda omite falsos positivos conocidos de proyección 3D de gráficos de
instrumentos. Las coincidencias de nombres (incluso las de un método declarado)
**no** prueban ejecución, disponibilidad de servicio, titularidad de vista,
negociación, geometría, permiso, ni soporte dinámico. Un resultado cero no
prueba ausencia: métodos ofuscados, clases no suministradas, código nativo,
recursos de skin o firmas no reconocidas pueden ocultar la interfaz.

## Prerrequisito verificable: referencia de proveedor

El manifiesto del USB19 contiene el SHA-256 esperado para tres entradas
originales: `MIBHMI-STD-H42.325.153-bin.jar`, `skin2/viewhandler.jar` y
`libreceiver-lib.so`. Se puede comprobar su coincidencia exacta sin publicar
el dump. No confundir la coincidencia del manifiesto con autenticidad del
proveedor. El manifest no acredita que `skin2` sea la skin activa del coche.
Otros JAR (`MIBHMI-DSI.jar`, `osgi.jar`) requieren un digest fiable independiente.

La herramienta `discover_native.py` acepta un directorio espejo local de una
referencia autorizada, con los caminos relativos conocidos del manifiesto y
la guía de construcción. Comprueba los hashes antes de analizar los JAR,
rechaza desajustes, entradas sospechosas, rutas duplicadas y límites excesivos,
y no ejecuta bytecode o binarios del proveedor. Del receptor solo comprueba
el hash y un encabezado ELF mínimo; no deduce capacidad de ese fichero. Los
informes son locales, no contienen constantes de texto, recursos ni telemetría,
y no deben subirse sin revisión. No extraer firmware mediante métodos no
autorizados ni solicitar que se redistribuya material privado.

```sh
python3 -B docs/carplay-fullscreen/native-discovery/discover_native.py /ruta/local/USB19.zip
python3 -B docs/carplay-fullscreen/native-discovery/test_discover_native.py
# Solo si ya se dispone de una referencia autorizada, local y verificada:
python3 -B docs/carplay-fullscreen/native-discovery/discover_native.py /ruta/local/USB19.zip --stock-root /ruta/local/referencia
```

Para validar DSI/OSGI se pueden indicar `--dsi-sha256` y `--osgi-sha256` de una
fuente fiable, no hashes autogenerados de binarios de procedencia desconocida.
Si los cinco ficheros coinciden, sigue siendo obligatorio comprobar las
interfaces reales y su comportamiento en banco. No es un gate de instalación.

## Evidencia requerida para cerrar la fase 3B

| ID | Evidencia verificable | Criterio de aceptación |
|---|---|---|
| N01 | Identidad del receptor, versión y contexto Full Link | Proyección primaria CarPlay distinguida de Android Auto y AltScreen; sesión, transporte y pantalla inequívocos. |
| N02 | Dueño real de barra CUPRA | Vista, área y skin activa identificadas como parte del layout Full Link, no del escritorio. |
| N03 | Capacidades del receptor | Dos áreas compatibles declaradas/negociadas por el receptor; no inferir por versión de iOS, resolución estática ni mera existencia de símbolos. |
| N04 | Medición de ambos layouts | Render real, safe area y mapa táctil en coordenadas consistentes con el área de presentación; sin estirar, recortar, superponer ni desplazamiento de toques. |
| N05 | Transición coordinada en banco | Misma sesión; confirmación real del cambio y progreso cuando corresponda; política no cambia geometría durante contacto ni ante vista prioritaria. |
| N06 | Retorno independiente | El usuario puede volver a la UI OEM sin depender de detección de proximidad, y los controles esenciales permanecen accesibles. Retorno tras pérdida de sensor o sesión probado. |
| N07 | Seguridad y enlace | Revisión independiente de compatibilidad; runtime ARM y entorno de pruebas exactos; restauración ensayada antes de producir paquete. |

Conclusión: USB19 y el código público no proporcionan N01–N07 completos. No
se considera aprobada la fase 3B. Próximo insumo: una interfaz documentada
por el autor/proveedor o una referencia legítima de la misma versión para
completar N01–N03; después se valida N04–N07 fuera del vehículo.

Pruebas del nuevo buscador: **22 casos sintéticos**, incluidos los hashes
correcto e incorrecto, ausencia de digest fiable, rutas, clasificación de
getters frente a operaciones, exclusión de gráficos 3D, y bloqueo persistente
incluso con cinco archivos sintéticos coincidentes. El informe siempre devuelve
`vehicle_test_allowed: false`. Se mantienen inalteradas las fases anteriores.
