# Plan · incidents/001 · Migrar `Incident` al módulo `incidents` y alinearlo con ADR-0008

Spec: `docs/specs/incidents/001-migracion-modulo-incidents/spec.md` · Issue: #14 (`Refs #14`) · Rama: `refactor/incidents-module-migration`

## Contexto

`Incident*` sigue organizado por capas (`controller/`, `service/`, `repository/`, `dto/`, `model/`), pero ADR-0003 (módulos por dominio) ya es vigente. Además, el único endpoint incumple ADR-0008: usa `/api/incidents` sin `/v1`, no devuelve `Location`, no tiene `GET {id}`, usa `LocalDateTime` en vez de `Instant` y no valida rangos ni tamaños. Es la primera tarea de P2 y bloquea a P2, a P3 y al frontend. El resultado es un módulo `incidents/` con API pública en el paquete raíz y `web/` y `domain/` internos, y los 9 criterios de la spec cubiertos por tests.

Este plan parte de tu borrador (`plan.md`) y lo corrige contra el código real y lo que encontraron los 3 Explore. Los cambios están al final, en "Cambios respecto al borrador".

## Hechos comprobados

- **Código actual:** 7 clases en `com.urbanpulse.backend.{model,repository,service,controller,dto}`. `config/`, `security/` y `exception/` solo tienen `.gitkeep`. No hay ningún `@RestControllerAdvice`, filtro ni seguridad que dependa de rutas.
- **Tests:** solo existen `BackendApplicationTest` (smoke test con Testcontainers) y `TestcontainersConfiguration`, que se reutiliza con `@Import`.
- **`pom.xml`:** Boot 4.0.5. Surefire y Failsafe no están configurados, así que los tests se llaman `*Test`. **No está `spring-boot-starter-webmvc-test`.**
- **APIs de Boot 4.0.5, comprobadas en los jars de `~/.m2`:**

  | API | Estado | Evidencia |
  |---|---|---|
  | `@WebMvcTest` / `@AutoConfigureMockMvc` → `org.springframework.boot.webmvc.test.autoconfigure` | **Verificado en el jar 4.0.3**. El jar 4.0.5 no está descargado, pero el BOM 4.0.5 gestiona `spring-boot-webmvc-test:4.0.5` | El paquete antiguo `...test.autoconfigure.web.servlet` ya no existe en 4.0.5 |
  | `spring-boot-starter-webmvc-test` | Verificado en el BOM 4.0.5. **No está en el classpath** | Hay que añadirlo (paso 1) |
  | `@MockitoBean` → `org.springframework.test.context.bean.override.mockito` | Verificado (`spring-test` 7.0.6) | `@MockBean` ya no existe |
  | Jackson 3 (`tools.jackson` 3.1.0) en MVC; `WRITE_DATES_AS_TIMESTAMPS = false` por defecto | Verificado (bytecode de `DateTimeFeature` y de la autoconfiguración de Boot) | Que `Instant` salga como `...Z` se deduce de eso; lo comprueba el criterio 1 |
  | `ServletUriComponentsBuilder` (spring-webmvc 7.0.6), `ResponseEntity.created(URI)` | Verificado | — |
  | Bean Validation 3.1.1 + Hibernate Validator 9.0.1 | Verificado | — |
  | Hibernate 7.2.7 | Verificado | **NO VERIFICADO:** `Instant` → `timestamp with time zone`. Lo comprueba un test del paso 7 |

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y en verde. Comandos de Windows: `mvnw.cmd`.

### 0. Línea base (yo)
- Ejecutar `mvnw.cmd -B verify` antes de tocar nada, para saber de qué estado partimos.
- Guardar este plan en `docs/specs/incidents/001-migracion-modulo-incidents/plan.md` (sustituye tu borrador) y cambiar la spec a `estado: aprobada`.
- **Lo ejecuta:** yo.
- [x] Hecho (línea base: `verify` en verde, 1 test)

### 1. Dependencia de test para MockMvc
- **Ficheros:** `pom.xml`. Añadir `org.springframework.boot:spring-boot-starter-webmvc-test` con `<scope>test</scope>` y sin versión. Es terreno de P1, así que irá declarado en la PR (la spec, en "Impacto", ya lo dice).
- **Lo demuestra:** `mvnw.cmd -B -q dependency:tree -Dincludes=org.springframework.boot:spring-boot-webmvc-test` lo muestra en 4.0.5, y `mvnw.cmd -B -q test-compile` compila.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 2. Mover las clases sin cambiar su comportamiento ⏸
- **Ficheros:** con `git mv`:
  - `model/Incident.java`, `repository/IncidentRepository.java` → `incidents/domain/`
  - `model/IncidentStatus.java`, `service/IncidentService.java`, `dto/IncidentResponse.java` → `incidents/`
  - `controller/IncidentController.java`, `dto/IncidentCreateRequest.java` → `incidents/web/`
