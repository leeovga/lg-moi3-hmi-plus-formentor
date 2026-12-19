# CarPlay Digital Cockpit — contrato Java entre menú y gestor

**Estado:** experimental aislado, no instalable.
**Rama:** feature/carplay-cluster.
**Base:** [06959ee](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/commit/06959eef4502069fd3204e3a9f784b7aab2a9dce).
**Objetivo:** CUPRA Formentor 2022, LG MOI3, firmware 1989 SE, HMI H42.325.153.

Esta fase sigue la [adaptación del menú](../carplay-menu-adaptation) y el
[modelo de superficies y receptor](../../Tools/moi3-aa-cluster/tests/SURFACE-ADAPTER.md).
El código reside aquí, fuera del árbol de construcción de la HMI. No se
aplica el parche anterior, no se conecta un receptor ni se cambia el firmware.

## Arquitectura

```text
Menú HMI+ (futuro binding a las filas Java)
        |  View sin identificadores / preferencia en memoria
        v
MenuSessionBridge (este candidato)
        |  Request: id + revisión + encarnación esperadas + binding STOP
        |  Snapshot: evidencias + estado + fuente + respuesta correlacionada
        v
SessionContract.Port (interfaz)
        |
        +-- SimulatedManager: fixture exclusivamente para pruebas locales
        |
        +-- Futuro gestor real: política + adaptador autorizado
                     |
             Receptor y guard exactos de USB67/1989 (pendientes)
```

| Archivo | Responsabilidad |
| --- | --- |
| [SessionContract.java](SessionContract.java) | DTOs inmutables, enums, validación estructural y puerto de lectura/solicitud. |
| [MenuSessionBridge.java](MenuSessionBridge.java) | Proyección de vista, consentimiento local, confirmación ligada a una revisión, una solicitud sin resolver y reconciliación. |
| [SimulatedManager.java](SimulatedManager.java) | Gestor/receptor sintético serializado para ejercitar el contrato; todos sus datos de identidad, propiedad y vídeo son inventados. |
| [SessionBridgeTest.java](SessionBridgeTest.java) | Casos funcionales y adversos sin hardware. |
| [test-java-contract.py](test-java-contract.py) | Compilación y ejecución temporal reproducible. |

El código no implementa un segundo controlador real, no importa
CarplayTrialSettings ni usa archivos de configuración, red, comandos,
servicios, API de guard, binarios ni permisos del vehículo. No se añade
CarPlay como valor del selector Android Auto. El modelo Python anterior
continúa siendo la referencia de aceptación del adaptador, no se sustituye.

## Contrato de lectura y acción

Snapshot incluye encarnación del gestor, revisión monótona, fase, fuente,
motivo enumerado, identidad opaca de sesión si procede, pruebas
triestado (YES/NO/UNKNOWN), última resolución de solicitud y comprobante
correlacionado de recuperación. Los DTOs son inmutables y rechazan
combinaciones estructuralmente incoherentes, por ejemplo Live sin prueba
positiva de vídeo/propiedad, Ready sin fuente nativa o restauración con
fuente confirmada. La propia vista no expone los identificadores. No se
definen nombres de campos de protocolo nativo, serialización, ruta IPC,
frecuencias de polling ni timeouts reales.

- **START**: solo desde IDLE/ERROR, consentimiento temporal, fuente nativa
  verificada, sin sesión, propiedad no retenida y seis pruebas positivas:
  perfil, activos autorizados, vehículo detenido, AA libre, ruta nativa
  sin dueño y recibo limpio. La confirmación queda ligada al snapshot;
  cualquier cambio requiere confirmación nueva. El gestor debe revalidar
  todo bajo el mecanismo de exclusión antes de actuar.
- **STOP**: sobre un binding concreto y una revisión todavía vigente,
  con propiedad positiva; no requiere que el usuario vuelva a armar la
  preferencia. Ninguna acción puede afectar una sesión diferente.
- La llamada submit no demuestra aceptación ni proyección. Solo una
  resolución correlacionada por ID, acción y revisión permite liberar la
  solicitud pendiente. No se repite por timeout, excepción, lectura
  perdida ni respuesta ajena.
- Un snapshot fresco es un compromiso del futuro puerto. El menú no
  puede probar frescura, propiedad o causalidad físicamente por sí solo.
  Una revisión anterior, una mutación de contenido para la misma
  revisión o un cambio de encarnación bloquean el puente; no se retoma
  automáticamente la identidad anterior. Una lectura ausente/incierta
  oculta la fuente activa; al recuperar una lectura coherente se puede
  reconciliar. RECOVERY_REQUIRED mostrado por incertidumbre de la vista
  no implica que el gestor haya entrado en esa fase.
- Una sesión observada no puede desaparecer de la vista por una simple
  etiqueta Idle/Error: debe llegar un comprobante posterior, de la misma
  sesión, creado por el gestor tras readback completo. Un comprobante
  antiguo o ajeno no sirve. El gestor en RECOVERY_REQUIRED no se libera
  mediante reset de la preferencia ni reintento.
