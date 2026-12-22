# Verificación previa de las dependencias reales — H42.325.153

**22-12-2026. Preflight offline; ningún JAR del proveedor original está
confirmado disponible. No hay módulo instalable ni autorización de prueba.**

## Investigación actualizada

- El [repositorio original](https://github.com/jilleb/lg-moi3-hmi-plus/tree/256ae1b1c13ddefe3c61e41f770b86bbe19bc9bc)
  conserva como última release pública observada [v1.21 Beta / build 53](https://github.com/jilleb/lg-moi3-hmi-plus/releases/tag/v1.21beta).
  La [incidencia 60](https://github.com/jilleb/lg-moi3-hmi-plus/issues/60#issuecomment-7873468782)
  confirma que el ensayo del cockpit será público, pero el autor reserva sus
  versiones internas para sus propias pruebas. No se piden ni se buscan vías
  de acceso a sus paquetes privados. El último comentario observado no facilita
  la API de proximidad ni una referencia de compilación.
- GitHub code search de `CommonHmiServices` limitado a HMI+ devuelve cinco
  consumidores (gates, parámetros, monitores). La búsqueda de
  `getGlobalAslDatapool` devuelve el gate que ya conocemos. La búsqueda combinada
  `GlobalAslDatapool` y `registerService` no devuelve resultados. Esto no es
  evidencia de que no exista una implementación, sino de que no se ha localizado
  públicamente un registro/acceso global verificable.
- La [investigación de lipedesign sobre arquitectura HMI](https://github.com/lipedesign/mib3-moi3-lg-research/blob/e8efde797f24f7fb7b305d1a79649e5615580c45/docs/hmi.md#1-what-the-hmi-is--a-javaosgi-application-rendering-through-opengl-es)
  describe las aplicaciones Java/OSGi y distingue JAR de VW, DSI de LG y skins.
  Es contexto de arquitectura de otra referencia de firmware, no un binario,
  implementación ni garantía de compatibilidad para SE/CUPRA 1989. No se toman
  sus mecanismos de acceso al firmware ni se requieren cambios del vehículo.

## Preflight implementado

`verify_provider.py` acepta únicamente una referencia USB19 validada usando
el auditor del proyecto (40 hashes de payload, 16 módulos) y el digest de main
ya fijado en nuestro desarrollo. Esta coincidencia de referencia **no** es una
verificación criptográfica de autoría del fabricante o de permisos de acceso.

Prueba con los ficheros locales aportados: `main=MISSING`, `osgi=MISSING`,
`dsi=MISSING`, `compile=BLOCKED_INPUT`. No se ejecutó el compilador contra datos
originales: el ZIP USB19 contiene overlays, no el JAR proveedor original.

El verificador, cuando haya archivos de procedencia autorizada:

1. Comprueba los SHA-256 antes de leer tablas de constantes. OSGi y DSI se
   admiten solo con digest independiente fiable explícitamente facilitado.
   No calcula un digest del mismo fichero desconocido para elevarlo a fiable.
2. Rechaza rutas, duplicados, symlinks, ZIP excesivos, classpath externo en
   manifiesto, JAR multiversión, análisis incompleto y definiciones duplicadas
   de las cuatro clases críticas en dependencias auxiliares.
3. Verifica que el main define `CommonHmiServices`, `GlobalAslDatapool`,
   `ModelDatapoolObserver` y `ASLSystemPropertyManager`. Identifica métodos que
   devuelven tipos Common/Global/LocalDataSet y consumidores del getter como
   **pistas estáticas** para revisar; no prueba su visibilidad efectiva, propiedad,
   registro OSGi, vigencia o uso seguro. No muestra texto de recursos, constantes
   de cadena ni datos del coche. Los resultados detallados son locales.
4. Opcionalmente compila nuestras tres clases de producción contra esos JAR
   (classpath aislado, sin firmas de prueba, sin procesadores de anotaciones,
   fuente y bytecode Java 8). Una fuente de verificación independiente hace
   fallar la compilación si `APPROXIMATED` no es una constante de valor 1647.
5. Comprueba las cuatro referencias de métodos de la clase compilada y que los
   resultados se limitan a clases de diagnóstico con bytecode 52. Los elimina
   al terminar. No ejecuta clases proveedoras, no genera JAR, manifiesto,
   instalador, enlace ARM, ni ejecuta ninguna prueba en el vehículo.

## Uso local (solo con copia autorizada)

Sin disponer de originales, se obtiene el informe de bloqueo:

```sh
python3 -B docs/carplay-fullscreen/proximity-probe/verify_provider.py /ruta/local/USB19.zip
```

Con una copia autorizada existente de los JAR, ubicada fuera del repositorio
siguiendo el árbol de rutas descrito en BUILD.md, para análisis estático:

```sh
python3 -B docs/carplay-fullscreen/proximity-probe/verify_provider.py /ruta/local/USB19.zip --stock-root /ruta/local/referencia
```

Añadir `--compile` solicita únicamente la compilación offline; `--osgi-sha256`
(o `--dsi-sha256`, si se necesita) exige el SHA-256 de una fuente de confianza
independiente. El main puede bastar para verificar las firmas de la sonda;
OSGi es una dependencia para estudiar el mecanismo de adquisición, no prueba
que el servicio se registre allí. Si se solicita una dependencia auxiliar
faltante, errónea o ambigua, la compilación queda bloqueada. El resultado
`COMPILED_ABI_MATCH`, si se obtiene con originales, no admite una prueba de
coche: siguen faltando ciclo de vida real, enlace ARM y ejecución en banco.
No se suben archivos del vehículo ni material propietario a GitHub.

## Validación automatizada

13 regresiones nuevas, incluida compilación end-to-end con JAR sintético
explícito, constante errónea, método ausente, digest inválido, clases requeridas
faltantes, rutas inseguras, dependencias no verificadas y bloqueo de ejecución.
Las pruebas no acreditan el proveedor, aunque el compilador sí sea real.
Se ejecutan desde `test-probe.py`, ya incluido en la CI Java 8 de la rama.

## Decisión y condiciones para avisar al propietario

No se puede validar más del ABI auténtico sin el JAR real. Se necesita
una copia autorizada de `MIBHMI-STD-H42.325.153-bin.jar` del firmware correcto,
y el `osgi.jar` con su digest independiente para la revisión de servicios.
No hace falta bajar al coche, exportar diagnósticos de nuevo, instalar una beta
o intentar obtener archivos por técnicas no autorizadas. Cualquier documentación
del propietario del servicio/ciclo de vida aportada por mantenedor puede desbloquear
parte de la revisión sin transferir binarios. Una vez superado el enlace y
ensayo en banco, se preparará una prueba monitorizada de solo lectura y con
vehículo estacionado; el redimensionado se mantiene bloqueado por su propio gate.
