# Plan · incidents/003 · Registrar incidencia con localización y precisión

Spec: [spec.md](spec.md) · Issue: **#33** (`Closes #33`) · Rama: `feature/incidents-report`

## Contexto

Hoy una incidencia no guarda ni quién la reporta ni de dónde viene la posición (RF03 y RF04), y nadie se entera de que se ha creado (RF26). Esta spec hace cuatro cosas:
- Añade `reporterId`, `locationSource` y `accuracyMeters`. `accuracyMeters` es obligatoria con `GPS` y debe ir vacía en los demás casos.
- Cambia la fachada para que reciba un comando propio, `ReportIncidentCommand`, en vez del DTO de `web/`.
- Publica `IncidentCreated` dentro de la transacción del alta.
- Obtiene el usuario actual a través de una fachada mínima y provisional de `identity`, porque P1 aún no existe.

## Hechos comprobados

- **Spec y registro de deuda:** existen, sin trackear. El registro ya tiene D-01 a D-06. **La issue es la #33**, abierta.
- **P1:** no ha publicado nada de `identity` ni de `shared` en ninguna rama remota. La issue #22 propone, solo como ejemplo, `IdentityService`. **Decidido contigo:** se usa `CurrentUserService`, como dice la spec, y se señala en la PR.
- **El ADR-0012 no existe**, aunque el Objetivo de la spec lo cita ("navegador"). El ADR-0009 (`accepted`) dice React Native. No afecta al backend; va en las notas de la PR.
- **Puntos que se rompen al cambiar firmas:**
  - `Incident.report`: `IncidentService:23` y 6 llamadas en los tests.
  - `new IncidentResponse`: `IncidentService:63` e `IncidentControllerTest:136`.
  - `create(...)`: el controlador y 4 tests.
  - `new IncidentCreateRequest`: 4 tests.
  - `new IncidentService(repository)`: 6 veces en `IncidentServiceTest`.
  - **Los cuerpos JSON de `IncidentControllerTest` e `IncidentApiIntegrationTest`**, incluidos los inválidos, no llevan `locationSource`. Sin él darían 400 por el motivo equivocado: hay que añadirlo.
- **APIs comprobadas en `~/.m2`:**
  - **Verificado:** `ApplicationEventPublisher.publishEvent(Object)`, `@TransactionalEventListener(phase)` con `AFTER_COMMIT`, `@RecordApplicationEvents` con `ApplicationEvents.stream(Class)` (su listener está registrado por defecto en `spring.factories`), `@AssertTrue`, `@PositiveOrZero` y `DefaultHandlerExceptionResolver` con `MethodArgumentNotValidException` y `HttpMessageNotReadable`.
  - **NO VERIFICADO**, lo comprueban los tests:
    - Que Hibernate Validator ejecute un `@AssertTrue` en un método `is…()` de un record: paso 4.
    - Que un valor de enum desconocido en el JSON dé 400: paso 4, criterio 5.
    - El valor por defecto de `fallbackExecution`: no influye, porque siempre publicamos dentro de una transacción.
- **Sin configuración propia:** no hay ninguna propiedad `urbanpulse.*` ni ninguna clase `@Configuration`.

## Pasos

Uno a uno y en orden. Cada paso deja el proyecto compilando y en verde. En Windows, los comandos son `mvnw.cmd`.

### 0. Preparación (yo)
- Ejecutar `./mvnw -B verify` como línea base.
- Guardar el plan en `docs/specs/incidents/003-registrar-incidencia/plan.md`.
- Spec 003:
  - `estado: aprobada` e `Issue: #33`.
  - En "Dependencia con P1", cambiar "(la firma pedida en la issue #22)" por "(la #22 la propone como ejemplo con otro nombre, `IdentityService`; la confirma o renombra el dueño de P1)".
- **Lo ejecuta:** yo.
- [x] Hecho (línea base: 131 tests en verde)

### 1. Fachada provisional de `identity` (bloque P1, declarado)
- **Ficheros:**
  - `identity/CurrentUserService.java`: interfaz pública con `Long currentUserId()`. Javadoc: provisional, deuda D-06, la sustituye P1 con el JWT.
  - `identity/DevCurrentUserService.java`: clase `@Service` **package-private**, con `@Value("${urbanpulse.dev.current-user-id:1}") Long`. Comentario: "Provisional (D-06): borrar cuando P1 implemente el usuario autenticado".
