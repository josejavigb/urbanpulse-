---
estado: implementada
modulo: incidents
rf: [RF03, RF13, RF18]
autor: Fernando Pinilla Molina
fecha: 2026-12-08
---

# 017 · Alta de incidencias auditada, medida y solo para ciudadanos

[Issue #321](https://github.com/josejavigb/urbanpulse-/issues/321) · [Issue #322](https://github.com/josejavigb/urbanpulse-/issues/322) · [Issue #310](https://github.com/josejavigb/urbanpulse-/issues/310) · D-I6 ([PR #320](https://github.com/josejavigb/urbanpulse-/pull/320)). Una PR y un plan.

## Objetivo

Registrar cada alta confirmada en auditoría, entregar su categoría a los consumidores de `IncidentCreated` y medir el ritmo de creación. Hacer cumplir el rol ciudadano del alta, definido en [incidents/003](../003-registrar-incidencia/spec.md), y corregir el permiso de contribución que hoy se concede por coincidencia con el autor.

## Alcance

- **Auditoría (#321).** `IncidentService.create` publica `shared.AuditableAction` en la transacción que guarda la incidencia. Usa `INCIDENT_CREATED`, recurso `INCIDENT`, actor ciudadano, ID numérico y `createdAt`. El detalle contiene únicamente `locationSource` y `categoryId` o la indicación «sin categoría». El registro del frontend muestra «Incidencia creada».
- **Evento (#322).** `IncidentCreated` incorpora `Long categoryId` al final, tomado de la incidencia guardada. Las publicaciones antiguas sin ese campo siguen siendo procesables.
- **Métrica (#310).** `incidents.creation` se incrementa tras confirmar el alta. Usa únicamente `location_source` con `GPS`, `MAP` y `MANUAL`. `monolith.json` muestra el ritmo de altas por minuto.
- **Permisos (D-I6).** Solo `CITIZEN` puede crear. En una contribución, ser autor solo concede permiso al ciudadano. El operador y el técnico conservan los permisos actuales de [incidents/008](../008-acceso-personal/spec.md). Se alinea el frontend con la API.

Quedan para sus propias entregas el UUID en auditoría (#287), el ámbito del personal (#192), el rol auditor (#320), el panel operativo (#245), la incidencia normalizada (#197), las alertas y el fallo de Leaflet (#325).

## Criterios de aceptación

1. Un alta ciudadana válida responde 201 con `Location` y conserva los datos y la validación actuales. Después del commit, el listener de auditoría registra una entrada `INCIDENT_CREATED` con actor, recurso, ID y fecha de la incidencia. La consulta de auditoría del administrador devuelve esa entrada cuando la proyección la ha guardado. Reentregar el mismo `AuditableAction` conserva una sola fila. El detalle contiene solo origen y referencia numérica de categoría o «sin categoría». La tabla de auditoría muestra «Incidencia creada».
2. Si el alta se deshace después de guardar y antes del commit, no quedan incidencia, publicaciones duraderas del alta ni filas de auditoría y no se incrementa el contador. La prueba fuerza un rollback real y comprueba el estado después de que termine la transacción. Las llamadas al publicador dentro de esa transacción pueden haberse ejecutado antes del rollback.
3. Un alta con categoría activa emite `IncidentCreated.categoryId` con el ID persistido. Un alta sin categoría lo emite nulo. Una categoría inválida conserva el error actual y no genera efectos de alta.
4. Una publicación histórica sin `categoryId` se lee con ese campo nulo y la reentrega termina correctamente para los consumidores actuales. Mantener la regresión previa de publicaciones sin `incidentUuid` y probar la ausencia de `categoryId` sin borrar necesariamente el UUID existente.
5. Cada alta confirmada sube exactamente una unidad en la serie del origen correspondiente. La reentrega de publicaciones no la incrementa y una creación rechazada o revertida tampoco. Probar deltas de contadores dentro de un registro compartido y confirmar su exposición como `incidents_creation_total` en `/actuator/prometheus` del puerto de gestión.
6. El panel «Incidencias creadas por minuto» agrega el ritmo del contador. La conversión a minuto multiplica por 60 la tasa por segundo que devuelve `rate`. La consulta conserva la ausencia de muestras y el job `observability` pasa.
7. Una solicitud de alta válida sin sesión recibe 401. Una solicitud válida con `OPERATOR`, `TECHNICIAN`, `ADMIN` o `AUDITOR` recibe 403 `FORBIDDEN`, sin guardar, publicar ni contar un alta. El control de rol se aplica antes de las comprobaciones de dominio y de la escritura.
8. En un comentario o una subida, el ciudadano solo puede aportar en su incidencia, con 404 de privacidad para una ajena. Operador y técnico conservan la contribución efectiva, incluida la subida con clave. Un usuario con rol de solo lectura y autor de una incidencia histórica recibe 403 al aportar. Un administrador que intenta aportar a una incidencia existente sigue recibiendo 403. Se conservan las restricciones de los estados finales.
9. El autor de una operación de subida puede consultar su estado por clave, sea ciudadano, operador o técnico. Una clave ajena o inexistente devuelve el mismo 404 `ATTACHMENT_UPLOAD_NOT_FOUND`. La consulta sigue siendo de lectura y se conservan los resultados y la idempotencia de [incidents/016](../016-subida-fiable-de-adjuntos/spec.md).
10. En el frontend, el ciudadano conserva «Nueva» y puede abrir `/incidents/new`. El personal queda sin ese acceso en la cabecera y una entrada directa aplica el comportamiento de denegación vigente. En el detalle, los formularios respetan la regla de contribución y conservan la ficha de intervención del técnico. Probar la navegación y la incidencia histórica de un autor de solo lectura.
11. `ModularityTests`, `OpenApiContractTest`, suite de backend y lint, build y tests del frontend en verde. Cualquier ajuste de pruebas existentes refleja un cambio explícito del contrato o corrige el rol de quien prepara los datos. Mantener las comprobaciones de privacidad, auditoría y reintento.

## Contrato HTTP (ADR-0008)

| Operación | Resultado esperado |
|---|---|
| `POST /api/v1/incidents` | `CITIZEN` autenticado. Alta válida 201 y `Location`. Rol ajeno 403 y sin sesión 401, para peticiones válidas. Documentar el 403 en OpenAPI. |
| `POST /api/v1/incidents/{id}/comments` y `POST /api/v1/incidents/{id}/attachments` | Ciudadano autor, operador o técnico según permisos vigentes. El autor histórico de solo lectura recibe 403. Conserva el 404 del ciudadano sobre incidencias ajenas. Para adjuntos, aplica tanto al camino con clave como al camino anterior. |
| `GET /api/v1/incidents/{id}/attachment-uploads/{idempotencyKey}` | Sesión del autor de la operación. Conserva el contrato de consulta por propietario de incidents/016. |
| `GET /api/v1/audit-logs` | Mismo recurso y permisos vigentes. Devuelve también el alta después del procesamiento del listener. |

Actualizar `docs/api/openapi.json` cuando cambie el contrato documentado. Sin rutas ni campos de respuesta nuevos.

## Eventos (ADR-0004)

- `IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt, UUID incidentUuid, Long categoryId)`. Nulo para altas sin categoría y publicaciones antiguas sin campo. Reutiliza el registro de publicaciones y el patrón de reentrega de incidents/015.
- `shared.AuditableAction` se publica desde el módulo dueño. El listener de identity guarda la entrada de forma asíncrona después del commit y deduplica por `eventId`. La respuesta 201 confirma la incidencia, mientras la fila del registro depende de ese procesamiento.
- El contador se incrementa al confirmar la transacción, por ejemplo con `TransactionSynchronization.afterCommit` en un componente interno de incidents. Evitar el registro de publicaciones para el contador. Su valor es de proceso y Prometheus lo recoge por scrape. Está sujeto al reinicio del proceso y a la ventana de muestreo.

## Datos (ADR-0005)

Sin migraciones. Se mantienen los identificadores, las incidencias históricas, las reservas y los esquemas actuales. El detalle de auditoría permanece acotado y excluye título, descripción, coordenadas y correo.

## Impacto en otros bloques

| Bloque | Impacto que debe declarar el plan |
|---|---|
| P1 · Identity y observabilidad | Etiqueta de auditoría, conciliación de D-I6 con #320, más panel en `observability/grafana/dashboards/monolith.json`. #316 toca ese mismo dashboard. #324 tramita estados de ADR, incluido el 0027. |
| P3 · Lifecycle | Se conserva su contrato de lectura de incidencias y el permiso vigente del técnico. #317 y #327 pertenecen al trabajo de #192. |
| P4 · Search | Revisar constructores y consumidores actuales de `IncidentCreated`. La spec `search/012` ya está fusionada por #319 y la proyección de indicadores queda en #245. |
| P5 · UrbanContext y detalle | Revisar constructores del evento y su prueba de reentrega. Alinear los formularios del detalle con el permiso de contribución. |
| Frontend compartido | Actualizar la entrada directa y «Nueva» en `access.ts` y `TopNav.tsx`, además de los tests y la tabla de rutas afectada. Conservar los cambios de mapa ya integrados por #304 y revisar el solapamiento con #320. |

## Base verificada

La implementación parte de `origin/develop` en `28e9e45`, que integra #320 con el rol `AUDITOR` y D-I6. Esta revisión incorpora también #313, #319, #304, #324 y #316. Se conserva el contrato de consulta de subidas de #313 y el panel de cambios de estado de #316.

## Decisiones

1. Fernando confirmó el alta directa del ciudadano. La delegación telefónica queda fuera del alcance y requiere definir el actor y el reportante por separado.
2. Fernando pidió esperar a que #320 se fusionara. Los permisos se verifican con el rol `AUDITOR` integrado en `develop`.
3. El contador usa `incidents.creation` y se exporta como `incidents_creation_total`. El cliente de Prometheus reserva el sufijo `.created` y lo elimina al exportar. [Guía de migración de Micrometer](https://github.com/micrometer-metrics/micrometer/wiki/1.13-Migration-Guide#invalid-meter-suffixes).