- En la demo el fixture considera las transiciones Starting, Ready,
  Live, Restoring, Idle/Error y RecoveryRequired. Simula pérdida de
  propiedad/gate/vídeo, secuencias antiguas, cambio de generación,
  desconexión, identidad y ocho afirmaciones de recuperación. No
  reproduce todos los eventos internos del supervisor ni todos los
  detalles de la política Python.

| Estado mostrado | Fuente | Acción disponible* |
| --- | --- | --- |
| UNAVAILABLE | Desconocida o verificada por gestor | Ningún inicio |
| IDLE / ERROR recuperado | Fuente verificada | Solicitar inicio manual si todas las pruebas son positivas |
| STARTING | Nativa o desconocida | Parada si propiedad confirmada |
| READY | Nativa | Parada si propiedad confirmada |
| LIVE | CarPlay verificado | Parada si propiedad confirmada |
| RESTORING | Desconocida | Esperar readback |
| RECOVERY_REQUIRED | Desconocida | Bloqueado |
| Respuesta pendiente / lectura perdida | Desconocida | Bloqueado hasta reconciliación |

*Las capacidades derivan del snapshot actual, no solo del nombre de
fase. Un ACK no es Live. Una preferencia no es autorización del receptor.

## Validación reproducible

Desde la raíz del fork, con Python 3, Git y un JDK 9+:

```sh
python3 docs/carplay-session-contract/test-java-contract.py
python3 docs/carplay-menu-adaptation/test-native-menu.py
node --test docs/carplay-menu-prototype/test-menu.cjs
python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_*.py'
```

El nuevo script compila los cuatro Java a un directorio temporal,
verifica bytecode 52 (Java 8) y ejecuta los escenarios. No instala nada.
Resultado local JDK 21: **34 escenarios, 573 comprobaciones aprobadas**.
El JDK del entorno no tiene firmas de plataforma para --release 8;
se usó -source 8 -target 8. No se ha certificado compatibilidad de
API Java 8 ni linkage con JARs del fabricante.

| Familia | Comprobación |
| --- | --- |
| Admisión | Cada una de seis pruebas NO/UNKNOWN bloquea; fuente Android Auto/UNKNOWN no se reutiliza. |
| Confirmación | Consentimiento, cancelación, cambio de revisión y comprobación en despacho. |
| Correlación | Inicio/parada duplicados, identidad/revisión ajenas, disposición de otra acción, lectura no fresca. |
| Ciclo | Starting → Ready (nativa) → Live → Restoring → Idle; Live exige gate, propiedad y vídeo vigente. |
| Desconexión | Starting, Ready y Live; sin reconexión automática; 20 ciclos con 20 aperturas y 20 restauraciones lógicas. |
| Recuperación | Cada condición ausente, timeout, boot cambiado, comprobante ausente/antiguo/ajeno. |
| Fallo comunicación | Entrega desconocida antes/después de despacho, respuesta de parada perdida, lectura caída; no se reenvía. |

Regresión: 183 comprobaciones Java del parche precedente correctas;
24/24 pruebas Node de la maqueta; 116 pruebas Python (113 correctas,
3 fallos upstream esperados, 0 inesperados). No se repite C en esta fase.

## Siguiente puerta de integración

1. **Binding real de presentación**: conectar View a las filas previamente
   adaptadas, mapear Phase/Reason a textos ES/EN y condiciones de acción,
   y sustituir el modelo solo tras compilar con los JARs autorizados.
   El puerto por defecto debe permanecer indisponible; jamás empaquetar
   SimulatedManager ni conectar sus pruebas positivas a producción.
2. **Gestor único real**: trasladar o enlazar las decisiones del gestor
   y adaptador previos; no crear un controlador de receptor duplicado.
   Obtener identidad irrepetible de cliente/gestor y binding nativo
   autorizado; no usar los tokens fixture ni inferir la propiedad.
3. **Entrega, concurrencia y reinicio**: el fixture tiene un cliente
   serializado. Solo retiene la última resolución. El puerto real debe
   garantizar deduplicación, resolución duradera para todas las
   solicitudes ambiguas, causalidad de la restauración, exclusión y
   persistencia del recibo incluso si se reinicia la HMI. El bridge de
   este candidato mantiene el bloqueo en memoria, no lo conserva tras
   reiniciar. No es un sustituto de la protección del gestor.
   Integrar lectura y despacho fuera del hilo gráfico, con entrega
   serializada de snapshots. Las llamadas síncronas del fixture no
   prueban concurrencia, rendimiento ni latencia.
4. **Validación nativa**: inventario autorizado USB67 y perfil 1989 SE,
   compilación completa, simulador de HMI, banco con instrumentación
   independiente, corrección de los tres fallos caracterizados del
   supervisor original. Solo luego se podrá plantear la matriz física
   Apple Maps por USB/inalámbrica con ambos teléfonos. Google Maps/Waze
   siguen pendientes. No se ha instalado o ejecutado nada en el vehículo.

Se conserva la licencia y atribución del proyecto
[original HMI+](https://github.com/jilleb/lg-moi3-hmi-plus).
