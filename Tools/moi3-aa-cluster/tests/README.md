# CarPlay — banco de pruebas offline

Complemento de la [especificación de integración](../../../docs/CARPLAY-CLUSTER.md). Rama de investigación: feature/carplay-cluster; no instalable en el vehículo.

## Ejecución reproducible

Desde la raíz del repositorio, con un compilador C11:

```sh
cc -std=c11 -Wall -Wextra -Werror -pedantic Tools/moi3-aa-cluster/tests/test_carplay_stream.c -o /tmp/test-carplay
/tmp/test-carplay
cc -std=c11 -Wall -Wextra -Werror -pedantic -fsanitize=address,undefined -g Tools/moi3-aa-cluster/tests/test_carplay_stream.c -o /tmp/test-carplay-sanitized
/tmp/test-carplay-sanitized
```

Resultado local del 19/12/2026: 10/10 grupos aprobados tanto con GCC 14.2.0 y compilación estricta como con AddressSanitizer y UndefinedBehaviorSanitizer; se desactivó únicamente LeakSanitizer mediante ASAN_OPTIONS=detect_leaks=0 porque el entorno de ejecución bajo ptrace no admite su comprobación. No se certifica ausencia de fugas. Se verificó el blob del parser upstream cd04b3cbf23fbc5bdc1ec53cead5810f1993fff1 y se mantuvo sin cambios.

| Grupo | Cobertura |
| --- | --- |
| 1 | CONFIG, descarte pre-IDR, primer IDR, fotogramas y STOP |
| 2 | Todos los puntos de corte de CONFIG |
| 3 | Varios registros por lectura y fragmentación byte a byte |
| 4 | Cabeceras inválidas |
| 5 | SPS/PPS y rechazo de resolución 1280 × 720 |
| 6 | NAL inválida, ausencia de slice y discrepancia de IDR |
| 7 | Orden de paquetes, generación y PTS |
| 8 | Tamaño máximo de 1 MiB y rechazo de excesos |
| 9 | Error persistente y reinicialización del parser |
| 10 | STOP, nueva generación y rechazo de repetición |

Estas pruebas son del parser AIDM local, no del transporte AirPlay/CarPlay ni del decodificador H.264. SPS/PPS generados desde vídeo negro sintético de 1280 × 480; las slices son stubs estructurales. Las pruebas no comprueban todavía el receptor, la presentación real, los tiempos de recuperación, las regresiones de Android Auto ni la compatibilidad con aplicaciones.

## Matriz de compatibilidad objetivo (pendiente)

Vehículo objetivo: CUPRA Formentor 2022, 1.5 TSI 150 CV, LG MOI3 1989, HMI H42.325.153. Versiones iOS indicadas por el propietario; pendientes de verificación durante la prueba. Cada celda representa un caso independiente.

| Prioridad / aplicación | iPhone 18 Pro USB | iPhone 18 Pro inalámbrico | iPhone 15 Plus USB | iPhone 15 Plus inalámbrico |
| --- | --- | --- | --- | --- |
| P1 Apple Maps | Pendiente | Pendiente | Pendiente | Pendiente |
| P2 Google Maps | Pendiente | Pendiente | Pendiente | Pendiente |
| P3 Waze | Pendiente | Pendiente | Pendiente | Pendiente |

Sistema objetivo de ambos iPhone: iOS 27.3. Priorizar USB por reproducibilidad inicial, luego conexión inalámbrica; repetir en ambos modelos. Verificar inicio de sesión, mapa secundario real, indicaciones, desconexión, regreso a navegación original y exclusividad respecto a Android Auto. Una aplicación que no emite mapa secundario se registra como no compatible, sin intentar duplicar el mapa principal.

Siguiente etapa: dobles de prueba del supervisor de sesión y simulación de restauración. Mantener el modo experimental desactivado; no realizar pruebas en coche hasta verificar dependencias específicas del firmware y superar banco, revisión técnica y autorización de prueba estacionaria.
