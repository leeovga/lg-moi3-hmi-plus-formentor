# Referencia pública USB53 — auditoría de CarPlay en pantalla central (2026-12-21)

**Estado: interfaz nativa no verificada; no instalar.** Investigación independiente del Digital Cockpit.

## Procedencia

- [HMI+ 1.21 Beta USB53](https://github.com/jilleb/lg-moi3-hmi-plus/releases/tag/v1.21beta).
- Archivo: HMIPlus-1.21-Beta-MOI3-1988-1989-USB53-full.zip (11.841.458 bytes).
- SHA-256 calculado y coincidente con la API de la release: a3f914cc1c78204bd4d1d320436537d2d4cbf549f26b35f275c20b9c645116b1.
- Inspección ZIP acotada en memoria mediante Archive y scan_jar existentes. No se ejecutó código del paquete ni se conectó un vehículo.

## Resultados

| Comprobación | Resultado |
| --- | --- |
| Software y HMI declarados | 1988, 1989 / H42.325.153 |
| Huellas de payload declaradas | 48/48 coinciden |
| Módulos (manifiesto, properties y JAR) | 21/21 coinciden; loader también |
| Inventario de clases | 456/456 interpretadas en 22 JAR; versión de clase 52 (Java 8) |
| Nuevos módulos respecto de USB19 | time, visualizer, hmi-monitor, picture-frame, signal-scope |
| Main JAR, viewhandler y receptor originales | Huellas esperadas coinciden entre ambos manifiestos; ninguno de los tres originales está incluido |
| DSI y OSGI originales | No incluidos ni huellas fiables en los manifiestos |

Los cinco módulos adicionales no aportan símbolos de proyección reconocidos por el clasificador. Tile-extender y tile-runtime presentan idéntico inventario de símbolos clasificados que USB19, pese a cambiar sus hashes.

Pistas existentes: GeneralService/isFullLinkActive (Full Link genérico), ConfigurationManagerImpl (getters de ancho/alto CarPlay) y NativePerformanceGate (proximidad de widgets). Cero operaciones de cambio de área de proyección, de retorno específico o de entrada táctil específica reconocidas por el clasificador. No demuestra su ausencia en el sistema original: se trata de un escaneo heurístico del overlay. No hay prueba de negociación dinámica, titularidad de la barra ni restauración.

## Siguiente requisito

No confundir un archivo público válido de HMI+ con las dependencias originales del fabricante. Mantener el controlador bloqueado. Obtener una referencia autorizada coincidente o una API soportada documentada y acceso a banco. Verificar los cinco componentes originales y el dueño activo de Full Link; demostrar en banco la transición de área, mapa táctil, vistas prioritarias y retorno independiente antes de generar un candidato para el vehículo parado. Ver [investigación nativa](README.md) y [banco](../bench/README.md).

No se publican archivos privados, binarios, registros diagnósticos ni datos personales. No se modifica el proyecto original ni su instalador.
