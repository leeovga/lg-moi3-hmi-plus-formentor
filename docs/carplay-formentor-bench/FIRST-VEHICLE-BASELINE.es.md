# Primera prueba de referencia — CUPRA Formentor

**Observación de CarPlay normal. NO es una prueba de nuestra integración de mapa en el Digital Cockpit.**

Vehículo: Formentor 2022, 1.5 TSI 150 CV. Datos comunicados: 1989,
H42.325.153, HMI+ Beta 1. Disponibles iPhone 18 Pro y iPhone 15 Plus.
USB67 autorizado: pendiente.

## Antes de probar

- Coche estacionado en un lugar seguro; no realizar ninguna prueba mientras se conduce.
- Mantener la instalación actual y los ajustes normales. No actualizar HMI+, no instalar nuestro código, no entrar en menús de ingeniería ni activar opciones experimentales de CarPlay cluster.
- Confirmar si la versión exacta de firmware, HMI y HMI+ coincide con lo comunicado. Enviar una foto recortada de las pantallas de versión, sin VIN, identificadores, direcciones ni información personal. Confirmar también la versión exacta de iOS en ambos teléfonos.
- Si el coche presenta una anomalía previa o el cuadro/instrumentos no están normales, no continuar.

## Prueba inicial CP01

Con el teléfono conectado por el método habitual y el coche estacionado:
1. Comprobar que CarPlay normal se abre en la pantalla central.
2. Abrir Apple Maps en esa pantalla sin introducir un destino personal ni circular.
3. Observar si el cuadro original mantiene sus indicadores y avisos normales y si el audio/control habitual funciona. No cambiar la fuente del cockpit para este ejercicio.
4. Finalizar la conexión por el método normal del teléfono/vehículo. Comprobar visualmente que vuelve al estado habitual.
5. Si aparece una anomalía, pantalla bloqueada, pérdida de instrumentos/avisos o no vuelve a su estado normal, detener las pruebas. No intentar corregirlo mediante cambios experimentales, reinicios forzados o reinstalaciones. Consultar el procedimiento oficial/soporte si es necesario.

Solo si no hay incidencias, repetir la misma comprobación para las otras
combinaciones, utilizando las conexiones normales previamente disponibles.
No es necesario probar desconexiones forzadas, fallos intencionados ni
velocidad/movimiento.

| ID | Teléfono | Transporte | CarPlay central | Apple Maps central | Cockpit normal | Audio normal | Desconexión normal | Vuelta a referencia |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| CP01 | iPhone 18 Pro | Cable | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente |
| CP02 | iPhone 18 Pro | Inalámbrico | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente |
| CP03 | iPhone 15 Plus | Cable | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente |
| CP04 | iPhone 15 Plus | Inalámbrico | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente | Pendiente |

Responder con OK / fallo / no observado por columna. Si aparece un fallo,
indicar solo cuál y cuándo se observó, sin datos personales. No hace falta
completar cuatro casos seguidos. Se puede partir solo de CP01.

Opcional: si **la versión oficial que ya está instalada** tiene la opción
documentada de exportar diagnósticos, podemos revisar posteriormente una
copia local autorizada y depurada. No es requisito para esta primera
observación. No instalar una nueva versión para obtener logs; no enviar
archivos íntegros con datos personales o rutas. Los nombres de los ficheros
exportados pueden variar entre versiones.

## Qué confirma y qué no

Los resultados permiten documentar la referencia de funcionamiento normal
antes de cualquier prueba experimental. No verifican la ruta secundaria,
la propiedad de la superficie, el receptor nativo, el vídeo del cockpit
ni la recuperación tras una intervención técnica.

Tras la referencia, sigue pendiente la autorización USB67 y los controles
de compatibilidad/ABI, propiedad, presentación, recuperación y pruebas en
banco. No se realizará una prueba experimental real en el coche únicamente
por haber completado esta lista.