- **Lo demuestra:** `BackendApplicationTest` arranca con el bean, y el criterio 1 del paso 6 comprueba `reporterId = 1`. No lleva test unitario propio: no tiene lógica.
- **Verificar:** `./mvnw -B -Dtest=BackendApplicationTest test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 2. `LocationSource` y su regla (primero el test)
- **Test primero:** `incidents/LocationSourceTest`, `accepts_forEachSourceAndAccuracy_matchesRule`. Es un `@ParameterizedTest` con estos casos:
  - `GPS` con 12.5 → `true`; con 0 → `true`; con `null` → `false`; con -1 → `false`.
  - `MAP` y `MANUAL` con `null` → `true`; con 12.5 → `false`.
- **Ficheros:** `incidents/LocationSource.java`. Enum `GPS, MAP, MANUAL` con `public boolean accepts(Double accuracyMeters)`: con `GPS`, no nula y ≥ 0; en los demás casos, nula. Es la **única** implementación de la regla.
- **Verificar:** `./mvnw -Dtest=LocationSourceTest test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 3. Comando, entidad y fachada (primero el test de dominio)
- **Tests primero:**
  - En `IncidentTest`:
    - `report_withGpsAndAccuracy_storesReporterAndLocation`.
    - `report_withMapAndNoAccuracy_storesNullAccuracy`.
    - `report_withInconsistentAccuracy_throwsIllegalArgument`, parametrizado: `GPS` sin precisión, `MAP` con precisión y `GPS` con -1.
  - En `IncidentServiceTest` (con `@Mock CurrentUserService`): `create_withValidCommand_savesIncidentWithCurrentUserAsReporter`.
- **Ficheros:**
  - Nuevo: `incidents/ReportIncidentCommand.java`, record exacto de la spec.
  - `domain/Incident.java`:
    - Campos `reporterId` (`@Column(nullable = false)`), `locationSource` (`@Enumerated(STRING)`, `@Column(nullable = false, length = 10)`) y `accuracyMeters`.
    - `report(ReportIncidentCommand command, Long reporterId, Instant reportedAt)`: si `!command.locationSource().accepts(command.accuracyMeters())`, lanza `IllegalArgumentException` antes de crear nada.
  - `IncidentResponse`: los 14 campos en el orden de la spec. También `toResponse`.
  - `IncidentService`:
    - Inyecta `CurrentUserService`.
    - `create(ReportIncidentCommand)` obtiene `currentUserService.currentUserId()` y llama a `Incident.report(command, reporterId, Instant.now())`.
  - `web/IncidentCreateRequest`: añade `@NotNull LocationSource locationSource` y `@PositiveOrZero Double accuracyMeters`.
  - `web/IncidentController`: transforma la petición en el comando (un método privado `toCommand`).
  - **Tests existentes, solo adaptación mecánica** de firmas y datos:
    - `IncidentServiceTest`, `IncidentStatusChangeIntegrationTest` (pasa a `ReportIncidentCommand`) e `IncidentCreateRequestValidationTest` (helper con 7 argumentos).
    - `IncidentControllerTest` e `IncidentApiIntegrationTest`: `"locationSource": "MAP"` en **todos** los cuerpos, incluidos los inválidos, para que sigan fallando por su motivo.
    - Ninguna aserción se debilita.
- **Verificar:** `./mvnw -B verify`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 4. Validación entre campos en el DTO (primero el test)
- **Tests primero:**
  - En `IncidentCreateRequestValidationTest`:
    - `validate_gpsWithoutOrNegativeAccuracy_violation` (criterio 3).
    - `validate_mapOrManualWithAccuracy_violation` (criterio 4).
    - `validate_withoutLocationSource_violationOnLocationSource` (criterio 5, ausente).
    - `validate_consistentAccuracy_noViolations`.
  - En `IncidentControllerTest`:
    - `create_withInconsistentAccuracy_returns400WithoutCallingService` (criterios 3 y 4).
    - `create_withMissingOrUnknownLocationSource_returns400WithoutCallingService` (criterio 5: ausente y `"locationSource": "SATELLITE"`).
