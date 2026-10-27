# Plan · incidents/004 · Consulta de una incidencia y listado de mis incidencias

Spec: [spec.md](spec.md) · Issue: **#19** (`Closes #19`) · Rama: `feature/incidents-my-incidents` (parte de la del PR #49)

## Contexto

El ciudadano no puede listar sus incidencias, y hoy cualquiera puede ver el detalle de cualquiera (RF06). Esta spec añade cuatro cosas:
- El listado `GET /api/v1/incidents?reporter=me`, paginado por cursor `(createdAt, id)`.
- La comprobación de propiedad en el detalle (404 si la incidencia es de otro), sin tocar `IncidentService.findById`, que usan otros módulos.
- La paginación reutilizable en un paquete `shared`.
- El índice que necesita esa paginación.

Además, recoge en el ADR-0012 la decisión de que el frontend es web (React + Leaflet) y alinea los documentos que aún dicen React Native.

## Hechos comprobados

- **Código:**
  - `IncidentService(repository, currentUserService, eventPublisher)` tiene `create`, `findById`, `changeStatus` y un `toResponse` privado.
  - El controlador tiene `POST` y `GET /{id}` (que hoy llama a `findById`). `IncidentRepository` es un `JpaRepository` sin métodos propios.
  - No existe `shared`, no hay logging en `src/main` y no hay ningún índice salvo la PK.
  - Las migraciones son `V202610250357…` y `V202610251137…`.
- **Nadie tiene `CursorPage` en ninguna rama** (ni P3). Solo existe en `backend-module/references/examples.md` (sección 5), con el mismo diseño de la spec: `pageSize + 1` y token Base64URL de `"<createdAt ISO>|<id>"`. El token de ejemplo de la spec decodifica exactamente a `2026-10-24T18:11:00Z|37`.
- **Llamadas a `findById` de la fachada:** el controlador (pasará a `findForCurrentUser`) y varios tests. Hay que cambiar los stubs de `IncidentControllerTest`.
- **APIs (jars de `~/.m2`; Spring Data 4.0.4, Spring 7.0.6):**
  - **Verificado:**
    - `Limit.of(int)`, aceptado como parámetro especial de los métodos de repositorio.
    - `@Query`, `@Param` y `JdbcTemplate.queryForObject(String, Class, Object...)`.
    - SLF4J 2.0.17 + Logback, y `OutputCaptureExtension`/`CapturedOutput` (spring-boot-test 4.0.5).
    - Los manejadores de `HandlerMethodValidationException` y `MissingServletRequestParameterException` en `DefaultHandlerExceptionResolver`.
  - **NO VERIFICADO** (lo prueban los tests):
    - `@Query` JPQL con un parámetro `Limit`: hay indicios en `ParameterBinder` (`setMaxResults`).
    - Que `@Min`/`@Max`/`@Pattern` sobre `@RequestParam` den 400 (`HandlerMethodValidationException` también puede dar 500).
    - El texto exacto de `pg_get_indexdef`.
- **Alineación con React Native** (sin contar `.claude/`, que se regenera, ni `docs/specs/`):
  - `AGENTS.md`: L10, L19, L31, L58 y L111.
  - `.agents/`: `README.md:18`, `GUIA.md` L44–48 y L59, `CATALOG.md` L50–51, `frontend-feature/SKILL.md` (entero), `testing/SKILL.md` L21 y L41, y `testing/reference.md` L171–189.
  - El índice de ADR: la fila de 0009 dice "SPA (PWA)" y no hay fila de 0012.
  - `workspace.dsl`: L9, L36 y L172–174.
  - `CHANGELOG.md:31`, que cita "ADR-0009" para los mapas.
  - **El ADR-0011 también dice React Native; decidido contigo: no se toca** (ver desviaciones).
- **`frontend/package.json`** no tiene script `test` (solo `dev`, `build`, `lint` y `preview`), y el CI ejecuta el lint y el build.
- **Efecto secundario a limpiar:** el Explore C dejó un fichero suyo fuera del repo, `C:\Users\ferna\AppData\Local\Temp\claude\jpa_classes.txt`. Lo borro en el paso 0.

