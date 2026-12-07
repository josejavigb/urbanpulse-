# Verificación de la ficha técnica · 2026-12-03

La integración posterior del 503 del almacén y la actualización de BD con datos anteriores se verificaron con servicios reales el 2026-12-06: [informe, resultados y capturas](verificacion-almacen-real.md). Este documento conserva la comprobación inicial de la ficha.

Refs #231. Implementación de [frontend/015](spec.md) sobre `develop f38c957`, después del merge autorizado de #275. Entrega del editor en el detalle actual; no se cierra la integración desde «Mis trabajos».

## Entorno

- PostgreSQL 16 nuevo y aislado, esquema y usuarios de desarrollo creados por Flyway. Backend Java 17/Spring Boot real, JWT real y directorio temporal de adjuntos.
- Build de producción de Vite servido mediante el preview existente; Chromium instalado en el entorno. Login con el formulario de cada rol. Ninguna ruta `/api` simulada en esta comprobación.
- Categoría, departamento, incidencia, comentario, nota y PNG expresamente sintéticos. Ubicación de Málaga: `36.7213, -4.4214`. Sin escrituras en datos existentes, restauración del dataset del equipo, dependencias nuevas ni mediciones de capacidad.
- Importación municipal y cierre automático desactivados mediante configuración existente. Recursos temporales retirados al finalizar; no cambia la configuración del repositorio.

## Resultados con servicios reales

| Caso | Resultado |
|---|---|
| Presentación | 32 combinaciones: CITIZEN/OPERATOR/TECHNICIAN/ADMIN × 320/390/768/1366 px × claro/oscuro; sin errores JavaScript ni desbordamientos horizontales |
| Técnico propietario | Editor visible con comentario/evidencia y resolución separada; no aparecen los formularios genéricos duplicados |
| Otro técnico | Editor y resolución deshabilitados con explicación; POST directo de resolución devuelve 403 |
| Guardar comentario y PNG | Una escritura de cada tipo, confirmación en UI y estado `IN_PROGRESS`. El archivo descargado con autenticación coincide byte a byte con el original |
| Refrescar | Conserva el borrador sin enviarlo ni sustituirlo por datos de otra consulta |
| Resolver con borrador | Bloquea el envío; conserva el texto hasta el descarte explícito |
| Cancelar resolución | Conserva la nota al volver al editor y reabrir el formulario |
| Confirmar resolución | Propietario resuelve, backend devuelve `RESOLVED`, nota en historial y confirmación conservada; comentario/foto siguen presentes una sola vez |
| Otros roles | Conservan la presentación y los formularios vigentes; no reciben el editor técnico |

La primera pasada detectó un desbordamiento previo de la rejilla del detalle para el ciudadano a 320 px (333 px de contenido). Se reprodujo en navegador y se corrigió únicamente en `incident-detail.css`, con pistas `minmax(0, 1fr)` y ancho mínimo de formulario. La repetición completa de las 32 combinaciones pasó con el bundle reconstruido, sin relajar la aserción de ancho.

Los fallos parciales, respuestas perdidas, cambio de sesión entre POST, validaciones, doble envío, 403/404/500 del detalle y conservación de nota ante errores de resolución se verifican mediante Vitest/Testing Library/MSW en las cuatro clases nuevas. No se inyectaron fallos artificiales en el backend real ni se atribuye atomicidad a comentario/archivo.

Una regresión adicional reproduce un 409 al resolver y el refresco posterior a `RESOLVED` por otra operación: la nota continúa visible, incluso al volver al editor, con nuevos envíos bloqueados y sin confirmación falsa de éxito. Se verificó primero el fallo y después el arreglo con MSW; no se presenta como prueba concurrente contra el backend real.

La revisión del 4 de diciembre añade dos regresiones MSW: resolver → reabrir → reasignar → empezar desde la misma página, y volver directamente a un nuevo `IN_PROGRESS` sin observar los estados intermedios. El `updatedAt` confirmado delimita la vigencia del aviso de éxito; se comprueban la consulta de asignación, el editor habilitado y la conservación del nuevo borrador al refrescar. Estas pruebas amplían la cobertura automatizada, no la matriz real descrita arriba.

La revisión del 5 de diciembre restaura los formularios genéricos para técnicos no asignados según `incidents/008`. Se verifica con MSW que pueden enviar comentario y PNG sin habilitar la intervención o resolución, también que un fallo de asignación no elimina esos formularios y que un detalle 500 impide envíos alternativos. No se afirma una nueva ejecución con servicios reales de esos casos.

## Repetición manual

1. Preparar PostgreSQL 16 vacío y almacenamiento temporal; arrancar con perfil `dev` según [development.md](../../../development.md), usando conexión/puertos aislados.
2. ADMIN crea un departamento/categoría sintéticos; CITIZEN crea una incidencia en las coordenadas indicadas. OPERATOR valida y asigna; TECHNICIAN empieza el trabajo.
3. Entrar como cada rol en el detalle y comprobar los cuatro tamaños y ambos temas. Solo el técnico propietario debe poder usar el editor nuevo. Verificar el 403 de otro técnico al resolver por API.
4. Guardar «Falta una pieza» y un PNG; comprobar listas, descarga autenticada y estado todavía en curso. Escribir otro borrador y refrescar; comprobar que se conserva.
5. Intentar resolver con el borrador, descartarlo expresamente, escribir nota, cancelar y volver a abrir; confirmar la nota conservada. Resolver y comprobar estado/historial y ausencia de duplicados de la visita.
6. Retirar únicamente los recursos temporales usados.

## Capturas

Datos sintéticos y API real; borrador seleccionado antes de guardar:

- [Móvil, 390 px, claro](screenshots/intervention-mobile-light.png)
- [Escritorio, 1366 px, oscuro](screenshots/intervention-desktop-dark.png)

## Límites

- La disponibilidad real de las fuentes municipales y las teselas sigue pendiente por el 403 del proxy del entorno. Se bloquearon las teselas durante la navegación; la ubicación y el estado degradado siguen visibles. No se valida AEMET.
- La ficha respeta los contratos actuales; #192/#204 y #198 siguen bajo sus responsables. No implementa el ámbito técnico futuro, una nueva bandeja ni almacenamiento externo.
- Resultado desconocido de POST: no hay reenvío automático ni promesa de exactamente una escritura ante un reenvío manual. Se conserva el éxito confirmado y se indica comprobar el historial (D-F4, renombrada para no colisionar con la deuda del mapa de #304). El control visual de resolución según asignación resuelve D-F1; el servidor sigue siendo la autoridad.
