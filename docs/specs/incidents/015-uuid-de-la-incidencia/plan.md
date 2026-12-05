# Plan · 015 · UUID estable de la incidencia

Spec: [spec.md](spec.md) · [Issue #196](https://github.com/josejavigb/urbanpulse-/issues/196)

La spec está aprobada (2026-12-04). Este plan no cambia su alcance. Los comandos son para Windows, desde la raíz del repositorio.

## Punto de partida

- `Incident.report(...)` es la única forma de crear una incidencia (`incidents/domain/Incident.java`, método `report`). La entidad no tiene setters, así que `uuid` se asigna ahí y se mapea `nullable = false, updatable = false, unique = true`.
- `IncidentService.create` guarda la incidencia y publica `IncidentCreated` con cuatro argumentos (`IncidentService.java:79-82`). `toResponse` (`IncidentService.java:348`) y `toSummary` (`IncidentService.java:325`) son los únicos sitios de producción que construyen `IncidentResponse` e `IncidentSummary`.
- `IncidentNotFoundException` solo tiene un constructor con `Long` (`IncidentNotFoundException.java:10`): `idOf(UUID)` necesita uno nuevo con `UUID` y el mismo `code` `INCIDENT_NOT_FOUND`.
- `IncidentService` ya tiene métodos de fachada que no leen la sesión (`findById`, `changeStatus`, `findOpenWithinDistance`); `uuidOf` e `idOf` siguen ese patrón, con `@Transactional(readOnly = true)`.
- Spring Modulith guarda cada publicación en `event_publication.serialized_event` (columna `TEXT` con el JSON del evento; migración `V202610271630__urbancontext_event_publication_registry.sql`). Los tests actuales ya lo leen con `serialized_event::jsonb ->> 'incidentId'` (`UrbanContextEventRecoveryTest`). No hay serializador propio ni test de reenvío: se usa el de Spring Modulith y `republish-outstanding-events-on-restart: true` (`application.yml`).
- `scripts/volume-data/sql/20-incidents.sql:344` inserta con **lista de columnas explícita** (`insert into incidents (id, title, ..., category_id) select ...`). La columna `uuid` no está en la lista, así que el valor por defecto `gen_random_uuid()` la cubre y la carga no cambia.

## Pasos

### 1. Migración, entidad y test de integración

- Ficheros: `src/main/resources/db/migration/V202612051800__incidents_add_uuid.sql` (`uuid uuid not null default gen_random_uuid()` y `constraint incidents_uuid_key unique (uuid)`), `src/main/java/com/urbanpulse/backend/incidents/domain/Incident.java` (campo `uuid`, `UUID.randomUUID()` en `report`, getter de Lombok), `src/test/java/com/urbanpulse/backend/incidents/IncidentUuidIntegrationTest.java` y `src/test/java/com/urbanpulse/backend/DatabaseMigrationTest.java`.
- Test que lo demuestra:
  - Criterios 2, 3 y 4: `IncidentUuidIntegrationTest` (`save_newIncident_hasUuidAndReloadsTheSame`, `save_twoIncidents_haveDifferentUuid`, `update_uuidAlreadyInUse_isRejectedByDatabase`, `changeStatus_afterSave_keepsUuid`). Añadir ahí un caso `changePriority_afterSave_keepsUuid`: la asignación vive en `lifecycle` y no toca la fila de `incidents`, así que bastan estado y prioridad.
  - Criterio 1: el test actual `insert_withoutUuid_getsDifferentDefaultUuidPerRow` solo prueba el valor por defecto, **no** el relleno de filas anteriores a la migración. Falta un test en `DatabaseMigrationTest`, que ya migra por partes con `flywayFor(schema).target(...)` (líneas 110 y 136): `migrateToUuid_withExistingIncidents_fillsDistinctUuidsAndKeepsThemOnRemigrate`. Migra hasta `target("202611031200")`, inserta 3 incidencias con el esquema anterior, migra del todo y comprueba que los 3 UUID no son nulos y son distintos. Vuelve a ejecutar `migrate()` (no hace nada) y comprueba que son los mismos.
- Verificar: `.\mvnw.cmd -Dtest='IncidentUuidIntegrationTest,DatabaseMigrationTest' test`
- [x] Hecho

### 2. Fachada `uuidOf` / `idOf`

- Ficheros: `incidents/IncidentService.java` (dos métodos públicos), `incidents/IncidentNotFoundException.java` (constructor `IncidentNotFoundException(UUID incidentUuid)`), `incidents/domain/IncidentRepository.java` (consulta derivada `Optional<Incident> findByUuid(UUID uuid)`). Tests en `IncidentServiceTest` (unitario con repositorio simulado) e `IncidentUuidIntegrationTest` (PostgreSQL).
- Cambio: `uuidOf(Long)` lee con `findById` y devuelve `getUuid()`; `idOf(UUID)` lee con `findByUuid` y devuelve `getId()`. Los dos lanzan `IncidentNotFoundException` si no existe. Ninguno usa `CurrentUserService` ni `requireAnyRole`, para servir desde un listener (como `UserDirectory`). Javadoc en español que lo diga.
- Test que lo demuestra (criterio 5):
  - `IncidentServiceTest`: `uuidOf_withKnownId_returnsUuid`, `idOf_withKnownUuid_returnsId`, `uuidOf_withUnknownId_throwsIncidentNotFound`, `idOf_withUnknownUuid_throwsIncidentNotFound`, `uuidOfAndIdOf_withoutSession_doNotTouchCurrentUserService` (`verifyNoInteractions(currentUserService)`).
  - `IncidentUuidIntegrationTest`: `idOf_uuidOf_areInverseWithoutSession` (crea una incidencia, no simula `CurrentUserService`, comprueba `idOf(uuidOf(id)) == id` y `uuidOf(idOf(uuid)) == uuid`).
- Verificar: `.\mvnw.cmd -Dtest='IncidentServiceTest,IncidentUuidIntegrationTest' test`
- [x] Hecho

### 3. `uuid` en la API y contrato OpenAPI

- Ficheros de producción: `incidents/IncidentResponse.java` y `incidents/IncidentSummary.java` (componente `UUID uuid` justo después de `id`), y los mapeos `toResponse` y `toSummary` de `IncidentService.java`. Contrato: `docs/api/openapi.json`.
- Ficheros de test que dejan de compilar (constructores posicionales de los records). **No están en la sección "Impacto" de la spec**, véase "Cambios en otros bloques" más abajo:
  - `incidents` (P2): `AttachmentServiceTest.java:403`, `CommentServiceTest.java:270`, `web/IncidentControllerTest.java:98` (`IncidentSummary`) y `:282` (`IncidentResponse`).
  - `lifecycle` (P3): `AssignmentServiceTest.java:465`, `PriorityServiceTest.java:264`, `StatusChangeServiceTest.java:733`, `notification/NotificationListenerTest.java:354`, `web/AssignmentControllerTest.java:195`, `web/IncidentLifecycleControllerTest.java:294`, `web/PriorityControllerTest.java:191`.
  - `search` (P4): `DuplicateDetectionServiceTest.java:162`.
  - En todos se añade un `UUID` de prueba (una constante o `UUID.fromString(...)`) en el segundo argumento. Es mecánico.
- Test que lo demuestra (criterios 2 y 8):
  - `IncidentControllerTest`: ampliar `create_withValidRequest_returns201WithLocation` y `getIncident_withExistingId_returns200` con `jsonPath("$.uuid")`, y `findMine_withDefaults_returns200WithPage` con `jsonPath("$.items[0].uuid")`.
  - `IncidentApiIntegrationTest.create_thenGetLocation_returnsSameIncident`: el 201 y el GET devuelven el mismo `uuid`, y es un UUID válido y no nulo.
  - `IncidentListIntegrationTest.findMine_with25Incidents_returnsNewest20AndThenRemaining5`: cada elemento lleva `uuid`.
  - `OpenApiContractTest`: tras regenerar, el diff de `docs/api/openapi.json` solo añade `uuid` (`format: uuid`; la instantánea no usa `required`, lo obligatorio sale del `Required<...>` del frontend) a `IncidentResponse` e `IncidentSummary`.
- Verificar:
  - `.\mvnw.cmd -Dtest='IncidentControllerTest,IncidentApiIntegrationTest,IncidentListIntegrationTest' test`
  - `.\mvnw.cmd -Dtest=OpenApiContractTest -DupdateSnapshot=true test`
  - `git diff docs/api/openapi.json` (revisar que solo hay campos añadidos)
  - `.\mvnw.cmd -Dtest=OpenApiContractTest test`
  - Además, `.\mvnw.cmd -DskipTests test-compile` para confirmar que compila todo el árbol de tests de lifecycle y search.
- [x] Hecho

### 4. `incidentUuid` en `IncidentCreated` y compatibilidad con eventos antiguos

- Ficheros: `incidents/IncidentCreated.java` (componente `UUID incidentUuid` al final, y Javadoc que lo diga), `incidents/IncidentService.java:80-82` (pasa `savedIncident.getUuid()`). Los 17 `new IncidentCreated(` de tests de otros bloques van en el paso 5, **en el mismo commit**, porque si no el árbol de tests no compila.
- Test que lo demuestra:
  - Criterio 6: ampliar `IncidentCreatedEventIntegrationTest.create_publishesExactlyOneIncidentCreated`: el evento recibido lleva `incidentUuid` igual al `uuid` de la respuesta del alta y al de `incidentRepository.findById(id)`. Ampliar también `IncidentServiceTest` (el test unitario de `create` que captura el evento) con la misma comprobación.
  - Criterio 7: clase nueva `IncidentCreatedLegacyEventIntegrationTest` (en `src/test/java/com/urbanpulse/backend/incidents/`; `@SpringBootTest` + `TestcontainersConfiguration`, con `CurrentUserService` simulado como en `IncidentCreatedEventIntegrationTest`). Es nueva porque ninguna clase actual reenvía publicaciones. Test mínimo `resubmit_publicationWithoutIncidentUuid_isProcessedByAllListeners`:
    1. Crea una incidencia con `IncidentService.create` y espera a que sus publicaciones (`event_publication`, `event_type = IncidentCreated`, `serialized_event::jsonb ->> 'incidentId' = id`) estén completas (`completion_date is not null`, con Awaitility, como `UrbanContextEventRecoveryTest`). Comprueba de paso que ese JSON contiene `incidentUuid`.
    2. Con `JdbcTemplate`, reescribe esas filas como si fueran antiguas: `update event_publication set serialized_event = (serialized_event::jsonb - 'incidentUuid')::text, completion_date = null, status = null where ...`. Así no se codifica el formato del `listener_id`.
    3. Llama a `IncompleteEventPublications.resubmitIncompletePublications(p -> p.getEvent() instanceof IncidentCreated e && e.incidentId().equals(id))`. El filtro deserializa el evento, de modo que el test falla si falta el campo y Jackson no lo tolera (`incidentUuid` nulo).
    4. Espera a que todas las filas vuelvan a tener `completion_date` y comprueba que no hay una fila incompleta ni un fallo de listener en P4 (`duplicate_candidates` sin error) ni en P5 (`urban_contexts` con la fila de la incidencia).
  - Si el paso 3 sale rojo porque la deserialización no admite el campo ausente, se **para** y se propone un cambio del plan (p. ej. `@JsonIgnoreProperties`/valor por defecto en el record o un constructor de compatibilidad); no se improvisa.
- Verificar: `.\mvnw.cmd -Dtest='IncidentCreatedEventIntegrationTest,IncidentCreatedLegacyEventIntegrationTest,IncidentServiceTest' test` (junto con el paso 5).
- [x] Hecho

### 5. Cambios en otros bloques: construcciones de `IncidentCreated` en tests de P4 y P5

- Ficheros (9 ficheros, 17 construcciones; confirmado con `grep -rn "new IncidentCreated(" src`):
  - `search` (P4), revisión de @Javier-Hernando: `search/DuplicateDetectionServiceTest.java` (6), `search/listener/IncidentCreatedDuplicateListenerTest.java` (1).
  - `urbancontext` (P5), revisión de @juanjosolerg: `ContextResolverTest` (1), `UrbanContextAuthenticatedHttpTest` (1), `UrbanContextConcurrencyTest` (2), `UrbanContextHttpIntegrationTest` (1), `UrbanContextIntegrationTest` (2), `UrbanContextOperatorConcurrencyTest` (2), `UrbanContextRestartIntegrationTest` (1).
- Cambio: añadir un quinto argumento `UUID` a cada construcción. No cambia ninguna lógica de producción de esos módulos ni se tocan sus aserciones. Es **el mismo commit que el paso 4** para que compile.
- Test que lo demuestra (criterios 7 y 8): los propios tests de esos ficheros siguen en verde, y `IncidentCreatedDuplicateListenerTest.on_incidentCreated_delegatesToDetectionService` demuestra que el listener de P4 tolera el evento.
- Verificar: `.\mvnw.cmd -Dtest='DuplicateDetectionServiceTest,IncidentCreatedDuplicateListenerTest,ContextResolverTest,UrbanContext*Test,UrbanContextOperatorConcurrencyTest' test`
- [x] Hecho

### 6. Frontend: tipos y fixtures

- Ficheros: `frontend/src/features/incidents/list/IncidentCard.test.tsx` (fixture `incident()`, línea 10) y `frontend/src/features/incidents/list/MyIncidentsPage.test.tsx` (función `incident`, línea 14) y `frontend/src/features/incidents/detail/IncidentPriorityHistory.test.tsx` (pasa el fixture como `Incident` tipado; lo señaló `tsc`): añadir `uuid` con un UUID de prueba. `frontend/src/api/generated/api.d.ts` se regenera con `npm run generate:api` y no se sube. `detail/testFixtures.ts` no está tipado y no cambia. No se toca ningún componente.
- Test que lo demuestra (criterio 9): `npm run build` ejecuta `tsc` tras regenerar los tipos y falla si algún fixture tipado como `IncidentSummary` no lleva `uuid` (es obligatorio porque `IncidentSummary` e `Incident` son `Required<...>` del esquema). Los tests de `IncidentCard` y `MyIncidentsPage` siguen en verde: sin cambio de comportamiento. Requiere el paso 3 hecho (`openapi.json` regenerado).
- Verificar: `cd frontend; npm ci; npm run lint; npm run build; npm test`
- [x] Hecho

### 7. ADR-0018

- Ficheros: `docs/architecture/adrs/0018-uuid-estable-de-la-incidencia-junto-al-id-numerico.md` (el último existente es el 0017), con la plantilla de `docs/architecture/adrs/template.md` y la skill `adr`, y su línea en `docs/architecture/adrs/README.md`. Se añade a la lista de vigentes de `AGENTS.md` solo al aceptarse (dos aprobaciones en la PR).
- Contenido: contexto (DD-001 §6.2 y DD-004 §8), decisión (columna `uuid` única e inmutable, el `Long` sigue como clave y en las URL; `IncidentCreated` lleva `incidentUuid`; fachada `uuidOf`/`idOf`), alternativas (DD-001: B, C) y consecuencias. Estado `proposed` hasta su aprobación. Revisión de @IgnacioUMA.
- `docs/architecture/workspace.dsl`: **no necesita cambio**. No hay contenedores ni relaciones nuevas; el módulo `incidents` y sus relaciones con `search` y `urbancontext` (líneas 43, 99 y 102) siguen igual.
- Test que lo demuestra: criterio 8 (docs); no hay test automático. `ModularityTests` no cambia y se ejecuta en la verificación final.
- Verificar: `.\mvnw.cmd -Dtest=ModularityTests test` y revisión de enlaces del índice.
- [x] Hecho

### 8. Cierre

- Ficheros: `CHANGELOG.md` (en `[Unreleased]`, bajo **Added**: `uuid` en las respuestas de incidencia y en `IncidentCreated`, y `IncidentService.uuidOf`/`idOf`; spec `incidents/015`, issue #196), `docs/specs/incidents/015-uuid-de-la-incidencia/spec.md` (`estado: implementada`) y este plan con la evidencia.
- Deuda técnica: **ninguna** entrada nueva en `docs/specs/incidents/deuda-tecnica.md`. La spec no recorta alcance ni simula dependencias; las rutas con UUID y el sobre de eventos son decisiones fuera de alcance de otras specs, no deuda de esta. Si el equipo quiere dejar constancia de que los DTO de P4 aún no llevan `uuid`, se añadiría `D-<N>`, pero la spec lo deja a su dueño.
- Verificación: 
  - `.\mvnw.cmd -B verify`
  - `node --test 'scripts/volume-data/**/*.test.mjs'`
  - `cd frontend; npm ci; npm run lint; npm run build; npm test`
  - `VolumeDataIntegrationTest` va dentro de `verify`; comprobar que sigue en verde. Si hay base de datos de la carga disponible, `node scripts/volume-data/volume.mjs generate` y `verify` (criterio 8).
  - Subagente `spec-verifier` con la ruta de la spec y después `/code-review` sobre el diff.
- [x] Hecho

## Cambios en otros bloques

El plan toca tests de bloques ajenos solo para que compilen tras añadir un componente a un record de P2. No cambia ninguna lógica de producción ni ninguna aserción de esos módulos.

| Bloque | Qué | Revisa |
|---|---|---|
| P4 `search` | 6 constructores de `IncidentCreated` y 1 de `IncidentResponse` en `DuplicateDetectionServiceTest`, y 1 de `IncidentCreated` en `IncidentCreatedDuplicateListenerTest` | @Javier-Hernando |
| P5 `urbancontext` | 10 constructores de `IncidentCreated` en 7 tests | @juanjosolerg |
| P3 `lifecycle` | 1 constructor de `IncidentResponse` en cada uno de 7 tests (no está en la spec; véase "Riesgos y notas") | @josejavigb |

## Trazabilidad de criterios

| Criterio | Paso | Test |
|---|---|---|
| 1. Incidencias existentes | 1 | `DatabaseMigrationTest.migrateToUuid_withExistingIncidents_fillsDistinctUuidsAndKeepsThemOnRemigrate` (nuevo); `IncidentUuidIntegrationTest.insert_withoutUuid_getsDifferentDefaultUuidPerRow` |
| 2. Alta | 1 y 3 | `IncidentUuidIntegrationTest.save_newIncident_hasUuidAndReloadsTheSame`; `IncidentApiIntegrationTest.create_thenGetLocation_returnsSameIncident`; `IncidentControllerTest.create_withValidRequest_returns201WithLocation` y `getIncident_withExistingId_returns200` |
| 3. Unicidad | 1 | `IncidentUuidIntegrationTest.update_uuidAlreadyInUse_isRejectedByDatabase` |
| 4. Inmutable | 1 | `IncidentUuidIntegrationTest.changeStatus_afterSave_keepsUuid` y `changePriority_afterSave_keepsUuid` |
| 5. Fachada | 2 | `IncidentServiceTest.uuidOf_*`, `idOf_*`; `IncidentUuidIntegrationTest.idOf_uuidOf_areInverseWithoutSession` |
| 6. Evento | 4 | `IncidentCreatedEventIntegrationTest.create_publishesExactlyOneIncidentCreated` (ampliado); `IncidentServiceTest` (captura del evento) |
| 7. Evento antiguo | 4 y 5 | `IncidentCreatedLegacyEventIntegrationTest.resubmit_publicationWithoutIncidentUuid_isProcessedByAllListeners` (nuevo) |
| 8. Compatibilidad | 3, 6 y 8 | `OpenApiContractTest`; `VolumeDataIntegrationTest`; `volume.mjs generate`/`verify`; `.\mvnw.cmd -B verify`; frontend `lint`, `build`, `test` |
| 9. Frontend | 6 | `npm run build` (tipos) y `IncidentCard.test.tsx`, `MyIncidentsPage.test.tsx` |

## Verificación final

- [x] `.\mvnw.cmd -B verify` en verde: `Tests run: 1649, Failures: 0, Errors: 0, Skipped: 0`, BUILD SUCCESS (2026-12-05, con develop integrado y la migración renombrada a `V202612051800`)
- [x] Cada criterio de aceptación tiene su test (tabla anterior)
- [x] `docs/api/openapi.json` regenerado y con solo campos añadidos
- [x] ADR-0018 escrito (`proposed`, pendiente de la revisión de @IgnacioUMA) y en el índice; `workspace.dsl` sin cambios
- [x] `node --test 'scripts/volume-data/**/*.test.mjs'` 71/71; frontend `lint` y `build` correctos y `npx vitest run --maxWorkers=2` 513/513. Con el paralelismo por defecto fallan 4 o 5 tests por tiempo, también sin esta rama (problema previo, #157)
- [ ] `spec-verifier` y `/code-review` sin hallazgos abiertos

## ¿Qué haría fallar esto?

- La deserialización de una publicación antigua rechaza el campo ausente → se detecta con `IncidentCreatedLegacyEventIntegrationTest` (paso 4).
- Un test de otro bloque se queda sin compilar al cambiar un record de P2 → se detecta con `.\mvnw.cmd -DskipTests test-compile` al final de los pasos 3 y 4/5.
- `gen_random_uuid()` en una tabla grande bloquea o reescribe la tabla → con el volumen de la v1 es aceptable; se mide con el `DatabaseMigrationTest` y la carga de volumen.
- La carga SQL deja de funcionar → no debería: la lista de columnas es explícita y el valor por defecto se queda; lo detecta `VolumeDataIntegrationTest`.

## Riesgos y notas

- Resuelto al implementar: la spec ya recoge los constructores de `IncidentResponse` de `lifecycle` (P3) y `search`; el criterio 1 tiene su test en `DatabaseMigrationTest`; `findByUuid` y el constructor `IncidentNotFoundException(UUID)` son internos de P2.
- `IncidentNotFoundException(UUID)` no incluye el UUID en el mensaje, para no escribirlo en los logs (DD-001 §7.5).
- `volume.mjs generate`/`verify` contra una base real no se ha ejecutado; lo cubre `VolumeDataIntegrationTest`, que ejecuta el mismo SQL.