## Pasos

Uno a uno y en orden; cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`.

### 0. Preparación (yo)
- Ejecutar `./mvnw -B verify` como línea base (178 tests esperados).
- Guardar el plan en `docs/specs/incidents/004-consulta-mis-incidencias/plan.md`.
- Spec → `estado: aprobada`.
- Borrar `jpa_classes.txt` (fuera del repo).
- [x] Hecho (línea base: 178 tests en verde)

### 1. `shared`: cursor y página (primero el test)
- **Tests primero** (unitarios, sin Spring), en `src/test/java/com/urbanpulse/backend/shared/`:
  - `PageCursorTest`:
    - `encode_thenDecode_returnsSameCursor`.
    - `decode_specExampleToken_returnsCreatedAtAndId`, con el token de la spec.
    - `decode_invalidToken_throwsInvalidPageToken`, parametrizado: no Base64, sin `|`, fecha no válida, id no numérico y vacío.
  - `CursorPageTest`:
    - `of_withMoreThanPageSize_returnsPageSizeItemsAndTokenOfLastItem`.
    - `of_withPageSizeOrFewer_returnsAllWithoutToken`.
    - `of_withNoRows_returnsEmptyWithoutToken`.
- **Ficheros** (paquete raíz `com.urbanpulse.backend.shared`, sin ninguna dependencia de módulos de dominio):
  - `PageCursor.java`:
    - `record PageCursor(Instant createdAt, Long id)` con `String encode()` (Base64 URL-safe sin relleno de `createdAt + "|" + id`) y `static PageCursor decode(String token)`.
    - Si el token no se puede decodificar, lanza `PageCursor.InvalidPageTokenException`, una clase anidada para que `shared` tenga solo lo que fija la spec. Lleva `code() = "INVALID_PAGE_TOKEN"` y el `@ResponseStatus(BAD_REQUEST)` provisional, con el comentario de siempre (D-01).
  - `CursorPage.java`: `record CursorPage<T>(List<T> items, String nextPageToken)` con `static <E, T> CursorPage<T> of(List<E> fetched, int pageSize, Function<E, PageCursor> cursorOf, Function<E, T> toItem)`. Es el criterio de página siguiente (`fetched.size() > pageSize`) en un solo sitio, reutilizable por P3.
- **Verificar:** `./mvnw -Dtest='PageCursorTest,CursorPageTest' test` y `./mvnw -Dtest=ModularityTests test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 2. Migración del índice
- **Test primero** en `DatabaseMigrationTest`: `reporterCreatedIndex_afterMigrations_coversListingOrder`. `pg_get_indexdef` de `incidents_reporter_created_idx` contiene `(reporter_id, created_at DESC, id DESC)`.
- **Nuevo:** `src/main/resources/db/migration/V<yyyyMMddHHmm>__incidents_add_reporter_created_index.sql`, con la fecha y hora del momento:
  ```sql
  -- Listado de mis incidencias (spec incidents/004): filtra por reporter_id y pagina por (created_at, id) descendente.
  create index incidents_reporter_created_idx on incidents (reporter_id, created_at desc, id desc);
  ```