- **Ficheros:** `web/IncidentCreateRequest`: `@AssertTrue @JsonIgnore boolean isAccuracyConsistentWithLocationSource()`. Devuelve `locationSource == null || locationSource.accepts(accuracyMeters)`, porque el `null` ya lo marca `@NotNull`. `@JsonIgnore` evita que Jackson o springdoc lo traten como un campo del contrato.
- **Verificar:** `./mvnw -Dtest='IncidentCreateRequestValidationTest,IncidentControllerTest' test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 5. Evento `IncidentCreated` (primero el test)
- **Test primero** en `IncidentServiceTest` (con `@Mock ApplicationEventPublisher`): `create_withValidCommand_publishesIncidentCreatedOnce`. Comprueba con un captor la latitud, la longitud y el `createdAt` de la entidad guardada.
- **Ficheros:**
  - Nuevo: `incidents/IncidentCreated.java`, record exacto de la spec.
  - `IncidentService`: inyecta `ApplicationEventPublisher` y, tras `save`, `publishEvent(new IncidentCreated(saved.getId(), saved.getLatitude(), saved.getLongitude(), saved.getCreatedAt()))`, dentro de la misma transacción `@Transactional`.
- **Verificar:** `./mvnw -Dtest=IncidentServiceTest test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 6. Integración de la API con PostgreSQL
- **Ficheros:** `IncidentApiIntegrationTest`. Usa el `DevCurrentUserService` real, con id 1.
  - `create_withGpsAndAccuracy_returnsReporterAndLocation` (criterio 1): `reporterId = 1`, `GPS`, `12.5` y `REPORTED`.
  - `create_withMapOrManualWithoutAccuracy_returnsNullAccuracy` (criterio 2).
  - `create_withInvalidRequest_persistsNothing`: amplía los casos con los criterios 3, 4 y 5 (GPS sin precisión, MAP con precisión, sin `locationSource` y valor desconocido).
  - `create_withAndWithoutCategory_returnsIt` (criterio 6).
  - `create_thenGetLocation_returnsSameIncident`: ya existe y compara en `STRICT`. Ahora cubre los campos nuevos del GET (criterio 9).
  - `schema_afterStartup_matchesSpecColumns`: añade `reporter_id` (`bigint`, NOT NULL), `location_source` (`character varying(10)`, NOT NULL) y `accuracy_meters` (`double precision`, NULL).
- **Verificar:** `./mvnw -Dtest=IncidentApiIntegrationTest test` (con Docker).
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 7. Integración del evento: commit frente a rollback
- **Test:** `incidents/IncidentCreatedEventIntegrationTest`, con `@SpringBootTest`, `@Import({TestcontainersConfiguration.class, RecordingListener.class})` y `@RecordApplicationEvents`.
  - `create_publishesExactlyOneIncidentCreated` (criterio 7): `events.stream(IncidentCreated.class)` da uno, con el id, la latitud, la longitud y el `createdAt` de la respuesta.
  - `create_whenTransactionRollsBack_afterCommitListenerGetsNothing` (criterio 8): un `TransactionTemplate` externo llama a `create` y después fuerza el rollback. El `RecordingListener` (`@TransactionalEventListener(AFTER_COMMIT)`, síncrono, solo para el test) no recibe nada. Como control positivo, `create_whenCommitted_afterCommitListenerGetsEvent`.
- **Ficheros:** solo el test. El listener va como clase anidada `@TestConfiguration`.
- **Verificar:** `./mvnw -Dtest=IncidentCreatedEventIntegrationTest test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 8. Documentación
- **Ficheros:**
  - `CHANGELOG.md` → `[Unreleased]`:
    - `### Added`: `reporterId`, `locationSource` y `accuracyMeters` al registrar; el evento `IncidentCreated`; y la fachada provisional `identity.CurrentUserService` (D-06).
    - `### Changed`: `POST /api/v1/incidents` exige `locationSource`; `IncidentResponse` gana 3 campos; y hay que recrear la BD con `docker compose down -v`.
  - `docs/specs/incidents/deuda-tecnica.md`:
    - D-01: el origen pasa a "spec 001, 002, 003".
    - Nueva **D-07**: `IncidentCreated` se publica sin registro de publicaciones (Spring Modulith); si un consumidor `AFTER_COMMIT` falla, el evento se pierde. Revisar cuando P1 añada Modulith (`spring-modulith-starter-jdbc`, ADR-0004).
    - Nueva **D-08**: `DevCurrentUserService` está activo en todos los perfiles, también fuera de desarrollo. Revisar con D-06.
- **Verificar:** revisar el diff. No toca `.agents/`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### Fase C
1. `./mvnw -B verify`.
2. `spec-verifier` (`opus`).
3. Corregir lo CRÍTICO, lo IMPORTANTE y lo MENOR de pocas líneas. Después, volver a ejecutar `verify`.
4. Spec → `estado: implementada`.
5. Informe final.

