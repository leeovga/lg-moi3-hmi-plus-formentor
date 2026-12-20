# CarPlay Fullscreen — plan de pruebas y criterios
## Perfil objetivo

LG MOI3, firmware 1989, HMI H42.325.153, CUPRA Formentor 2022.
Dos transportes previstos: CarPlay por USB y Wi-Fi. Las pruebas normales de CarPlay
previas permiten una referencia inicial; no prueban cambios de geometría ni
comportamientos nuevos de proximidad en la sesión principal.

### Fase 1: observación sin modificar software (FS01–FS04)

Hacer todas las comprobaciones con el vehículo estacionado. No instalar paquetes
experimentales, no abrir menú de ingeniería, no usar OBD ni tocar firmware.
No fotografiar VIN, datos de cuentas, ubicaciones privadas ni rutas personales.
No provocar alertas de seguridad; observar únicamente la operación normal.

| ID | Acción | Registrar |
|---|---|---|
| FS01 | En inicio HMI+, esperar sin tocar y aproximar la mano sin contacto; alejarla | Títulos ocultos/visibles, tiempo aproximado, si vuelve al estado anterior; hardware confirmado con observación directa. |
| FS02 | Abrir CarPlay normal por cable, acercar y alejar la mano sin tocar | Aspecto de la barra CUPRA y CarPlay, si hay una reacción observable; no se espera que la barra desaparezca. |
| FS03 | Repetir FS02 inalámbrico | Mismos datos; comparar si el modo de conexión cambia el comportamiento. |
| FS04 | Usar controles existentes de climatización y retorno a Full Link, volver a inicio y desconectar normalmente | Barra original visible, controles accesibles, audio y pantalla normales; ningún modo de recuperación experimental. |

Nota: FS01 ya tiene un resultado positivo comunicado por el propietario; repetir
solo si resulta útil para documentar una referencia reproducible. Una ausencia de
cambio visual en FS02/FS03 no demuestra que la señal no se publique en Full Link.
No confundir la barra Apple con la barra de CUPRA.

## Fases 2 y 4: pruebas offline

Estados conceptuales: NATIVE (estado seguro observado), EXPANSION_PENDING,
EXPANDED (verificado), RESTORE_PENDING, LOCKED (no se sabe que la UI esté restaurada).
La selección de vista nunca convierte automáticamente una orden en evidencia.
Reloj monotónico; pruebas deterministas. Cada transición se asocia a la sesión,
versión de observación y dueño exacto; se ignoran respuestas tardías de sesiones
anteriores. El modelo no escribe en ninguna interfaz nativa.

| ID | Escenario | Resultado esperado |
|---|---|---|
| FT01 | Función desactivada / habilidad no anunciada / sistema distinto de 1989 | NATIVE, cero órdenes |
| FT02 | Entrada a sesión; señal UNKNOWN u obsoleta | NATIVE, cero órdenes |
| FT03 | Fresh FAR estable + sin interacción, propiedad y controles confirmados | Una solicitud de expansión al finalizar retardo; no confirmar hasta lectura independiente |
| FT04 | NEAR antes del fin del plazo | Cancelar retardo, mantener NATIVE |
| FT05 | NEAR estable en EXPANDED | Solicitud de restauración prioritaria, una sola vez, si dueño y contexto son exactos |
| FT06 | Mano cerca mantenida / abre el control de climatización | Permanecer en modo de fábrica; no ocultar |
| FT07 | Oscilaciones NEAR/FAR o muestras duplicadas | Sin cambios repetidos ni bucles; reiniciar la espera si corresponde |
| FT08 | Toque activo o evento táctil pendiente | No cambiar geometría mientras dura la interacción; asegurar salida nativa independiente |
| FT09 | Cambio de área | Confirmar tamaño renderizado y áreas seguras; verificar correspondencia de todas las zonas táctiles sin recorte ni desplazamiento |
| FT10 | Aviso, entrada en cámara/estacionamiento, otra UI prioritaria | Prevalece UI de fábrica; nunca ocultar ni interferir con esas funciones |
| FT11 | Desconexión normal / cambio de aplicación | Retorno original verificado; no autoarranque |
| FT12 | Sensor deja de actualizarse / se deshabilita | Restaurar si se acredita propiedad; si no, bloquear sin escritura ciega |
| FT13 | Acknowledgement ausente, tardío o versión distinta | No afirmar EXPANDED; recuperación condicional, bloqueo si ambigua |
| FT14 | Receptor no admite cambio de view area / touch readback incompleto | No expandir; mantener o recuperar NATIVE |
| FT15 | Restauración parcial/errónea/desconexión durante restauración | Bloqueo y diagnóstico; nunca reintentos destructivos |
| FT16 | Sesiones repetidas, arranque en frío, cambio de transporte | Sin estado ni listeners residuales, sin orden sobre identidad anterior |
| FT17 | Android Auto, radio, Home, teléfono y ajustes HMI+ | Sin cambios ni regresiones |
| FT18 | Retorno manual independiente del sensor; sensor bloqueado en FAR | Acceso inmediato a controles esenciales y salida nativa; si no existe mecanismo fiable, prohibir expansión |
| FT19 | Pérdida de identidad/propiedad o estado desconocido de vista prioritaria | No ordenar mutaciones contra otra vista, bloquear e informar |
| FT20 | Reloj retrocede, desbordamiento, muestras fuera de orden, fusibles de tiempo | Rechazo explícito; sin bucles ni efectos sobre identidad desconocida |

Repetir ambos transportes con simulación de 50 ciclos; medir transiciones, no fijar
latencias finales sin datos. El plazo de 3 s cuenta desde FAR comprobado e interacción
inactiva; debe cancelarse ante NEAR, contacto, prioridad o pérdida de evidencia.
Un cambio de tamaño por sí solo no confirma la corrección del mapeo táctil.

## Fase 6: aceptación estacionaria

Solo tras confirmar gates de fases 2–5, con referencia autorizada, build compatible,
procedimiento de recuperación ensayado fuera del vehículo y revisión de seguridad.
Empezar por una sesión normal y después probar manualmente una transición verificada
en una zona segura; automatización por proximidad solo si aquella pasa. Abortamos
ante cualquier fallo de display, táctil, climatización/desempañado, avisos,
instrumentos, audio o retorno de la interfaz. Nunca conducir con el prototipo.
Pruebas sobre cable y Wi-Fi, distintas apps, orientación/posiciones nativas soportadas,
ciclos de conectar/desconectar y retorno manual. Conservar evidencia redaccionada
de los resultados sin publicar información personal. Las pruebas estacionarias no
acreditan por sí mismas la seguridad en circulación.