- **Verificar:** `./mvnw -Dtest=DatabaseMigrationTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 3. `incidents`: repositorio, resumen y fachada (primero el test)
- **Tests primero** en `IncidentServiceTest` (con Mockito; `@ExtendWith(OutputCaptureExtension.class)` para el log):
  - `findForCurrentUser_withOwnIncident_returnsResponse`.
  - `findForCurrentUser_withOtherUsersIncident_throwsNotFoundAndLogsDenial`: comprueba la excepción y que el log contiene el id de la incidencia y el del usuario.
  - `findForCurrentUser_withUnknownId_throwsNotFound`.
  - `findById_withOtherUsersIncident_returnsIt` (criterio 8; `findById` no se toca).
  - `findMine_withoutToken_queriesFirstPageWithPageSizePlusOne`.
  - `findMine_withToken_queriesRowsAfterCursor`.
  - `findMine_withInvalidToken_throwsInvalidPageToken`.
- **Ficheros:**
  - `domain/IncidentRepository.java`:
    - `List<Incident> findByReporterIdOrderByCreatedAtDescIdDesc(Long reporterId, Limit limit)`.
    - `@Query` JPQL `findByReporterIdAfter(reporterId, createdAt, id, Limit)`, con `i.createdAt < :createdAt or (i.createdAt = :createdAt and i.id < :id)` y `order by i.createdAt desc, i.id desc`.
    - Son dos métodos y no uno con parámetros nulos, porque PostgreSQL no infiere el tipo de un parámetro nulo.
  - Nuevo `IncidentSummary.java` (raíz), exacto de la spec.
  - `IncidentService.java`:
    - `findForCurrentUser(Long id)`: si no existe o `reporterId` ≠ usuario actual, lanza `IncidentNotFoundException(id)`, la misma excepción y el mismo mensaje en los dos casos. Si es ajena, deja antes un `log.warn("Acceso denegado a la incidencia {} para el usuario {}", id, userId)`.
    - `findMine(int pageSize, String pageToken)`: `Limit.of(pageSize + 1)`, el método de repositorio que toque, y `CursorPage.of(...)` con un `toSummary` privado.
    - Las dos van con `@Transactional(readOnly = true)`. `findById` no cambia.
- **Verificar:** `./mvnw -Dtest=IncidentServiceTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 4. `incidents`: controlador
- **Tests** en `IncidentControllerTest`:
  - Los stubs de `findById` pasan a `findForCurrentUser`, porque el controlador cambia de método. Las aserciones no se tocan.
  - `findMine_withDefaults_returns200WithPage` (el servicio recibe `pageSize = 20`).
  - `findMine_withInvalidParams_returns400WithoutCallingService`, parametrizado: `pageSize=0`, `pageSize=101`, `reporter=other` y sin `reporter`.
  - `findMine_withInvalidToken_returns400` (el servicio lanza `InvalidPageTokenException`).
- **Ficheros:** `web/IncidentController.java`:
  - `@GetMapping public CursorPage<IncidentSummary> findMine(@RequestParam @Pattern(regexp = "me") String reporter, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize, @RequestParam(required = false) String pageToken)`. `reporter` solo se valida; lleva un comentario.
  - `GET /{id}` llama a `findForCurrentUser`.
- **Verificar:** `./mvnw -Dtest=IncidentControllerTest test`. Si `@Pattern`/`@Min` no dan 400, paro y te lo cuento: no se añaden manejadores.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 5. Integración del listado y la propiedad
- **Test:** nuevo `incidents/IncidentListIntegrationTest`, con `@SpringBootTest`, `@AutoConfigureMockMvc`, `@Import(TestcontainersConfiguration.class)` y `@MockitoBean CurrentUserService` para simular usuarios distintos (supuesto 5). Cada test usa sus propios ids de usuario, para no depender de los datos de otro test.
  - `findMine_with25Incidents_returnsNewest20AndThenRemaining5` (criterios 1 y 2): 20, ordenadas por `createdAt` descendente y con token; después, 5 sin repetir y con token `null`.
  - `findMine_withSameCreatedAt_pagesBothByIdDesc` (criterio 3): dos filas con el mismo `created_at`, insertadas con `JdbcTemplate`, y `pageSize = 1`.
  - `findMine_neverIncludesOtherUsersIncidents` (criterio 4).
  - `findMine_withNoIncidents_returnsEmptyPage` (criterio 6).
  - `findById_ownOtherAndMissing_return200And404WithSameBody` (criterio 7).
  - `findMine_withUndecodableToken_returns400` (criterio 5 de punta a punta).
- **Verificar:** `./mvnw -Dtest=IncidentListIntegrationTest test` (con Docker).
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho (añadido findMine_withSmallPageSize_walksFullFollowingPagesWithoutGapsOrRepeats: prueba que @Query + Limit limita)

