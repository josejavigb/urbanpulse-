# Plan · 030 · Uniones y separaciones en la auditoría

Spec: [spec.md](spec.md)

Dos PR, en el orden del despliegue. La primera se puede integrar sola: el servicio sigue aceptando los eventos de hoy.

| PR | Qué lleva | Pasos |
|---|---|---|
| 1. Servicio | Columna, historia y periodos | 1 a 4 |
| 2. Aplicación y web | Publicar el dato, `audit_logs`, pantallas y comparación | 5 a 9 |

Los tests del servicio se lanzan desde `services/audit`, y los de la aplicación, desde la raíz.

## PR 1 · Servicio

### 1. Guardar el dato

- **Ficheros:** `V<fecha>__audit_related_incident.sql` y `AuditEventEnvelope`.
- **Migración:**

  ```sql
  alter table audit_events
      add column related_incident_uuid uuid
          generated always as (cast(payload ->> 'relatedIncidentUuid' as uuid)) stored;

  create index ix_audit_events_related_incident
      on audit_events (related_incident_uuid, occurred_at, event_id)
      where related_incident_uuid is not null;

  alter table incident_state_periods
      add column ended_by_merge boolean not null default false;
  ```

- **Validación en el sobre:** el UUID se comprueba con una expresión regular completa. `UUID.fromString` acepta `1-1-1-1-1` y PostgreSQL no: sin esto sería un 500, y la aplicación lo reintentaría sin parar.
- `AuditEventRepository` no cambia: la columna se calcula sola.
- **Test:** `AuditEventIngestionIntegrationTest` (con el dato, sin él y con el formato anterior) y `AuditEventControllerWebTest` (422 con `1-1-1-1-1`, un número y un texto). En `AuditSchemaIntegrationTest`, migrar hasta la versión anterior, insertar un evento con el dato en `payload`, terminar de migrar y comprobar la columna. Criterios 4, 5 y 6.
- **Verificar:** `./mvnw -q -Dtest='AuditEventIngestionIntegrationTest,AuditEventControllerWebTest,AuditSchemaIntegrationTest' test`
- [x] Hecho

### 2. Buscar la historia por los dos UUID

- **Ficheros:** `AuditEventQueryRepository`, `AuditEventResponse` y `docs/openapi.json` del servicio.
- **Condición:** `(e.incident_uuid = :incidentUuid or e.related_incident_uuid = :incidentUuid)`. Los paréntesis son necesarios: las demás condiciones se unen con `and`.
- **Test:** `AuditEventQueryIntegrationTest` (por cada UUID, una sola vez, con `type` y fechas, y con `pageSize=1`) y `AuditEventQueryWebTest` (respuesta entera). Criterios 2, 7 y 8.
- **Verificar:** `./mvnw -q -Dtest='AuditEventQuery*Test' test`. Para regenerar el contrato, `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.
- [x] Hecho

### 3. Calcular los periodos

- **Ficheros:** `AuditSummaryRepository`, `AuditSummaries` y `AuditStatsRepository`.
- **De dónde salen los cambios:** a los de hoy se suman dos, sobre la otra incidencia. El mismo SQL sirve para una incidencia y para reconstruir.

  ```sql
  with changes as (
      select event_id, incident_uuid, occurred_at, from_status,
             coalesce(to_status, 'REPORTED') as status, false as merged
      from audit_events
      where <cambia el estado> and <incident_uuid = :incidentUuid, o true>
      union all
      -- La separación abre REPORTED en la nueva; la unión cierra el periodo de la absorbida
      select event_id, related_incident_uuid, occurred_at, null,
             case when type = 'INCIDENT_SPLIT' then 'REPORTED' end, type = 'INCIDENT_MERGED'
      from audit_events
      where type in ('INCIDENT_MERGED', 'INCIDENT_SPLIT')
        and related_incident_uuid is not null
        and <related_incident_uuid = :incidentUuid, o true>
  )
  ```

  Un periodo se guarda si `next_from = status`, como hoy, o si lo siguiente es una unión. En ese caso, `ended_by_merge` es verdadero.
- **Qué incidencia se recalcula:** `findIncidentWithStatusChange` devuelve la otra si es una unión o una separación con el dato. Sigue siendo una sola, con un solo bloqueo.
- **`state-durations`:** se añade `and not ended_by_merge`.
- **Test:**
  - `IncidentStatePeriodsIntegrationTest`: el ejemplo de la spec en todos los órdenes, repetido y con dos eventos a la vez. Además, la que sigue y la de origen no cambian. Criterios 4, 11, 13, 14 y 16.
  - `AuditStatsIntegrationTest`: mediana, p90 y número con y sin la unión, y las dos acciones en `activity` y `staff-activity`. Criterios 11, 12 y 15.
  - `RebuildSummariesIntegrationTest`: una unión y una separación entre los eventos mezclados. Criterio 17.
- **Verificar:** `./mvnw -q -Dtest='IncidentStatePeriodsIntegrationTest,AuditStatsIntegrationTest,RebuildSummariesIntegrationTest' test`
- [ ] Hecho

### 4. Medir y documentar

- **Medir:** con el volumen de la spec 024, `EXPLAIN ANALYZE` de la historia con y sin el índice nuevo, guardar un evento, `state-durations` y la reconstrucción, antes y después. Resultado en `medicion.md`. Si el índice no aporta, se quita.
- **Ficheros:** `medicion.md`, README del servicio (formato, búsqueda y orden de despliegue), notas con fecha en DD-003 (7.2 y 7.3), DD-004 y spec 024, y la entrada en `changelog.d/`.
- **Verificar:** la suite del servicio, en el CI.
- [ ] Hecho

## PR 2 · Aplicación y web

### 5. El campo en `AuditableAction` y en el sobre

- **Ficheros:** `AuditableAction` (campo al final y `withRelatedIncident`), `AuditEnvelopeFactory` y `envelopes-from-application.json`.
- `withIncident` y `withStatusChange` tienen que conservar el campo nuevo.
- **Test:** `AuditableActionTest` (copias en cualquier orden) y `AuditEnvelopeFactoryTest`. El fichero de ejemplos gana una unión; lo comprueban los tests de los dos proyectos. Criterio 2.
- **Verificar:** `./mvnw -q -Dtest='AuditableActionTest,AuditEnvelopeFactoryTest' test` y, en el servicio, `./mvnw -q -Dtest=AuditEventIngestionIntegrationTest test`
- [ ] Hecho

### 6. `audit_logs` y su respuesta

- **Ficheros:** `V<fecha>__identity_add_related_incident_to_audit_logs.sql`, `AuditLog`, `AuditLogRepository`, `AuditLogEntryResponse` y `docs/api/openapi.json`.
- **Test:** `AuditLogListenerIntegrationTest`, el test web de `/audit-logs` y `AuditableActionLegacyEventIntegrationTest`, con una unión en el formato anterior. Criterios 2 y 3.
- **Verificar:** `./mvnw -q -Dtest='AuditLog*Test,AuditableActionLegacyEventIntegrationTest' test`. Para regenerar el contrato, `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.
- [ ] Hecho

