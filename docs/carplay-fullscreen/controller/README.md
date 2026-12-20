# Fase 2 · Controlador offline de pantalla completa CarPlay

Prototipo aislado para el perfil de referencia del Formentor 2022, firmware
1989 / HMI H42.325.153. **No es un instalador, un componente nativo, una
validación del receptor Full Link ni una prueba real del vehículo.**
Los identificadores, las pruebas de capacidad y los tokens del simulador son
sintéticos: no prueban que el firmware exponga ninguna API equivalente.

## Contrato de la política

- Cada instancia se vincula a una identidad de arranque, sesión, inventario,
  pantalla, perfil de firmware y transporte exactos. Nunca traslada una
  autorización de una sesión a otra. El perfil sintético MQB37_SE_HIGH_EU es
  una etiqueta de prueba y no una lectura del vehículo.
- Solo emite una intención de ampliación tras una secuencia continua de
  muestras FAR frescas, con todo el contexto admitido, controles esenciales
  accesibles y una salida nativa independiente comprobada externamente.
  NEAR, UNKNOWN, discontinuidad o pérdida de señal invalidan la espera.
- Una intención tiene versión y dueño esperados. El adaptador futuro deberá
  comprobar atómicamente estas condiciones y los permisos de transición
  justo antes de actuar. La confirmación de una intención no equivale
  a geometría real: se requiere una lectura independiente, fresca y posterior.
- NEAR o una pérdida de condiciones activan la política de retorno. Se
  requiere propiedad exacta y contexto apto; no se cambia geometría con
  interacción en curso o una vista prioritaria. Si no se puede acreditar
  el retorno seguro, se bloquean nuevas órdenes. Un bloqueo **no** significa
  que la interfaz física se haya restaurado. La salida nativa independiente,
  recuperación y diario de sesiones deben verificarse antes de integrar.
- Ante una pérdida de condiciones o un rechazo se inhibe una nueva
  expansión en esa instancia de sesión. El retorno manual es una petición
  de política, no una implementación del acceso de emergencia original.
- El prototipo no contiene llamadas de firmware, listeners, parches de
  receptor, cambios de resolución, dependencias HMI+ ni configuración activa.

## Reproducción

Desde la raíz del repositorio:

```sh
python3 docs/carplay-fullscreen/controller/test-controller.py
```

El ejecutor crea y elimina un directorio temporal, compila las dos clases,
comprueba que el bytecode de todas las clases sea versión 52 y ejecuta la
batería de pruebas. Usa JDK con javac o el módulo jdk.compiler. En el entorno
de desarrollo se usó JDK 21 con `-source 8 -target 8` porque la imagen no
incluía los símbolos para `--release 8`; el compilador emitió las advertencias
de bootstrap esperadas. La comprobación de bytecode no acredita que el runtime
nativo del MOI3 acepte ni deba cargar estas clases.

Resultado del 20 de diciembre de 2026: **60 grupos correctos, 100 ciclos
completos simulados**, 50 por cable y 50 inalámbricos. Incluyen matriz de
admisión, pérdida de sensor, rebotes, temporización, propiedad, interacción,
confirmaciones, geometría, controles, audio, desconexión y retorno.
Los tiempos de la simulación están reducidos (300 ms de espera); los 3 segundos
propuestos para el menú real todavía no se han calibrado.

## Puerta de paso a fase 3

Pendiente: FS02–FS04 con coche estacionado y software vigente, identificación
autorizada de la barra CUPRA y del contrato de presentación de Full Link,
prueba independiente de geometría/área segura/tacto y salida OEM,
y verificación de prioridad nativa y recuperación. Si no existe ese contrato,
no se instala ni se activa nada en el vehículo. No se toca el Digital Cockpit.