### 6. ADR-0012 y alineación de documentos
- **ADR-0012** (`proposed`, se puede completar): el título pasa a `# ADR-0012: …`, como los demás. El resto no cambia.
- **ADR-0009:** solo `status: superseded by 0012`. **ADR-0011: no se toca** (decidido contigo).
- **Índice** (`docs/architecture/adrs/README.md`):
  - La fila de 0009 pasa a "Cliente móvil React Native | superseded by 0012" (hoy dice "SPA (PWA)").
  - Nueva fila de 0012: "Cliente web React + TS mobile-first con Leaflet; sustituye a 0009 y a la parte de cliente de 0011 | proposed | Frontend".
- **`AGENTS.md`:**
  - Stack (React + TypeScript + Vite + Leaflet en `frontend/`, ADR-0012).
  - Mapa del repositorio (`frontend/` existe).
  - Comandos: `npm ci && npm run lint && npm run build`, lo que ejecuta el CI. `npm test` queda pendiente: Vitest aún sin configurar.
  - Decisiones: 0009 → sustituida por 0012. 0012 va a "En propuesta" y se sigue ya como convención.
  - Tests del frontend: Vitest + Testing Library + MSW.
- **`.agents/`:**
  - `README.md:18` y `GUIA.md` (L44–48 y L59).
  - `CATALOG.md` L50–51: quitar la referencia a React Native.
  - `frontend-feature/SKILL.md`: reescritura según el ADR-0012 (web mobile-first, `react-leaflet` + OSM, `navigator.geolocation` + `accuracyMeters`, `<input type="file">`, `openapi-typescript`, proxy de Vite, Vitest + Testing Library + MSW). Lo que el ADR no fija sigue como `[PENDIENTE]`.
  - `testing/SKILL.md` L21 y L41.
  - `testing/reference.md` L171–189: el ejemplo pasa a Vitest + Testing Library + MSW.
  - Después, `sync-claude.ps1`.
