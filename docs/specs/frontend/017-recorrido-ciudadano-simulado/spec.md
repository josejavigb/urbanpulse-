---
estado: borrador
modulo: frontend
rf: [RF03, RF04, RF05, RF06]
autor: Fernando Pinilla Molina
fecha: 2026-12-04
---

# 017 · Recorrido ciudadano con fallos reproducibles

Fernando necesita recorrer la bandeja, el alta y el detalle mientras se completan el modelo de reportes y el almacenamiento externo. La decisión visual está en #201 y la entrega en #208. La bandeja ya consume los filtros entregados en #193 mediante #276.

## Criterios de aceptación

1. Desde «Mis incidencias» se puede crear un reporte en una bandeja vacía. Con un reporte existente y un filtro incompatible aparecen el mensaje de filtros y la acción para limpiarlos.
2. En un alta con dos archivos, se confirma el reporte y se rechaza expresamente el segundo archivo antes de guardarlo. En el detalle se puede seleccionar y enviar solo ese archivo. Quedan un alta y dos adjuntos con identificadores distintos.
3. Una lectura de la bandeja puede fallar por pérdida de red. Restablecer la conexión y pulsar «Reintentar incidencias» recupera los datos.
4. Los controles se pueden accionar con teclado y usar a 360 px. El desarrollo habitual y la compilación de distribución siguen usando la API del proyecto.
5. Cada respuesta sintética tiene responsable y condición de sustitución en el plan. La prueba de rechazo conocido se distingue de una escritura de resultado incierto, que exige conciliación en #198 y #200.

## Límites

El recorrido usa las pantallas actuales. Los datos se guardan en memoria en la pestaña de vista previa y se reinician al recargar o cambiar de escenario. El login real, los permisos del personal, el vínculo entre reportes y los servicios externos conservan sus issues de implementación. Las operaciones ajenas al recorrido responden con error en el simulador.
