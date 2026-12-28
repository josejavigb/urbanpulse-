---
estado: implementada
modulo: frontend
rf: [RF05, RF12, RF13]
autor: Juanjo
fecha: 2026-12-03
---

# 015 · Ficha de intervención técnica

Refs [#231](https://github.com/josejavigb/urbanpulse-/issues/231). Diseño aprobado en [vistas-aprobadas](../../../frontend/segunda-iteracion/vistas-aprobadas/README.md), origen #201/#232. Base inicial: `develop 829582c`; actualizada a `f38c957` tras integrar [#275](https://github.com/josejavigb/urbanpulse-/pull/275) con autorización explícita de Juanjo.

Juanjo aprobó el 2026-12-03 las tres decisiones propuestas al final de esta spec: guardado secuencial con éxito parcial, listas separadas por origen y primera entrega en el detalle actual. El plan se aprobó por separado el mismo día; su paso 0 requiere que #275 llegue primero a `develop`.

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../../lifecycle/023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia el alcance, el criterio 1 y el uso de `/assignments`. La ficha sale si `available-actions` trae `RESOLVE`, sin mirar `technicianId`, y quien no puede aportar no ve los formularios de comentario y archivo. Lo demás de esta spec no cambia.

> **Nota (2026-12-28):** la spec [`lifecycle/027`](../../lifecycle/027-rechazar-devolver-y-cerrar/spec.md) añade "Devolver" a la ficha, con el mismo bloqueo por borrador que resolver.

## Objetivo

Que el técnico que ya inició un trabajo registre una visita mediante comentario, foto/vídeo o ambos, conservando el estado en curso. Registrar la resolución sigue siendo una acción distinta que confirma el backend.

## Alcance

- Incluye: editor visible en el detalle existente `/incidents/:id`, estado del guardado, recuperación de errores y montaje de la resolución existente. Reutiliza datos, ubicación de Málaga, adjuntos, historial y componentes visuales actuales.
- Para TECHNICIAN con incidencia `IN_PROGRESS` y asignación activa aceptada por ese usuario. Si no puede confirmarse la asignación, no habilitar las nuevas acciones; mostrar carga/error/reintento. Los permisos reales siguen en el servidor.
- Sustituir los formularios separados por el editor aprobado solo cuando se confirma la asignación activa propia, conservando las listas de lectura; no duplicar formularios ni botones de resolución. Los demás técnicos conservan comentarios y adjuntos genéricos conforme a `incidents/008`: esta ficha no cambia esos permisos. Una consulta de asignación fallida no demuestra falta de permiso para esas aportaciones; el detalle debe estar validado y el servidor sigue autorizando cada POST. La política futura de `incidents/011` (#192/#293) se integrará cuando esté disponible.
- Fuera: backend, contratos, entidades, nuevas rutas/bandejas, permisos de #192, navegación de Javi, almacenamiento externo de #198, mapa satelital, agrupaciones de reportes y meteorología. No modificar componentes internos de lifecycle, identity o urbancontext.
- La integración desde «Mis trabajos» y la autorización final por ámbito se coordinan con #192/#204; esta entrega no declara esas dependencias implementadas ni cierra por sí sola todo #231.

## Criterios de aceptación

1. Dado un trabajo en curso aceptado por el técnico actual, cuando abre el detalle, entonces aparecen ubicación, estado, editor «Comentario de intervención» y selector de evidencia, sin ocultar el historial existente. La asignación se confirma mediante su consulta pública acotada, después del detalle validado.
2. Dado el editor, cuando guarda solo texto, solo archivo o ambos, entonces exige al menos uno, valida texto de hasta 2000 caracteres y archivo no vacío JPEG/PNG/MP4 de hasta 20 MB, y evita envíos simultáneos. No publica una transición de estado por guardar la visita.
3. Dadas peticiones confirmadas, cuando termina el guardado, entonces muestra qué se guardó, actualiza sus listas y conserva `IN_PROGRESS`; solo limpia los campos cuya operación se confirmó. Comentarios, adjuntos y cambios de estado conservan su origen real, sin inventar una entidad de intervención ni vínculo entre comentario/foto.
4. Dado texto y archivo, cuando el comentario se confirma pero la foto falla, entonces muestra éxito parcial, conserva el archivo y su error y no vuelve a enviar el comentario confirmado al reintentar el archivo. Si falla el comentario, conserva ambos y no inicia la subida. Es una secuencia de cliente aprobada, no una transacción del backend.
5. Dada una respuesta perdida o error de transporte en un POST, cuando no puede confirmarse su resultado, entonces no reenvía automáticamente y avisa de comprobar el historial antes de repetir. No promete idempotencia ni exactamente una escritura ante resultado ambiguo; no se añade una clave/API nueva.
6. Dado un borrador o archivo pendiente, cuando pulsa «Registrar resolución», entonces puede volver al editor conservando la información y no se envía la resolución hasta guardar o descartar expresamente el borrador. Cancelar el formulario de resolución conserva su nota dentro de la misma ficha; cambiar de incidencia/usuario no arrastra borradores ajenos.
7. Dado el técnico que inició el trabajo y una nota válida, cuando confirma la resolución mediante el componente/cliente público existente de P3, entonces solo presenta `RESOLVED` tras el éxito del servicio y refresca el detalle/historial. Ante 403/409/422 no inventa éxito ni pierde la nota. Otro técnico no obtiene autorización por manipular el cliente.
8. Dado un refresco, cambio de sesión o detalle denegado/no encontrado, cuando quedan respuestas anteriores, entonces se cancelan/descartan y no habilitan un editor con asignación antigua. Un error temporal conserva el borrador de esa incidencia y deshabilita el envío hasta volver a validar el acceso.
9. Dada la ficha a 320/390/768/1366 px, cuando se usa en claro/oscuro y con teclado, entonces sigue los tokens/componentes comunes, tiene etiquetas y estados accesibles, no depende solo del color ni desborda con texto largo. Se conserva la experiencia vigente de los otros roles.

## Contrato (ADR-0008)

Solo rutas existentes, cliente común y tipos generados desde OpenAPI. El navegador no calcula permisos de servidor ni cambia las convenciones del contrato.

| Método | Ruta | Uso | Respuesta / errores relevantes |
|---|---|---|---|
| GET | `/api/v1/incidents/{id}` | Validar detalle antes de consultar/editar | `IncidentResponse`; 401/403/404 |
| GET | `/api/v1/incidents/{id}/assignments?pageSize=1` | Leer última asignación; comprobar `endedAt` y `technicianId` | `CursorPageAssignmentResponse`; 401/403/404/422 |
| POST | `/api/v1/incidents/{id}/comments` | `{body}`; sin petición si solo hay archivo | 201 `CommentResponse`; 401/403/404/409/422 |
| POST | `/api/v1/incidents/{id}/attachments` | Multipart `file`; sin petición si solo hay texto | 201 `AttachmentResponse`; 401/403/404/409/413/415/422/503 |
| POST | `/api/v1/incidents/{id}:resolve` | `{reason}` por el cliente de lifecycle ya existente | `IncidentResponse`; 401/403/404/409/422 |

Las consultas de comentarios, adjuntos y estados conservan sus cursores y controles existentes, sin descargar todo el historial ni reconstruir un orden global ficticio. Errores por `ProblemDetail.code`, nunca por texto del servidor; sesión caducada por el flujo común. No se modifica ni regenera el snapshot backend por esta spec.

**Integración de #291 (2026-12-06):** `incidents/013` ya garantiza que un 503 `ATTACHMENT_STORAGE_UNAVAILABLE` del POST de adjuntos no crea metadatos ni altera la incidencia. Se muestra el error específico y se conserva la evidencia para reintento manual sin repetir el comentario confirmado; este rechazo conocido no se presenta como respuesta perdida. Solo se reconoce la combinación de operación, estado y código de ese contrato. Transporte, otros 5xx o ese código recibido en comentarios siguen siendo resultados sin confirmar: no se deduce éxito y no se reenvían automáticamente. La deuda D-F4 permanece abierta para esos resultados ambiguos.

## Eventos (ADR-0004)

Sin eventos nuevos ni listeners desde frontend. Los servicios existentes gestionan sus eventos/auditoría; el detalle se refresca tras confirmación. Guardar visita no crea un cambio de estado.

## Datos (ADR-0005)

Sin esquema ni migraciones. Borrador, archivo y operaciones confirmadas se conservan en estado local de esa ficha/sesión; no se añaden tokens, fotos ni textos a almacenamiento persistente del navegador.

## Impacto en otros módulos

Solo archivos del detalle y sus tests. Reutilizar `detailApi`, adjuntos/descarga autenticada, errores y formularios/cliente públicos de P3, sin editarlos internamente. José revisa el montaje y la transición; Fernando revisa el consumo de comentarios/adjuntos y su compatibilidad con #198/#192. No se implementan esas issues desde frontend.

## Supuestos

- [CONFIRMADO] La maqueta de #231 mantiene visitas y resolución separadas; no exige una nueva entidad del backend.
- [CONFIRMADO] `AssignmentResponse` expone `technicianId`/`endedAt`. El backend actual guarda al técnico que empieza y exige ese mismo usuario al resolver. Verificado el 2026-12-03 con servicios reales: otro técnico recibe 403; propietario resuelve mediante el panel existente.
- [CONFIRMADO] Comentario y foto tienen POST independientes, no una transacción conjunta. Guardarlos conserva `IN_PROGRESS`; verificado con PostgreSQL/API reales al comprobar #275.
- [CONFIRMADO] #192 y #198 no están integradas; esta spec no sustituye sus contratos ni sus permisos futuros. El trabajo no parte de una rama ajena ni modifica esos módulos.
- [CONFIRMADO] Juanjo aprueba comentario primero, archivo después, con éxito parcial explícito y sin reenviar operaciones confirmadas; no se exige atomicidad del backend.
- [CONFIRMADO] Juanjo aprueba mantener listas por origen y entregar primero el editor en el detalle actual, sin cerrar la integración con «Mis trabajos» ni declarar finalizada #231.

## Preguntas abiertas

### Estado de integración actual

#346/#192 y #198/#309 están integradas. Las referencias anteriores a permisos
futuros describen la entrega inicial; la política vigente es incidents/011.
La ficha no amplía permisos por rol ni los deduce de la UI: el servidor decide
en cada petición. #362 aporta los tres casos HTTP con JWT reutilizados y datos
reales de asignación/equipo, más la evidencia de retirada de acciones al refrescar
con 403/404 en los tests de componentes existentes. El recorrido de bandeja,
móvil/escritorio y ambos temas consta en #231. No quedan cambios funcionales
propios de esta ficha; su cobertura permanente queda pendiente de integrar #362.

No quedan preguntas abiertas sobre esta ficha. #275/#291/#309/#346 y el recorrido de bandeja ya están integrados o acreditados; no son bloqueos pendientes. Se conservan el [plan](plan.md), la [verificación inicial](verificacion-real.md), la [prueba real del almacén](verificacion-almacen-real.md) y la [verificación de permisos](verificacion-permisos-reales.md), distinguiendo sus fechas y tipos de prueba. El cierre de #205/#231 queda vinculado a la revisión e integración de #362, sin ampliar tareas de Javier ni modificar módulos ajenos.