- **`workspace.dsl`:** L9 (comentario), L36 (`container "Aplicación web" … "React + TypeScript (Vite, Leaflet)"`) y el estilo `App` con `shape WebBrowser`.
- **Verificar:** `grep -rni "react native\|react-native\|RNTL\|jest" AGENTS.md .agents docs/architecture --include=*` solo devuelve ADR-0009, ADR-0011 y la mención histórica del 0012. Además, `diff -r .agents/skills .claude/skills` y una revisión del diff.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 7. Deuda técnica y CHANGELOG
- **`deuda-tecnica.md`:**
  - Nueva columna "Se resuelve con": D-01 → #40; D-04 → #43 y #22; D-06 y D-08 → #22 y #41; el resto "—".
  - D-01 añade la spec 004 a su origen (la nueva excepción del token).
  - Nueva **D-10:** sin roles, el personal recibe 404 en incidencias ajenas por la API de P2. Revisar cuando P1 implemente los roles (#42). Se resuelve con #42.
- **`CHANGELOG.md` → `[Unreleased]`:**
  - `Added`: el listado `?reporter=me` (cursor, `pageSize` 1–100 con 20 por defecto, índice), la paginación reutilizable en `shared` y el ADR-0012 en propuesta.
  - `Changed`: `GET /{id}` da 404 si la incidencia es de otro (`findById` no cambia para otros módulos), y la documentación del frontend queda alineada con el ADR-0012 (0009 → `superseded by 0012`).
  - Corregir L31: "de acuerdo con el ADR-0012".
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### Fase C
1. `./mvnw -B verify` en verde, con `ModularityTests` y `DatabaseMigrationTest`.
2. `spec-verifier` (`opus`).
3. Corregir lo CRÍTICO y lo IMPORTANTE, y lo MENOR de pocas líneas. Después, volver a ejecutar `verify`.
4. Spec → `estado: implementada`.
5. Informe final.

## Criterio → test

| # | Test(s) |
|---|---|
| 1, 2 | `IncidentListIntegrationTest.findMine_with25Incidents_…`, `CursorPageTest.of_withMoreThanPageSize_…`, `IncidentControllerTest.findMine_withDefaults_…` |
| 3 | `IncidentListIntegrationTest.findMine_withSameCreatedAt_pagesBothByIdDesc` |
| 4 | `IncidentListIntegrationTest.findMine_neverIncludesOtherUsersIncidents` |
| 5 | `IncidentControllerTest.findMine_withInvalidParams_…` y `…_withInvalidToken_returns400`, `PageCursorTest.decode_invalidToken_…`, `IncidentListIntegrationTest.findMine_withUndecodableToken_returns400` |
| 6 | `IncidentListIntegrationTest.findMine_withNoIncidents_…`, `CursorPageTest.of_withNoRows_…` |
| 7 | `IncidentListIntegrationTest.findById_ownOtherAndMissing_…`, `IncidentServiceTest.findForCurrentUser_*` (con el log) |
| 8 | `IncidentServiceTest.findById_withOtherUsersIncident_returnsIt`, y los tests existentes de `findById` |
| 9 | `DatabaseMigrationTest.reporterCreatedIndex_afterMigrations_coversListingOrder` |
| 10 | Revisión de documentos en el paso 6 y en `spec-verifier`. **Desviación:** el ADR-0011 sigue mencionando React Native (decidido contigo) |

## ¿Qué haría fallar esto?

- **Desempate incompleto** (solo `createdAt`): se repetiría o saltaría una fila. Lo detecta el criterio 3.
- **`@Query` + `Limit` sin aplicar el límite** (NO VERIFICADO): devolvería todas las filas y no habría token. Lo detectan los criterios 1 y 2.
- **La validación de parámetros da 500** en vez de 400 (`HandlerMethodValidationException`): lo detecta el test del controlador del paso 4. Paro y pregunto.
- **El detalle ajeno distingue entre "no existe" y "es de otro"** (en el código o en el cuerpo): lo detecta el criterio 7, que compara los cuerpos.
- **`shared` depende de `incidents`:** `ModularityTests` falla.
- **Se cambia `findById` por error:** lo detecta el criterio 8.
- **`.claude/` desincronizado:** lo detecta el CI. Hay que ejecutar el sync.

## Decisiones menores (irán al informe)

1. **El nombre del códec es `PageCursor`**, con `encode`/`decode` y la excepción anidada `InvalidPageTokenException` (`code()` y `@ResponseStatus` provisional, D-01). Así `shared` tiene solo `CursorPage` y el códec.
2. **`CursorPage.of(fetched, pageSize, cursorOf, toItem)`:** el criterio de página siguiente vive en `shared`, para que P3 no lo repita.
3. **Dos métodos de repositorio** (primera página y siguientes), con `Limit`, en vez de uno con parámetros nulos.
4. **El log de acceso denegado** es un `warn` en `IncidentService` con los ids. Es el primer logger del proyecto.
5. **La validación de `reporter`/`pageSize` va en el controlador**, como entrada web. El servicio confía en ella: solo la llama el controlador.
6. **El índice se llama `incidents_reporter_created_idx`.**
7. **`IncidentListIntegrationTest` es una clase nueva** (simula `CurrentUserService`, así que tiene su propio contexto).

## Desviaciones

- **El ADR-0011 sigue mencionando React Native, Jest y RNTL como decisión del cliente** (decidido contigo: no se toca). El criterio 10 queda cubierto solo por el ADR-0012 ("sustituye a la mención de Jest de ADR-0011") y por la fila del índice. Va en las notas de la PR.
- **La spec pide `superseded by 0012` aunque el 0012 está en `proposed`.** Se hace así porque la spec lo fija, pero va en las notas de la PR.

## Pendiente para otros PR (no se toca)

- `docs/architecture/workspace.json` (generado) ya no coincide con el DSL. Se regenera con Structurizr.
- Los párrafos antiguos del índice de ADR ("Pendiente de decidir…" sobre 0003/0005/0007) y la spec `identity/001` L61.
- `frontend/` no tiene script `test` ni Vitest: llega con la primera spec del frontend.

## Preguntas abiertas

Ninguna: la duda seria (el ADR-0011) está resuelta contigo.
