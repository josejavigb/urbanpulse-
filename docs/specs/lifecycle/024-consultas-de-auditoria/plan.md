# Plan · 024 · Consultas de auditoría

Spec: [spec.md](spec.md) · Issue: [#244](https://github.com/josejavigb/urbanpulse-/issues/244)

## Contexto

El servicio de auditoría ya guarda cada acción. Este plan le añade las tablas resumen, las rutas de lectura y sus métricas. Todo el código va en `services/audit/`.

**Cómo funciona:**

1. Llega un evento. Si es nuevo, en la misma transacción se suma en los contadores y se rehacen los periodos de su incidencia.
2. Un auditor pide un indicador. El servicio comprueba su token y lee las tablas resumen.
3. Si las tablas se vacían o están mal, un proceso aparte las rehace desde el registro.

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| Un interceptor de Spring MVC sobre `/api/**` comprueba el token | Usa la misma ruta que resuelve Spring, así que no se salta escribiéndola de otra forma, y una ruta nueva nace protegida |
| Se copia de la aplicación la lectura de la clave y del token, con `jjwt` 0.12.6 | Es lo que fijan los ADR-0022 y ADR-0024. No es una tecnología nueva en el proyecto |
| La incidencia se bloquea con `pg_advisory_xact_lock`, después de guardar el evento y antes de leer | No hay una fila de incidencia que bloquear. Quien espera ve después el evento del otro |
| La reconstrucción bloquea `audit_events` en modo `SHARE ROW EXCLUSIVE` | Los eventos nuevos y otra reconstrucción esperan, y las lecturas no. Quien recibe eventos no necesita código para ello |
| Las tablas resumen se vacían con `DELETE`, no con `TRUNCATE` | `TRUNCATE` bloquearía las consultas |
| El SQL de `AuditEventIngestion` pasa a un repositorio | El SQL queda solo en los repositorios. La clase sigue guardando el evento, y no cambia lo que hace |

**El cálculo de los periodos** es una sola consulta, para una incidencia o para todas:

```sql
select event_id, incident_uuid, status, occurred_at as entered_at, next_at as left_at
from (select event_id, incident_uuid, occurred_at,
             coalesce(to_status, 'REPORTED') as status,
             lead(occurred_at) over w as next_at,
             lead(from_status) over w as next_from
      from audit_events
      where incident_uuid is not null
        and (type = 'INCIDENT_CREATED' or from_status <> to_status)
      window w as (partition by incident_uuid order by occurred_at, event_id)) changes
where next_from = status
```

La última línea descarta los periodos sin terminar y los que tienen un hueco.

## Pasos

Van en dos PR, las dos con `Refs #244`. La issue se cierra con la prueba del servicio caído ([#382](https://github.com/josejavigb/urbanpulse-/issues/382)).

| PR | Pasos | Qué deja |
|---|---|---|
| Primera | 1 a 4 | Las tablas resumen, al día y reconstruibles |
| Segunda | 5 a 11 | Las consultas y las métricas |

```mermaid
flowchart LR
    A("Fase 1<br/><b>Resumir</b><br/>pasos 1 a 4") --> B("Fase 2<br/><b>Consultar</b><br/>pasos 5 a 8") --> C("Fase 3<br/><b>Operar</b><br/>pasos 9 a 11")
```

Los comandos se lanzan desde `services/audit/`. Cada paso deja el proyecto en verde.

### Fase 1 · Resumir

#### 1. Llevar el SQL del evento a su repositorio

Solo se mueve código: los tests que ya hay demuestran que nada cambia.

- Ficheros: `AuditEventRepository` (nuevo) y `AuditEventIngestion`.
- Test que lo demuestra: `AuditEventIngestionIntegrationTest`, sin tocarlo.
- Verificar: `./mvnw -q -Dtest=AuditEventIngestionIntegrationTest test`
- [ ] Hecho

#### 2. Contadores por día

- Ficheros:
  - la migración `V<fecha>__audit_summaries.sql`, con las tres tablas;
  - `summary/AuditSummaries`, que decide qué se actualiza, y `summary/AuditSummaryRepository`, con el SQL;
  - `AuditEventIngestion`, que la llama solo si el evento es nuevo.
- Test que lo demuestra: `AuditSummariesIntegrationTest`:
  - un repetido no suma, y `staff_activity_by_day` tiene una fila por día y persona; ciudadanos, sistema y `UNKNOWN` no cuentan como personal;
  - las 00:30 en verano y en invierno, y los dos cambios de hora;
  - si falla el resumen, no se guarda el evento.
- Verificar: `./mvnw -q -Dtest=AuditSummariesIntegrationTest,AuditEventIngestionIntegrationTest test`
- [ ] Hecho

#### 3. Periodos en cada estado

- Ficheros:
  - `summary/AuditSummaries` y `summary/AuditSummaryRepository`;
  - la migración `V<fecha>__audit_incident_indexes.sql`, con los índices `audit_events (incident_uuid, occurred_at, event_id)` e `incident_state_periods (incident_uuid)`;
  - `medicion.md`, `medicion.sql` y `medicion-consultas.sql`, junto a esta spec: los planes de `EXPLAIN ANALYZE` con y sin cada índice, en una base aparte creada solo para esto.
- Test que lo demuestra: `IncidentStatePeriodsIntegrationTest`:
  - el ciclo completo, con reapertura y reasignación en curso;
  - los mismos eventos en varios órdenes, y dos a la vez;
  - un hueco que luego se rellena, y dos cambios con la misma fecha;
  - los eventos que no cambian el estado.
- Verificar: `./mvnw -q -Dtest=IncidentStatePeriodsIntegrationTest test`
- [ ] Hecho

#### 4. Reconstruir

Con el perfil `rebuild`, el servicio arranca sin web, rehace las tablas en una transacción y termina.

- Ficheros: `summary/RebuildSummariesRunner`, `application-rebuild.yml`, `summary/AuditSummaries` y `summary/AuditSummaryRepository`.
- Test que lo demuestra: `RebuildSummariesIntegrationTest`:
  - recibe eventos desordenados, guarda las tres tablas, las estropea, reconstruye y compara fila a fila;
  - un evento que llega a mitad espera y cuenta una vez;
  - un fallo a mitad deja todo como estaba;
  - sin el perfil, el proceso no existe.
- Documentos de la primera PR: `CHANGELOG.md`, `services/audit/README.md` (cómo reconstruir), y las notas con fecha sobre las tablas resumen en el DD-003 (7.3 y 7.4) y el ADR-0020.
- Verificar: `./mvnw -q -Dtest=RebuildSummariesIntegrationTest test`
- [ ] Hecho

### Fase 2 · Consultar

#### 5. Comprobar el token

- Ficheros:
  - `pom.xml` (`jjwt`), `application.yml` y `docker-compose.yml` (`JWT_PUBLIC_KEY`);
  - `web/JwtPublicKeyProperties`, `web/AccessTokenVerifier`, `web/AuditReaderInterceptor` y `web/ApiSecurityConfiguration`;
  - `web/ApiException`, con el estado y el código, y `web/ProblemDetailHandler`, que la convierte en ProblemDetail;
  - en los tests, `TestTokens`, que crea un par de claves en memoria. `TestcontainersConfiguration` y los tres tests web que hay la usan para arrancar.
- Test que lo demuestra:
  - `AccessTokenVerifierTest`: válido, caducado, alterado, de otra clave, HS256 y sin firma;
  - `AuditReaderInterceptorWebTest`: cada rol, sin token, los dos cruces con la clave de servicio, y el arranque sin clave pública o con una no válida.
- Verificar: `./mvnw -q -Dtest='AccessTokenVerifierTest,*WebTest' test`
- [ ] Hecho

#### 6. Listado de eventos

- Ficheros:
  - `query/AuditEventQueryController`, `query/AuditEventQueryService` y `query/AuditEventQueryRepository`;
  - `query/AuditEventQuery`, `query/AuditEventResponse`, `query/CursorPage` y `query/EventCursor`;
  - `web/ProblemDetailHandler`: un valor mal escrito da 400 con un mensaje propio, porque el de Spring enseña la clase de Java;
  - `web/OpenApiConfiguration` y `docs/openapi.json`.
- Test que lo demuestra:
  - `AuditEventQueryWebTest`: la respuesta entera, y los 400 y 422 de cada parámetro;
  - `AuditEventQueryIntegrationTest`: filtros (también `resourceType=INCIDENT`), orden, páginas con fechas repetidas, y texto presente, borrado e inexistente.
- Verificar: `./mvnw -q -Dtest='AuditEventQuery*Test,OpenApiContractTest,ProblemDetailWebTest' test`
- [ ] Hecho

El contrato se regenera, en este paso y en los dos siguientes, con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.

#### 7. Actividad, reabiertas y rechazadas, y duraciones

- Ficheros:
  - `query/AuditStatsController`, `query/AuditStatsService` y `query/AuditStatsRepository`;
  - `query/StatsPeriodQuery` y `query/GroupedStatsQuery`, con la validación del periodo;
  - `query/ActivityResponse`, `query/ReopenedRejectedResponse` y `query/StateDurationsResponse`;
  - `docs/openapi.json`.
- Test que lo demuestra:
  - `AuditStatsWebTest`: la respuesta entera de cada ruta, 366 y 367 días, y fechas ausentes o al revés;
  - `AuditStatsIntegrationTest`: por día y por semana, semana cortada por el periodo, mediana y p90 con valores conocidos, y las mismas cifras calculadas directamente sobre el registro.
- Verificar: `./mvnw -q -Dtest='AuditStats*Test,OpenApiContractTest' test`
- [ ] Hecho

#### 8. Actividad por persona

- Ficheros: `query/StaffActivityQuery`, `query/StaffActivityResponse`, `query/StaffCursor`, los tres `query/AuditStats*` y `docs/openapi.json`.
- Test que lo demuestra: `StaffActivityWebTest` (respuesta entera, `pageSize` y `pageToken`) y `StaffActivityIntegrationTest` (páginas completas, sin ciudadanos, y el último nombre y rol).
- Verificar: `./mvnw -q -Dtest='StaffActivity*Test,OpenApiContractTest' test`
- [ ] Hecho

### Fase 3 · Operar

#### 9. Índices

Se mide cada consulta con y sin cada índice, con 100.000 incidencias, en una base aparte creada solo para esto.

| Índice candidato | Consulta |
|---|---|
| `audit_events (occurred_at, event_id)` | Listado sin filtros o por fechas |
| `audit_events (actor_id, occurred_at, event_id)` | Listado por persona, y su último nombre |
| `incident_state_periods (status, left_at)` | Mediana y p90; se compara con `(left_at)` solo |

Se repite también la comparación entre calcular sobre el registro y leer las tablas resumen, con 1, 4 y 10 consultas a la vez. La decisión 1 de la spec enlaza a ese resultado.

- Ficheros: `medicion.sql` y `medicion.md`, que ya existen, y la migración `V<fecha>__audit_query_indexes.sql`, solo con los que aporten.
- Test que lo demuestra: los planes de `EXPLAIN ANALYZE` en `medicion.md`, y los tests de integración de los pasos 3, 6, 7 y 8, que siguen en verde.
- Verificar: `./mvnw -q -Dtest='*IntegrationTest' test`
- [ ] Hecho

#### 10. Métricas

- Ficheros: `pom.xml` (`micrometer-registry-prometheus`), `application.yml` (el endpoint y los tramos, con uno en 500 ms) y `observability/prometheus/prometheus.yml`.
- Test que lo demuestra: `MetricsIntegrationTest`: envía un evento nuevo, uno repetido y uno rechazado, hace una lectura con filtros y revisa las cuentas, los tramos y las etiquetas.
- Verificar: `./mvnw -q -Dtest=MetricsIntegrationTest test`
- [ ] Hecho

#### 11. Documentos

- Ficheros:
  - DD-003, con notas con fecha: en 7.2, el 422 del receptor y que `reopened-rejected` cuenta acciones; en 7.3, que el registro no guarda el evento original;
  - ADR-0020, con una nota con fecha: el receptor también responde 422;
  - `services/audit/README.md`: cómo consultar y cómo reconstruir;
  - `docs/architecture.md`, `docs/development.md`, `docs/deployment.md` y `.env.example`;
  - `docs/architecture/workspace.dsl`: el servicio ya sirve consultas; la llamada desde la web sigue como `Futuro`;
  - `docs/specs/lifecycle/README.md` y `CHANGELOG.md`.
- Cómo se comprueba: se siguen los comandos del README con Docker Compose. Se valida una incidencia, se consulta su historia con el usuario `auditor@urbanpulse.dev`, se reconstruye y se repite la consulta: sale lo mismo.
- Verificar: `docker compose --profile app config --quiet`, desde la raíz.
- [ ] Hecho

## Verificación final

- [ ] `./mvnw -B verify` en verde en `services/audit/`, en el CI de la PR.
- [ ] `services/audit/docs/openapi.json` regenerado. El de la aplicación no cambia.
- [ ] `workspace.dsl` al día.
- [ ] Cada criterio de aceptación tiene su test:

| Criterio | Test |
|---|---|
| 1 a 6. Quién puede leer | `AccessTokenVerifierTest` y `AuditReaderInterceptorWebTest` |
| 7 a 12. Listado | `AuditEventQueryIntegrationTest` |
| 13, 16, 17 y 21. Indicadores | `AuditStatsIntegrationTest` |
| 14 y 15. Días y cambios de hora | `AuditSummariesIntegrationTest`, `IncidentStatePeriodsIntegrationTest` y `AuditStatsIntegrationTest` |
| 18 y 19. Qué corta un periodo | `IncidentStatePeriodsIntegrationTest` |
| 20. Actividad por persona | `AuditSummariesIntegrationTest` y `StaffActivityIntegrationTest` |
| 22 y 25. Repetidos, y todo o nada | `AuditSummariesIntegrationTest` |
| 23 y 24. Desorden y huecos | `IncidentStatePeriodsIntegrationTest` |
| 26. Texto borrado | `AuditSummariesIntegrationTest` y `AuditEventQueryIntegrationTest` |
| 27 a 30. Reconstrucción | `RebuildSummariesIntegrationTest` |
| 31 a 33. Errores y respuesta entera | `AuditEventQueryWebTest`, `AuditStatsWebTest` y `StaffActivityWebTest` |
| 34. Contrato | `OpenApiContractTest` |
| 35 y 36. Métricas | `MetricsIntegrationTest` |

## ¿Qué haría fallar esto?

| Riesgo | Cómo se evita | Cómo se detecta |
|---|---|---|
| Las tablas resumen se separan del registro | Van en la misma transacción que el evento | El test que compara cada indicador con el cálculo directo |
| Nadie lanza la reconstrucción al desplegar | Está en el README del servicio y en `docs/deployment.md` | Los indicadores empiezan el día del despliegue |
| Una ruta nueva queda sin proteger | El interceptor cubre todo `/api/**` | El test de accesos recorre las cinco rutas |

## Riesgos y notas

- **Durante la reconstrucción, los eventos que esperan ocupan conexiones** a la base de datos. Con 550.000 eventos son unos segundos ([medicion.md](medicion.md)). Con muchos más, las consultas podrían esperar también: se lanza con poca actividad.
- **Todas las acciones de un mismo tipo y día suman en la misma fila**, así que se esperan unas a otras. La transacción es corta y nadie espera por ella.
- **El RQ-5 no queda demostrado aquí.** Falta la medición con k6.