- Corregir `package` e `import`, y borrar los `.gitkeep` y las carpetas `controller/`, `service/`, `repository/`, `dto/` y `model/`. **No se tocan** `config/`, `security/` ni `exception/`.
- **Lo demuestra:** `BackendApplicationTest` (criterio 9) y `git grep -n "backend\.\(model\|dto\|service\|repository\|controller\)" src` sin resultados.
- **Verificar:** `mvnw.cmd -B verify`.
- **⏸ PAUSA:** te aviso para que hagas el commit del movimiento.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 3. Entidad: fábrica, sin setters, `Instant` (primero el test)
- **Test primero:** `incidents/domain/IncidentTest` (unitario, sin Spring), criterio 8:
  - `report_withValidData_setsReportedStatusAndTimestamps`: `createdAt == updatedAt == instante pasado`.
  - `report_truncatesTimestampsToMicroseconds`.
  - `publicMethods_inspectedByReflection_includeNoMutators`: por reflexión, ningún método público `set*` y ninguno que reciba un `IncidentStatus`.
- **Ficheros:**
  - `incidents/domain/Incident.java`:
    - Quitar `@Setter`. El constructor sin argumentos pasa a `protected` (lo exige JPA).
    - `public static Incident report(title, description, category, latitude, longitude, Instant reportedAt)` deja `REPORTED`, y `createdAt = updatedAt = reportedAt` truncado a microsegundos.
    - `Instant` en las fechas. Columnas: `title` 200 no nulo, `description` 5000, `category` 100.
    - Se quitan `@PrePersist` y `@PreUpdate`.
  - Para que siga compilando:
    - `IncidentService.create` usa `Incident.report(..., Instant.now())`.
    - `IncidentResponse` pasa a `Instant createdAt, updatedAt`.
- **Verificar:** `mvnw.cmd -Dtest=IncidentTest test` y `mvnw.cmd -B -q test-compile`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 4. Validación de la petición (primero el test)
- **Test primero:** `incidents/web/IncidentCreateRequestValidationTest` (unitario, con el `Validator` de Jakarta), criterios 4, 5 y 6:
  - Latitud o longitud nulas, o justo fuera de rango (±90.0001, ±180.0001): inválidas.
  - Los cuatro límites (±90, ±180): válidos.
  - `title` vacío o de 201 caracteres, `description` de 5001 y `category` de 101: inválidos. Los valores de 200, 5000 y 100 son válidos.
- **Ficheros:** `incidents/web/IncidentCreateRequest.java`, exactamente como en el contrato de la spec.
- **Verificar:** `mvnw.cmd -Dtest=IncidentCreateRequestValidationTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 5. Servicio: transacciones, `findById` y excepción (primero el test)
- **Test primero:** `incidents/IncidentServiceTest` (unitario; el repositorio, simulado con Mockito sin Spring):
  - `findById_withUnknownId_throwsIncidentNotFound`: comprueba `code() == "INCIDENT_NOT_FOUND"` (criterio 3).
  - `findById_withExistingId_returnsResponse`.
  - `create_withValidRequest_savesReportedIncident`.
- **Ficheros:**
  - `incidents/IncidentNotFoundException.java`: `RuntimeException` con `code()` y un mensaje con el id. Lleva un `@ResponseStatus(NOT_FOUND)` provisional, con un comentario: "se retira cuando llegue el handler de P1" (supuesto 2).
  - `incidents/IncidentService.java`: `@Transactional` en `create` y `@Transactional(readOnly = true)` en `findById`.
- **Verificar:** `mvnw.cmd -Dtest=IncidentServiceTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 6. Controlador: `/api/v1`, `201` + `Location` y `GET`
- **Test:** `incidents/web/IncidentControllerTest`, con `@WebMvcTest(IncidentController.class)` y `@MockitoBean IncidentService`:
  - `create_withValidRequest_returns201WithLocation` (criterio 1).
  - `findById_withUnknownId_returns404` (criterio 3).
  - `create_withInvalidCoordinates_returns400WithoutCallingService` y `create_withInvalidTexts_returns400WithoutCallingService` (criterios 4 y 5).
  - `create_onLegacyPath_returns404` (criterio 7).
