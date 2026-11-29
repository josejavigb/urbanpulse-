# Vistas aprobadas de UrbanPulse

Fernando cerró la revisión el 27 de noviembre de 2026. Esta guía recoge las decisiones para móvil y escritorio. El HTML permite probar la intervención, la bandeja y la recuperación de acceso con datos simulados. Descárgalo desde GitHub y ábrelo en el navegador.

[Prototipo navegable](./vistas-aprobadas.html)

![Ficha de intervención, bandeja con prioridades urgentes, sesión caducada y acceso denegado a 390 px](./vistas-movil.jpg)

## Últimas decisiones

| Vista | Comportamiento acordado | Integración |
| --- | --- | --- |
| Técnico · Ficha de intervención | Desde el tablero se abre la ficha con ubicación, estado, editor de comentario y adjuntos, e historial. La visita se guarda como comentario o adjunto de `incidents` y la incidencia sigue en curso. `lifecycle` registra un cambio de estado cuando hay una transición. Resolver exige una nota y confirmación del servicio. | Juanjo integra la ficha, Fernando aporta el contrato de adjuntos y José valida la transición. [#231](https://github.com/josejavigb/urbanpulse-/issues/231) · [Permisos por asignación #192](https://github.com/josejavigb/urbanpulse-/issues/192) |
| Operador · Bandeja | La búsqueda siempre está visible. En móvil los filtros empiezan plegados y se aplican al cambiarlos. Incluir estado, categoría, fecha de creación desde y hasta, prioridad, distrito y departamento. Se puede quitar un filtro sin perder los demás. Al volver del detalle se conservan selección y filtros. | Los filtros en la URL están en `develop`. Buscar por referencia o título y coordinar la selección con el mapa siguen pendientes. [PR #253](https://github.com/josejavigb/urbanpulse-/pull/253) · [#204](https://github.com/josejavigb/urbanpulse-/issues/204) |
| Personal · Sesión caducada | Abrir una página de acceso dedicada. Después de identificarse, recuperar la ruta interna y los filtros de la consulta si la cuenta tiene permiso. | Nacho, identidad y navegación por rol. [#207](https://github.com/josejavigb/urbanpulse-/issues/207) |
| Personal · Acceso denegado | Conservar la sesión. Mostrar el aviso dentro del área autorizada y una acción «Ir a mi área». Por ejemplo, la auditora que abre el alta de personal puede volver a su registro de solo lectura. Los datos protegidos permanecen ocultos. | Nacho, junto con las autorizaciones del servicio. [#207](https://github.com/josejavigb/urbanpulse-/issues/207) |

## Decisiones del recorrido completo

Estas vistas recogen el diseño acordado. Los issues enlazados indican las integraciones pendientes de cada recorrido.

- **Portada y acceso.** Variante Puerto, con el centro y el muelle de Málaga en volumen y sin etiquetas sobre el modelo. Logo a la izquierda, cuenta a la derecha y botón de sol o luna cerca de la cuenta. Fernando coordina [#202](https://github.com/josejavigb/urbanpulse-/issues/202) y [#203](https://github.com/josejavigb/urbanpulse-/issues/203).
- **Ciudadanía.** Mis incidencias en bandeja, alta por pasos, detalle centrado en el historial y mapa 2D de las incidencias propias. Distinguir primera visita de una búsqueda sin coincidencias. En Avisos se conserva el orden de recepción. El listado ya admite `pageSize=10` o `pageSize=20` en la API. El filtro por día depende de #256 y #209 cubre el contador de avisos sin leer, ya integrado. [Recorrido #208](https://github.com/josejavigb/urbanpulse-/issues/208) · [Filtro por día #256](https://github.com/josejavigb/urbanpulse-/issues/256) · [Contador #209](https://github.com/josejavigb/urbanpulse-/issues/209)
- **Mapas de trabajo.** Base satelital 2D para incidencias. El operador usa su mapa de operación y el técnico el de sus trabajos. Al tocar el mapa de una ficha se abre la misma incidencia como único marcador y se puede volver al detalle. La consulta geográfica y el ámbito autorizado siguen pendientes. Juanjo integra el detalle y Javi la coordinación entre lista y mapa. [#205](https://github.com/josejavigb/urbanpulse-/issues/205) · [#204](https://github.com/josejavigb/urbanpulse-/issues/204) · [Consulta geográfica #180](https://github.com/josejavigb/urbanpulse-/issues/180)
- **Estadísticas y territorio.** Periodos de 1 día, 1 semana, 1 mes, 6 meses, 1 año, 5 años y todo el histórico. El analista compara distritos y explora uno conservando periodo y filtros. Los periodos de cinco años e histórico requieren ampliar el límite del DD-006. El tablero técnico se centra en los trabajos asignados. [Indicadores y periodos #245](https://github.com/josejavigb/urbanpulse-/issues/245) · [Ámbito técnico #192](https://github.com/josejavigb/urbanpulse-/issues/192)
- **Administración, auditoría y observabilidad.** Alta directa de personal por administración. Auditoría de solo lectura para el perfil autorizado. Observabilidad en administración con los indicadores definidos en DD-007, en ambos temas y sin panel de instrucciones de interpretación. [Alta #210](https://github.com/josejavigb/urbanpulse-/issues/210) · [Auditoría #206](https://github.com/josejavigb/urbanpulse-/issues/206) · [Vista de observabilidad #246](https://github.com/josejavigb/urbanpulse-/issues/246)

## Comprobaciones para la integración

1. Registrar «Falta una pieza» en un trabajo en curso. Comprobar que el comentario o la evidencia aparece en la cronología del trabajo y que los cambios de estado siguen siendo los mismos. Después completar la reparación y registrar la resolución. La nota de resolución acompaña una nueva transición a `RESOLVED`.
2. Filtrar la bandeja por prioridad urgente, departamento y fecha. Abrir una incidencia, volver y comprobar que siguen seleccionados los filtros. Probar también un intervalo sin resultados.
3. Dejar caducar la sesión durante una consulta de auditoría y volver a la misma consulta tras el acceso. Abrir el alta de personal con una cuenta auditora y comprobar que el registro permanece disponible y que el servicio deniega el alta.
4. Revisar anchos de 320, 390, 768 y 1366 px, ambos temas y los controles con teclado. Repetir los recorridos con los servicios correspondientes durante la integración.

La demostración simula sesión, identidades, avisos operativos, historial y cambios de estado en memoria. En la aplicación, identidad decide el acceso, búsqueda devuelve los resultados, incidencias gestiona comentarios y adjuntos, y ciclo de vida confirma las transiciones. Los indicadores y las series territoriales o de observabilidad se conectarán con sus respectivos contratos. La aprobación de la maqueta queda registrada en [#201](https://github.com/josejavigb/urbanpulse-/issues/201).
