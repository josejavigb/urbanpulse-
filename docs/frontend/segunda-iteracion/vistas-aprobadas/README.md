# Vistas aprobadas de UrbanPulse

Fernando cerró la revisión el 27 de noviembre de 2026. Esta guía recoge las decisiones para móvil y escritorio. El HTML permite probar la intervención, la bandeja y la recuperación de acceso con datos simulados. Descárgalo desde GitHub y ábrelo en el navegador.

[Prototipo navegable](./vistas-aprobadas.html)

![Ficha de intervención, bandeja con prioridades urgentes, sesión caducada y acceso denegado a 390 px](./vistas-movil.jpg)

## Últimas decisiones

| Vista | Comportamiento acordado | Integración |
| --- | --- | --- |
| Técnico · Ficha de intervención | Desde el tablero se abre la ficha con ubicación, estado, editor de comentario y adjuntos, e historial. Una visita puede terminar con la incidencia todavía en curso. Registrar la resolución exige una nota y confirmación del servicio. | Juanjo integra la ficha, Fernando aporta el contrato de adjuntos y José valida la transición. [#231](https://github.com/josejavigb/urbanpulse-/issues/231) |
| Operador · Bandeja | La búsqueda siempre está visible. En móvil los filtros empiezan plegados y se aplican al cambiarlos. Incluir estado, categoría, fecha de creación desde y hasta, prioridad, distrito y departamento. Se puede quitar un filtro sin perder los demás. Al volver del detalle se conservan selección y filtros. | Javi, con búsqueda y paginación. [#204](https://github.com/josejavigb/urbanpulse-/issues/204) |
| Personal · Sesión caducada | Abrir una página de acceso dedicada. Después de identificarse, recuperar la ruta interna y los filtros de la consulta si la cuenta tiene permiso. | Nacho, identidad y navegación por rol. [#207](https://github.com/josejavigb/urbanpulse-/issues/207) |
| Personal · Acceso denegado | Conservar la sesión. Mostrar el aviso dentro del área autorizada y una acción «Ir a mi área». Por ejemplo, la auditora que abre el alta de personal puede volver a su registro de solo lectura. Los datos protegidos permanecen ocultos. | Nacho, junto con las autorizaciones del servicio. [#207](https://github.com/josejavigb/urbanpulse-/issues/207) |

## Decisiones del recorrido completo

- **Portada y acceso.** Variante Puerto, con el centro y el muelle de Málaga en volumen y sin etiquetas sobre el modelo. Logo a la izquierda, cuenta a la derecha y botón de sol o luna cerca de la cuenta. Fernando coordina [#202](https://github.com/josejavigb/urbanpulse-/issues/202) y [#203](https://github.com/josejavigb/urbanpulse-/issues/203).
- **Ciudadanía.** Mis incidencias en bandeja, alta por pasos, detalle centrado en el historial y mapa 2D de las incidencias propias. Distinguir primera visita de una búsqueda sin coincidencias. Avisos en orden de recepción con filtro por día y páginas de 10 o 20. Fernando coordina [#208](https://github.com/josejavigb/urbanpulse-/issues/208) y José integra los avisos en [#209](https://github.com/josejavigb/urbanpulse-/issues/209).
- **Mapas de trabajo.** Base satelital 2D para incidencias. El operador usa su mapa de operación y el técnico el de sus trabajos. Al tocar el mapa de una ficha se abre la misma incidencia como único marcador y se puede volver al detalle. Juanjo integra el detalle y Javi la coordinación entre lista y mapa. [#205](https://github.com/josejavigb/urbanpulse-/issues/205) · [#204](https://github.com/josejavigb/urbanpulse-/issues/204)
- **Estadísticas y territorio.** Periodos de 1 día, 1 semana, 1 mes, 6 meses, 1 año, 5 años y todo el histórico. El analista compara distritos y explora uno conservando periodo y filtros. El tablero técnico se centra en los trabajos asignados. [#216](https://github.com/josejavigb/urbanpulse-/issues/216)
- **Administración, auditoría y observabilidad.** Alta directa de personal por administración. Auditoría de solo lectura para el perfil autorizado. Observabilidad en administración con los indicadores definidos en DD-007, en ambos temas y sin panel de instrucciones de interpretación. [#210](https://github.com/josejavigb/urbanpulse-/issues/210) · [#206](https://github.com/josejavigb/urbanpulse-/issues/206) · [#217](https://github.com/josejavigb/urbanpulse-/issues/217)

## Comprobaciones para la integración

1. Registrar «Falta una pieza» en un trabajo en curso. Comprobar que la intervención aparece en el historial y que se conserva el estado. Después completar la reparación y registrar la resolución.
2. Filtrar la bandeja por prioridad urgente, departamento y fecha. Abrir una incidencia, volver y comprobar que siguen seleccionados los filtros. Probar también un intervalo sin resultados.
3. Dejar caducar la sesión durante una consulta de auditoría y volver a la misma consulta tras el acceso. Abrir el alta de personal con una cuenta auditora y comprobar que el registro permanece disponible y que el servicio deniega el alta.
4. Revisar anchos de 320, 390, 768 y 1366 px, ambos temas y los controles con teclado. Repetir los recorridos con los servicios correspondientes durante la integración.

La demostración simula sesión, identidades, avisos operativos, historial y cambios de estado en memoria. En la aplicación, identidad decide el acceso, búsqueda devuelve los resultados, incidencias gestiona comentarios y adjuntos, y ciclo de vida confirma las transiciones. Los indicadores y las series territoriales o de observabilidad se conectarán con sus respectivos contratos. La aprobación de la maqueta queda registrada en [#201](https://github.com/josejavigb/urbanpulse-/issues/201).
