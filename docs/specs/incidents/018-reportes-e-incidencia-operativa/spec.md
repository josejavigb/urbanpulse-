---
estado: borrador
modulo: incidents
rf: [RF03, RF05, RF06, RF16]
autor: Fernando Pinilla Molina
fecha: 2026-12-13
---

# 018 · Reportes del ciudadano y una incidencia operativa común

[Issue #197](https://github.com/josejavigb/urbanpulse-/issues/197) · F3 · V1-13 · Decisión en el [ADR-0029](../../../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md), que deriva del [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md).

## Objetivo

Que varios ciudadanos que comunican la misma avería conserven cada uno su reporte privado, mientras el personal tramita una sola incidencia operativa. Un operador une y separa, y nadie pierde su URL, sus fotos ni sus avisos.

## Alcance

- **Incluye (P2):**
  - la tabla `reports` y la migración de los datos actuales;
  - la unión en la fachada (`IncidentService.merge`) y la separación (`POST /incidents/{id}:split`);
  - el acceso del ciudadano por reporte;
  - los eventos y la auditoría de unir y separar;
  - los métodos de fachada que necesitan P3 y P4.
- **Fuera de alcance**, cada parte con su dueño (ver "Impacto"):
  - el endpoint de unir desde el candidato y el trato de los candidatos (P4);
  - los avisos a varios reportantes y confirmar o reabrir (P3);
  - los recuentos del panel (#245);
  - las pantallas de unir y separar (frontend);
  - escribir la dirección normalizada (ADR-0030);
  - las métricas de uniones.
- **No se toca el acceso de `IncidentService` hasta que estén en develop #346 y la PR de `lifecycle` de José.** La implementación empieza después.

## Criterios de aceptación

**Modelo y migración**

1. Dados datos previos con adjuntos y comentarios del reportante y del personal, cuando se aplica la migración, entonces:
   - cada incidencia tiene un reporte con su mismo id, autor, texto, punto, dirección y fecha;
   - lo aportado por el reportante tiene `report_id`, y lo del personal lo tiene nulo;
   - los recuentos no cambian.
2. Dada la migración aplicada, cuando se usan las rutas, cursores y UUID de antes, entonces responden igual: los tests actuales y `OpenApiContractTest` siguen en verde, solo con campos añadidos.
3. Dado un ciudadano, cuando da de alta una incidencia, entonces en la misma transacción se crean la incidencia y su reporte con el mismo id, y `IncidentCreated` y la respuesta 201 no cambian.

**Unir** (`IncidentService.merge`, la llama P4)

4. Dadas A y B, con B en `REPORTED` o `VALIDATED` y A abierta, cuando se une B en A, entonces:
   - B guarda `merged_into_id = A`;
   - el reporte de B y sus aportes pasan a A;
   - se publican una vez `IncidentsMerged` y `INCIDENT_MERGED`;
   - B deja de salir en la bandeja, el mapa y los candidatos (`findOpenWithinDistance`);
   - `idOf(uuid de B)` devuelve A.
5. Dada B ya asignada (desde `ASSIGNED`) o A en un estado final, cuando se intenta unir, entonces se responde 409 `INCIDENT_NOT_MERGEABLE` y no cambia nada.
6. Dada una unión ya hecha, cuando se repite con la misma `Idempotency-Key` y el mismo cuerpo, entonces se devuelve el mismo resultado, sin eventos, avisos ni auditoría nuevos. Con otro cuerpo, 409 `IDEMPOTENCY_KEY_REUSED`.
7. Dadas una unión y una asignación de B al mismo tiempo, cuando se ejecutan, entonces gana una de las dos y nunca queda absorbida una incidencia asignada (bloqueo en orden de id).
8. Dada C, que ya había absorbido a D, cuando C se absorbe en A, entonces D pasa a apuntar a A: nunca hay cadenas.

**Separar** (`POST /incidents/{id}:split`)

9. Dada A con los reportes 101 y 102, cuando el operador separa el 101, entonces:
   - se crea C en `REPORTED`, sin técnico, con UUID nuevo y los datos de referencia del 101;
   - el 101 y sus aportes pasan a C, y A conserva el 102 y su historial;
   - se publican `IncidentReportSplit` e `INCIDENT_SPLIT`.
10. Dado el único reporte de una incidencia, una incidencia en un estado final o un reporte que no es suyo, cuando se intenta separar, entonces 409 `INCIDENT_NOT_SPLITTABLE` o 404 `REPORT_NOT_FOUND`, y no cambia nada. La repetición idempotente se comporta como en el criterio 6.

**Acceso del ciudadano**

11. Dados Ana (reporte 101) y Luis (102) unidos en A, cuando Ana abre `/incidents/101`, entonces ve:
    - el estado y la prioridad de A;
    - su texto, sus fotos y sus comentarios;
    - lo aportado por el personal en A.

    No ve lo de Luis: su foto da 404 `ATTACHMENT_NOT_FOUND`. Igual después de separar.
12. Dado un ciudadano, cuando pide «Mis incidencias», entonces recibe una fila por cada reporte suyo, con el estado de su incidencia vigente. Con la paginación y los filtros actuales (specs 004 y 012).
13. Dado un ciudadano, cuando aporta desde su reporte, entonces el aporte queda con su `report_id`. Para aportar necesita `CITIZEN` (spec 017).
14. Dado el personal (`OPERATOR`, `TECHNICIAN` o `ADMIN`), cuando abre la incidencia operativa, entonces el acceso no cambia (specs 008 y 011) y ve los aportes de todos sus reportes, con `reportCount`.

**Fachada para otros módulos**

15. `reporterIdsOf(incidentId)` devuelve los reportantes distintos de los reportes vigentes de la incidencia, y lanza `IncidentNotFoundException` si no existe.
16. `currentIncidentIdOf(id)` devuelve la incidencia vigente:
    - para un ciudadano, la de su reporte, y 404 si no es suyo;
    - para el personal, el mismo id, y 404 si está absorbida y no se pide la superviviente.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:split` | OPERATOR | `SplitIncidentRequest` + `Idempotency-Key` (obligatoria) | 200 `IncidentSplitResponse` | 400 `MALFORMED_REQUEST` (también sin clave), 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND` / `REPORT_NOT_FOUND`, 409 `INCIDENT_NOT_SPLITTABLE` / `IDEMPOTENCY_KEY_REUSED` / `IDEMPOTENCY_KEY_IN_PROGRESS`, 422 `VALIDATION_ERROR` |
| GET | `/api/v1/incidents/{id}` | todos los de hoy | — | `IncidentResponse`: para el ciudadano, `id` = su reporte, `uuid` y estado de la vigente; para el personal, + `reportCount` | Sin cambios (404 para un reporte ajeno o una absorbida) |
| GET | `/api/v1/incidents?reporter=me` | CITIZEN | Sin cambios | Una fila por reporte propio | Sin cambios |
| POST | `/api/v1/search/duplicates/{candidateId}:merge` | OPERATOR | Lo define P4 en su spec | — | — (propuesto a Javi) |

```java
record SplitIncidentRequest(@NotNull Long reportId, @NotBlank @Size(max = 500) String reason) {}
record IncidentSplitResponse(Long originId, UUID originUuid, Long newIncidentId, UUID newUuid, int originReportCount) {}

// Fachada (paquete raíz)
IncidentMergeResult merge(Long survivorId, Long absorbedId, String reason, UUID idempotencyKey);
record IncidentMergeResult(Long survivorId, UUID survivorUuid, Long absorbedId, UUID absorbedUuid, int reportCount) {}
Set<Long> reporterIdsOf(Long incidentId);
Long currentIncidentIdOf(Long id);
```

`IncidentResponse` y `IncidentSummary` ganan `reportCount` (solo campo añadido).

## Eventos (ADR-0004)

- **Publica**, en la transacción del cambio:
  - `IncidentsMerged(Long survivorId, UUID survivorUuid, Long absorbedId, UUID absorbedUuid, Long actorId, Instant occurredAt)`;
  - `IncidentReportSplit(Long originId, UUID originUuid, Long newIncidentId, UUID newUuid, Long reportId, Long reporterId, Long actorId, Instant occurredAt)`;
  - `AuditableAction` `INCIDENT_MERGED` e `INCIDENT_SPLIT` (tipo `INCIDENT`, recurso = la superviviente o el origen, y en el detalle los ids y UUID, sin el motivo).
- **`IncidentCreated` y `CommentAdded`** no cambian.
- **Entrega:** al menos una vez. Los consumidores deben ser idempotentes.
- **Consume:** nada nuevo.

## Datos (ADR-0005)

Una migración `V<ts>__incidents_create_reports.sql`:

- **`reports`:**
  - `id bigint` PK, sin identidad: es el id de la incidencia con la que nació;
  - `incident_id bigint not null` FK;
  - `reporter_id bigint not null`;
  - `title varchar(200) not null`, `description varchar(5000)`, `category_id bigint`;
  - `latitude`, `longitude double precision not null`;
  - `location_source varchar(255) not null` con check, `accuracy_meters double precision` con check;
  - `normalized_address varchar(255)`, `created_at timestamptz not null`.
- **Índices de `reports`:** `(reporter_id, created_at desc, id desc)` para «Mis incidencias» e `(incident_id)`.
- **`incidents.merged_into_id bigint null`**, con FK a `incidents`. Las consultas de bandeja, mapa y candidatos filtran `merged_into_id is null`.
- **`attachments.report_id` y `comments.report_id`:** `bigint null`, con FK a `reports`.
- **`incident_operations`,** para la idempotencia de unir y separar (ADR-0026):
  - `idempotency_key uuid`, `actor_id`, `operation`, `request_sha256`, `result json` y `created_at`;
  - restricción única `(actor_id, operation, idempotency_key)`.
- **Relleno:**
  - un reporte por incidencia, copiado de la fila;
  - `report_id` en los adjuntos con `uploader_id = reporter_id` y en los comentarios con `author_id = reporter_id`.

## Impacto en otros módulos

- **`lifecycle` (José):**
  - los avisos de cambio de estado van a `reporterIdsOf`, con un aviso por destinatario y evento;
  - `:confirm` y `:reopen` los puede hacer cualquier reportante vinculado, usando `currentIncidentIdOf`;
  - aviso de la separación al reportante separado (DD-004, §7.3);
  - `TechnicianIncidentAccess` y los historiales por incidencia operativa: el historial de la absorbida se queda con su id;
  - el rechazo por duplicado (D-L18) pasa a ser la unión.
- **`search` (Javi):**
  - el endpoint `:merge` sobre el candidato: confirma el candidato y llama a `merge` en una transacción;
  - cerrar como obsoletos los candidatos pendientes con la absorbida y volver a evaluar los afectados por una separación;
  - la exclusión del mapa de los duplicados confirmados deja de hacer falta;
  - `reportCount` en la bandeja y el mapa;
  - el panel (#245, `incident_facts`) cuenta reportes e incidencias con los eventos nuevos, según el ejemplo del DD-004, §7.3.
- **`urbancontext` (Juanjo):**
  - el contexto sigue por incidencia operativa;
  - la dirección normalizada es del reporte y la escribe el ADR-0030 por id de reporte (`urbancontext/011`, Q-3).
- **`identity` (Nacho):** acciones de auditoría nuevas, sin cambios en su código.
- **frontend (P2 y P4):** pantallas de unir y separar en una spec propia. «Mis incidencias» y el detalle no cambian de contrato.

## Supuestos

- `[CONFIRMADO]` Alternativa A con D, validada por el profesor el 2026-12-01 (DD-004, §12, #190).
- `[CONFIRMADO]` La separación crea una incidencia en `REPORTED`, sin técnico, y cualquier reportante vinculado puede confirmar o reabrir (José, PR #212).
- `[CONFIRMADO]` Los candidatos confirmados existentes no se unen solos (DD-004, §9).
- `[INFERIDO]` Unir desde `search` en una transacción no crea ninguna dependencia nueva (ADR-0003).
- `[PENDIENTE]` Lo que plantean las preguntas abiertas.

## Preguntas abiertas

1. **Aportes del personal y de otros reportes** (DD-004, Q-2). Propuesta:
   - el ciudadano ve lo que aporta el personal en su incidencia operativa;
   - no ve lo de otro reporte, ni siquiera los comentarios.

   ¿Vale, o el personal tiene que poder marcar notas como internas?
2. **Dos entregas.** Propuesta:
   - PR 1: modelo y migración, sin cambio visible (criterios 1 a 3 y 12);
   - PR 2: unir, separar y el acceso por reporte (criterios 4 a 11 y 13 a 16).

   ¿Una spec con dos planes, o dos specs?
3. **Absorbida.** Propuesta: `merged_into_id` sin estado nuevo, para no tocar la máquina de estados de P3. ¿O un estado `MERGED`?
4. **Significado del id en `/incidents/{id}`.** El id es el reporte para el ciudadano y la incidencia para el personal, como dice el DD-004, con `currentIncidentIdOf` para P3. ¿Lo acepta José para `:confirm` y `:reopen`?
5. **Quién elige la superviviente.** Propuesta: la elige el operador entre las dos del candidato (cuerpo `survivorIncidentId` en el endpoint de P4), con las reglas del criterio 5. ¿O siempre la más antigua?
6. **Endpoint de unir.** Propuesta: en `search` (`/search/duplicates/{id}:merge`) y no `/operational-incidents/{id}:merge` como en el DD-004, porque así no hay dependencia de `incidents` hacia `search`. ¿Lo acepta Javi?
7. **Dirección normalizada.** Propuesta: es del reporte, y la incidencia muestra la del reporte de referencia. ¿Lo aceptan Juanjo y el ADR-0030?