- **Ficheros:** `incidents/web/IncidentController.java`:
  - `@RequestMapping("/api/v1/incidents")`.
  - `POST` devuelve `ResponseEntity.created(fromCurrentRequest().path("/{id}").buildAndExpand(id).toUri())`.
  - `GET /{id}` llama a `findById`.
- **Verificar:** `mvnw.cmd -Dtest=IncidentControllerTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 7. Integración de punta a punta
- **Test:** `incidents/IncidentApiIntegrationTest`, con `@SpringBootTest`, `@AutoConfigureMockMvc` e `@Import(TestcontainersConfiguration.class)`:
  - `create_thenGetLocation_returnsSameIncident` (criterios 1 y 2): `createdAt` termina en `Z` y el GET devuelve el mismo JSON.
  - `create_withInvalidRequest_persistsNothing` (criterios 4 y 5): `repository.count()` es el mismo antes y después.
  - `schema_afterStartup_matchesSpecColumns`: consulta `information_schema.columns` con `JdbcTemplate` para comprobar `varchar(200/5000/100)` y `timestamp with time zone`. Cubre la tabla "Datos" de la spec y el supuesto 5.
- **Ficheros:** solo el test.
- **Verificar:** `mvnw.cmd -Dtest=IncidentApiIntegrationTest test` (con Docker arrancado).
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 8. Documentación
- **Ficheros:**
  - `AGENTS.md`:
    - L18: quitar "El código de `Incident` sigue en capas…".
    - L70: sustituir el bullet por "Ningún bloque reorganiza código ajeno".
  - `README.md`:
    - L9: "estructura por capas" → módulos ADR-0003.
    - L33-47: árbol de `incidents/` (raíz, `web/` y `domain/`), con `config/`, `security/` y `exception/` como pendientes de P1.
  - `.agents/skills/backend-module/SKILL.md` L23: quitar que `Incident` sigue en capas. Después, ejecutar `sync-claude.ps1`.
  - `CHANGELOG.md` → `[Unreleased]` → `Changed`: rutas en `/api/v1/incidents` con `201` + `Location` y `GET {id}`, módulo `incidents`, fechas en UTC, validación, y aviso de `docker compose down -v`.
- **Verificar:**
  - `git grep -nE "sigue (hoy )?en capas|Estructura por capas" -- AGENTS.md README.md .agents` sin resultados.
  - `diff -r .agents/skills .claude/skills`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### Fase C
1. `mvnw.cmd -B verify` completo.
2. Subagente `spec-verifier` (`opus`).
3. Corregir lo CRÍTICO y lo IMPORTANTE, y volver a ejecutar `verify`.
4. Spec → `estado: implementada`.
5. Informe final.

## Criterio → test

| Criterio | Test(s) |
|---|---|
| 1 · 201 + `Location` + `REPORTED` + `createdAt…Z` | `IncidentControllerTest.create_withValidRequest_returns201WithLocation`, `IncidentApiIntegrationTest.create_thenGetLocation_returnsSameIncident` |
| 2 · GET a `Location` → 200 con los mismos datos | `IncidentApiIntegrationTest.create_thenGetLocation_returnsSameIncident` |
| 3 · id inexistente → 404 y `INCIDENT_NOT_FOUND` | `IncidentServiceTest.findById_withUnknownId_throwsIncidentNotFound`, `IncidentControllerTest.findById_withUnknownId_returns404` |
| 4 · coordenadas fuera de rango o nulas | `IncidentCreateRequestValidationTest`, `IncidentControllerTest.create_withInvalidCoordinates_…`, `IncidentApiIntegrationTest.create_withInvalidRequest_persistsNothing` |
| 5 · textos vacíos o largos | `IncidentCreateRequestValidationTest`, `IncidentControllerTest.create_withInvalidTexts_…`, `IncidentApiIntegrationTest.create_withInvalidRequest_persistsNothing` |
| 6 · límites inclusivos | `IncidentCreateRequestValidationTest` (los cuatro límites) |
| 7 · `POST /api/incidents` → 404 | `IncidentControllerTest.create_onLegacyPath_returns404` |
| 8 · fábrica, `REPORTED`, fechas, sin mutadores | `IncidentTest` (3 tests) |
| 9 · arranque con Testcontainers | `BackendApplicationTest` |
| Datos / supuesto 5 | `IncidentApiIntegrationTest.schema_afterStartup_matchesSpecColumns` |

## ¿Qué haría fallar esto?

- **Precisión de `Instant`:** Java da nanosegundos y PostgreSQL guarda microsegundos. El POST respondería con nanosegundos y el GET con microsegundos, y fallaría el criterio 2. → La fábrica trunca a microsegundos; lo detectan `report_truncatesTimestampsToMicroseconds` y el criterio 2.
- **`Instant` serializado como número:** → lo detecta el criterio 1 (`…Z`) en la integración.
- **`Instant` mapeado a `timestamp` sin zona** (no verificado en el jar): → lo detecta `schema_afterStartup_matchesSpecColumns`.
- **Falta el jar 4.0.5 de `webmvc-test`** (no está en `~/.m2`): → lo detecta el paso 1. Maven lo descargará, porque el BOM lo gestiona.
- **Queda un `import` antiguo o una carpeta suelta:** → lo detectan la compilación y el `git grep` del paso 2.
- **BD local con columnas antiguas:** `ddl-auto: update` no las altera y el CI no lo ve. → Aviso de `docker compose down -v` en la PR y en el CHANGELOG.

## Decisiones menores (irán al informe)

1. **Origen del tiempo:**
   - **Decisión:** la fábrica recibe el `Instant`, y el servicio pasa `Instant.now()`.
   - **Motivo:** la skill `testing` pide un `Clock` inyectable, pero no hay ningún bean `Clock`, y crearlo sería configuración global (de P1/`shared`). Así, la lógica de la entidad es determinista y se prueba sin reloj.
   - **Después:** cuando P1 añada un `Clock`, el servicio lo usará.
2. **`@PrePersist` y `@PreUpdate` se eliminan:** la fábrica fija las fechas, y en esta spec no hay ninguna operación de actualización (código muerto). `changeStatus` (spec 002) actualizará `updatedAt` de forma explícita.
3. **`IncidentNotFoundException.code()`** en vez de `getCode()`, para alinearlo con el `DomainException` de ejemplo de P1 (`backend-module/references/examples.md`).
4. **404 provisional** con `@ResponseStatus` en la excepción: es una sola anotación que retirar cuando llegue el handler de P1.
5. **`IncidentCreateRequest` sin los mensajes en español actuales**, para seguir el contrato de la spec al pie de la letra. Los mensajes de error los definirá el handler de P1 (`errors[]`).
6. **`IncidentService.create(IncidentCreateRequest)`:** la fachada pública recibe un tipo de `web/`. Es lo que fija la spec (supuesto 6). Hoy solo lo llama el controlador del propio módulo, así que Modulith no lo marcará; si otro módulo necesitara crear incidencias, se movería el DTO a la raíz en otra spec.
7. **Toco también `.agents/skills/backend-module/SKILL.md:23`**, aunque la spec no lo nombra: contiene la misma afirmación obsoleta que AGENTS.md, y dejarla haría que las IAs siguieran creyendo que `Incident` está en capas.

## Cambios respecto al borrador

- **Paso 3:** junta entidad + `IncidentResponse` (`Instant`) + `create` con la fábrica. En el borrador, el paso 3 dejaba el proyecto sin compilar: el servicio seguía usando los setters.
- **Paso 3:** la fábrica fija y trunca las fechas, en vez de "invocar el callback de alta" por reflexión.
- **Paso 7:** añade `schema_afterStartup_matchesSpecColumns`, porque el supuesto 5 de la spec dice que "se comprueba con los tests de integración" y el borrador no lo hacía.
- **Paso 8:** añade la línea 9 de `README.md` y `backend-module/SKILL.md`.
- **Todos los pasos:** primero el test en el dominio (pasos 3–5), nombres `metodo_condicion_resultado` y quién ejecuta cada uno.

## Pendiente para otros PR (no se toca)

- `docs/architecture/adrs/README.md:23` dice que 0003, 0005 y 0007 "contradicen 0001… mientras no se acepten, manda 0001", pero 0003 y 0005 ya son `accepted`. Las filas 0009 y 0001 del índice también están desactualizadas.
- La spec cita un ADR-0012 que todavía no existe (lo está preparando un compañero).

## Preguntas abiertas

Ninguna que bloquee. Las decisiones 1, 2 y 6 son las más discutibles: si no estás de acuerdo con alguna, dímelo al aprobar.