## Criterio → test

| # | Test(s) |
|---|---|
| 1 | `IncidentApiIntegrationTest.create_withGpsAndAccuracy_…`, `IncidentServiceTest.create_withValidCommand_savesIncidentWithCurrentUserAsReporter`, `IncidentTest.report_withGpsAndAccuracy_…` |
| 2 | `IncidentApiIntegrationTest.create_withMapOrManualWithoutAccuracy_…`, `IncidentTest.report_withMapAndNoAccuracy_…` |
| 3 | `LocationSourceTest`, `IncidentCreateRequestValidationTest.validate_gpsWithoutOrNegativeAccuracy_…`, `IncidentControllerTest.create_withInconsistentAccuracy_…`, `IncidentApiIntegrationTest.create_withInvalidRequest_persistsNothing`, `IncidentTest.report_withInconsistentAccuracy_…` |
| 4 | Los mismos que el 3, con los casos `MAP`/`MANUAL` con precisión |
| 5 | `IncidentCreateRequestValidationTest.validate_withoutLocationSource_…`, `IncidentControllerTest.create_withMissingOrUnknownLocationSource_…`, `IncidentApiIntegrationTest.create_withInvalidRequest_persistsNothing` |
| 6 | `IncidentApiIntegrationTest.create_withAndWithoutCategory_returnsIt` |
| 7 | `IncidentCreatedEventIntegrationTest.create_publishesExactlyOneIncidentCreated`, `IncidentServiceTest.create_withValidCommand_publishesIncidentCreatedOnce` |
| 8 | `IncidentCreatedEventIntegrationTest.create_whenTransactionRollsBack_…` (con su control positivo) |
| 9 | Los tests existentes de la 001 adaptados (validación, `201` + `Location`, GET `STRICT` y 404) |
| Datos | `IncidentApiIntegrationTest.schema_afterStartup_matchesSpecColumns` |

## ¿Qué haría fallar esto?

- **Los cuerpos inválidos antiguos sin `locationSource`** darían 400 por otro motivo y los tests pasarían en falso. Se evita poniendo `locationSource` en todos los cuerpos (paso 3).
- **Hibernate Validator no ejecuta el `@AssertTrue` del record:** lo detectan los tests de validación del paso 4, que deben estar en rojo antes de implementar.
- **springdoc publica `accuracyConsistentWithLocationSource` como campo del contrato:** se evita con `@JsonIgnore`. No hay un test de contrato OpenAPI todavía (llega con P1), así que se revisa a mano en la Fase C.
- **El evento se publica antes del `save`** (sin id): lo detecta el criterio 7, que compara el id.
- **Un listener `AFTER_COMMIT` recibe eventos de transacciones deshechas:** lo detecta el criterio 8.
- **BD local con filas antiguas:** las columnas nuevas no nulas fallan. Va el aviso de `docker compose down -v` en la PR y en el CHANGELOG.

## Decisiones menores (irán al informe)

1. **`Incident.report(command, reporterId, reportedAt)`** recibe el comando en vez de 8 parámetros sueltos, como el ejemplo de la skill.
2. **La regla vive solo en `LocationSource.accepts`:** el DTO la usa con `@AssertTrue` y el dominio con un guard que lanza `IllegalArgumentException`. Decidido contigo.
3. **`DevCurrentUserService` es package-private**, para que no forme parte de la API pública de `identity`. El valor por defecto va en `@Value`, sin tocar `application.yml`.
4. **El usuario actual se obtiene en la fachada**, no en el controlador: así sirve para cualquier llamador.
5. **El criterio 8 se prueba con un `TransactionTemplate` externo que hace rollback**, porque el evento se publica tras el `save`. Si fallara el propio `save`, no habría evento y el test pasaría sin probar nada.
6. **La integración de la API usa el `DevCurrentUserService` real** (para comprobar el cableado: `reporterId = 1`). Los unitarios lo simulan, como pide la spec.

## Pendiente para otros PR (no se toca)

- El ADR-0012, que la spec cita para el frontend web, no existe. Además, el índice de ADR describe la 0009 como "SPA … (PWA)", mientras que el ADR dice React Native.
- `testing/reference.md:104` usa `IncidentsService`.

## Preguntas abiertas

Ninguna. Las tres dudas (el nombre de la fachada de P1, cómo validar y el prompt cortado) ya están resueltas contigo.