### 7. Publicar el dato al unir y al separar

- **Ficheros:** `IncidentService`, solo las dos publicaciones: detalle nulo y `.withRelatedIncident(...)`.
- **Test:** `IncidentMergeIntegrationTest` e `IncidentSplitIntegrationTest`, que hoy comprueban el texto y pasan a comprobar el campo. En `DuplicateMergeIntegrationTest`, unir con `:merge` deja el dato en `audit_logs`. Criterio 1.
- **Verificar:** `./mvnw -q -Dtest='IncidentMergeIntegrationTest,IncidentSplitIntegrationTest,DuplicateMergeIntegrationTest' test`
- [ ] Hecho

### 8. Las dos pantallas

- **Ficheros:** `AuditEventItem.tsx`, `AuditHistory.tsx` y `AuditLogPage.tsx`, con sus tests.
- `AuditEventItem` recibe el UUID que se mira, en lugar de `inHistory`. Se compara sin distinguir mayúsculas, porque se puede pegar en el filtro.
- El enlace se llama "Ver la otra incidencia" y usa `historyPath`.
- **Test:** `AuditHistory.test.tsx` (las cuatro frases y el enlace) y `AuditLogPage.test.tsx` (con el dato y con una entrada anterior). Criterios 9 y 10.
- **Verificar:** `cd frontend && npm test -- AuditHistory AuditLogPage`, `npm run lint` y `npm run build`
- [ ] Hecho

### 9. Comparación y documentos

- **Ficheros:** `scripts/audit-compare/lib/queries.mjs` y `diff.mjs`, con sus tests; `AGENTS.md` y la skill `backend-module` (`withRelatedIncident`); notas con fecha en `incidents/018` y `shared/005`; `changelog.d/`.
- **Verificar:** `node --test 'scripts/audit-compare/**/*.test.mjs'`. Criterio 18.
- [ ] Hecho

## Prueba de punta a punta

Con `docker compose --profile app up -d --build` y los usuarios del perfil `dev`:

1. Dos ciudadanos dan de alta la misma avería, en el mismo punto y con la misma categoría.
2. El operador valida la segunda y une las dos desde el candidato, con `POST /api/v1/search/duplicates/{candidateId}:merge`.
3. El operador separa un reporte con `POST /api/v1/incidents/{id}:split` y valida la incidencia nueva.
4. El auditor abre en `/audit-panel` la historia de cada uno de los tres UUID y ve lo que dice el ejemplo de la spec.
5. Se guardan los periodos, se reconstruyen las tablas resumen y quedan iguales.
6. `audit-compare` termina con 0.

## Verificación final

- [ ] La suite de los dos proyectos y la web, en verde en el CI
- [ ] Cada criterio de aceptación tiene su test:
  - 1 → paso 7
  - 2 → pasos 2, 5 y 6
  - 3 → paso 6
  - 4 → pasos 1 y 3
  - 5 y 6 → paso 1
  - 7 y 8 → paso 2
  - 9 y 10 → paso 8
  - 11 a 17 → paso 3
  - 18 → paso 9
- [ ] Los dos `openapi.json` regenerados
- [ ] `workspace.dsl` y los ADR no cambian: la estructura es la misma

## ¿Qué haría fallar esto?

| Riesgo | Cómo se detecta |
|---|---|
| El `or` deja escapar los demás filtros | Test del paso 2 con `type` y fechas |
| Un UUID incompleto pasa la validación y la base lo rechaza | Test del paso 1 con `1-1-1-1-1` |
| La unión llega antes que la validación de la absorbida | Test del paso 3 con todos los órdenes |
| Una copia de `AuditableAction` pierde el campo | Test del paso 5 |
| La búsqueda por dos columnas recorre toda la tabla | `EXPLAIN ANALYZE` del paso 4 |

## Riesgos y notas

- **Migración del servicio:** reescribe `audit_events` y la bloquea mientras dura. Los eventos que lleguen esperan en la aplicación y se reenvían.
- **Spec 026:** si se integra antes, el paso 5 añade el campo a su `entries.sql`. Si se integra después, lo añade ella.
