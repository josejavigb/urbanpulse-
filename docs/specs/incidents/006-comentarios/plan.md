# Plan · incidents/006 · Comentarios de una incidencia

Spec: [spec.md](spec.md) · Issue: **#21** (`Closes #21`) · Rama: `feature/incidents-comments` (sobre #53 → #50 → #49)

## Contexto

RF13: el ciudadano necesita **responder cuando un operador le solicita información**. `lifecycle/001` (P3) da por hecho que la respuesta llega "vía comentarios/adjuntos (RF13, de P2)", y hoy no hay por dónde hacerlo. Esta spec añade:
- La entidad `Comment` y la tabla `comments`.
- `POST` para comentar y `GET` paginado por cursor para listar.
- Las mismas reglas de permisos y estados que los adjuntos (spec 005).

No hay eventos, dependencias nuevas ni configuración nueva. No se tocan `shared`, `pom.xml`, otros bloques, las migraciones existentes ni ningún ADR.

## Hechos comprobados (Explore A y B)

- La spec está `aprobada` y no tiene ningún `[PENDIENTE]`.
- **Nadie tiene comentarios todavía:** ninguna rama remota ni el working tree tienen una entidad, tabla o endpoint de comentarios. P3 no tiene rama.
- **Reutilizable sin cambios:**
  - `IncidentService.findForCurrentUser(id)`: el 404 `INCIDENT_NOT_FOUND` es igual para una incidencia ajena o inexistente, y deja el log.
  - `IncidentStatus.isFinal()`: REJECTED y CLOSED.
  - `shared.CursorPage.of` y `shared.PageCursor` (token inválido → 400).
  - `identity.CurrentUserService`.
- **Plantillas a copiar:**
  - `AttachmentService.upload` y `findForIncident`.
  - `domain/Attachment` (fábrica sin setters, `createdAt` truncado a micros) y `domain/AttachmentRepository` (dos métodos de keyset con `Limit`).
  - `web/AttachmentController.list` (`@Min(1) @Max(100)`, 20 por defecto) y `web/IncidentController.create` (`@Valid @RequestBody` + `ServletUriComponentsBuilder` + `created(...)`).
  - `IncidentNotAcceptingAttachmentsException` (409, `code()`, `@ResponseStatus` provisional con el comentario de D-01).
- **Convenciones de la migración:**
  - Nombre `V<yyyyMMddHHmm>__incidents_<desc>.sql`. La última es `V202610251656`.
  - CRLF y ASCII sin acentos.
  - Constraints `<tabla>_pkey`, `<tabla>_<col>_fkey` y `<tabla>_<col>_check`, e índice `<tabla>_<cols>_idx`.
  - `DatabaseMigrationTest` (paquete raíz) las comprueba con `pg_get_constraintdef` y `pg_get_indexdef`, y con un insert que debe fallar.
- **Tie-break por `id`:** el único precedente es `IncidentListIntegrationTest.findMine_withSameCreatedAt_pagesBothByIdDesc`, que inserta con `JdbcTemplate` y un `Timestamp` fijo.
- **`Limit` en la consulta con cursor:** `CursorPage` recorta a `pageSize`, así que por HTTP no se ve si la consulta lo aplica. Se prueba en el repositorio, como hace `IncidentListIntegrationTest.listingQueries_withMoreRowsThanLimit_returnOnlyLimit`.

## Decisión: la regla compartida "admite aportaciones" (spec, "Sin duplicar código")

**No se extrae nada nuevo: la regla ya vive en un único sitio, `IncidentStatus.isFinal()`.** Cada fachada solo hace:

```java
if (incident.status().isFinal()) throw new IncidentNotAccepting<X>Exception(incidentId, incident.status());
```

Cada una lanza su propia excepción con su código, como piden la spec 005 (criterio 9) y la 006.

Las alternativas que he descartado:
- Un método en `IncidentService` que reciba una fábrica de excepciones: es una abstracción para dos líneas.
- Una excepción común con un parámetro: cambiaría la clase que lanzan los adjuntos.

Las dos tocarían la API pública o el código de la 005 sin quitar lógica duplicada. En `AttachmentService` y sus tests no cambia nada.

El único cambio en un fichero de la 005 es el Javadoc de `IncidentStatus.isFinal()`. Ahora dice "ya no admite adjuntos" y pasará a decir "ya no admite adjuntos ni comentarios (specs 005 y 006)". Es solo un comentario: lo señalo en el informe.

## Pasos

Uno cada vez; cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`. Los pasos con código los hace un subagente general (`sonnet`) y yo vuelvo a ejecutar su comando de verificación. Si un paso falla, lo reintento como mucho 2 veces y después pregunto.

### 0. Preparación (yo)
- `./mvnw -B verify` como línea base: anoto el número de tests y que todo está en verde.
- Guardo este plan en `docs/specs/incidents/006-comentarios/plan.md`.
- [x] Hecho

### 1. Migración, entidad y repositorio (primero el test)
- **Tests primero:**
  - **`incidents/domain/CommentTest`:** la fábrica guarda `incidentId`, `authorId` y `body`, trunca `createdAt` a micros y no tiene setters.
  - **En `DatabaseMigrationTest`** (literales SQL, sin enums internos):
    - `comments_afterMigrations_haveIncidentForeignKey`: `FOREIGN KEY (incident_id) REFERENCES incidents(id)`.
    - `commentsBodyCheck_withOnlySpaces_rejectsRow`: un insert con `'   '` → `DataIntegrityViolationException` con `comments_body_check`.
    - `commentsIncidentCreatedIndex_afterMigrations_coversListingOrder`: `(incident_id, created_at DESC, id DESC)`.
- **Ficheros:**
  - **Nueva `src/main/resources/db/migration/V<yyyyMMddHHmm>__incidents_create_comments.sql`:**
    - El timestamp es el del momento del build, posterior a `202610251656`. CRLF y ASCII.
    - La tabla de la spec, con `comments_pkey`, `comments_incident_id_fkey` y `comments_body_check check (length(trim(body)) > 0)`.
    - El índice `comments_incident_created_idx (incident_id, created_at desc, id desc)`.
    - Una cabecera que explique la FK (mismo módulo) y por qué no hay FK en `author_id` (ADR-0003).
  - **`incidents/domain/Comment.java`:**
    - `@Entity @Table("comments") @Getter @NoArgsConstructor(PROTECTED)`.
    - `body` con `@Column(nullable=false, length=2000)`.
    - `createdAt` con `updatable=false`.
    - Fábrica `Comment.post(Long incidentId, Long authorId, String body, Instant createdAt)`.
  - **`incidents/domain/CommentRepository.java`:** `findByIncidentIdOrderByCreatedAtDescIdDesc(Long, Limit)` y un `@Query findByIncidentIdAfter(incidentId, createdAt, id, Limit)`, copiados de `AttachmentRepository`.
- **Verificar:** `./mvnw -Dtest='CommentTest,DatabaseMigrationTest,BackendApplicationTest' test`. `ddl-auto: validate` arranca con la entidad nueva.
- [x] Hecho

### 2. Fachada `CommentService` (primero el test)
- **Tests primero:** `incidents/CommentServiceTest`, con Mockito y el servicio construido a mano, como `AttachmentServiceTest`:
  - `add_onOwnIncident_savesBodyWithCurrentUserAsAuthor` (criterio 1).
  - `add_inNonFinalStatus_saves`, parametrizado con `@EnumSource(mode = EXCLUDE, names = {"REJECTED","CLOSED"})` (criterio 5: REPORTED incluido, sin cambio de estado).
  - `add_inFinalStatus_throws409AndSavesNothing`, parametrizado con REJECTED y CLOSED: `code()` es `INCIDENT_NOT_ACCEPTING_COMMENTS` y no hay interacción con el repositorio (criterio 4).
  - `add_onOthersOrMissingIncident_propagatesIncidentNotFound` (criterio 3).
  - `findForIncident_withoutToken_queriesFirstPageWithPageSizePlusOne` y `findForIncident_withToken_queriesAfterCursor` (criterios 6 y 7 a nivel de unidad).
  - `findForIncident_withUndecodableToken_throws400BeforeCheckingIncident` (criterio 8).
  - `findForIncident_inFinalStatus_returnsPage` (criterio 4: listar en un estado final sí funciona).
- **Ficheros (raíz de `incidents`, API pública):**
  - `AddCommentCommand.java`, `record(String body)`.
  - `CommentResponse.java`, el record exacto de la spec.
  - `IncidentNotAcceptingCommentsException.java`: 409, `INCIDENT_NOT_ACCEPTING_COMMENTS`, y el mensaje "La incidencia {id} está en estado {status} y no admite comentarios". Lleva `code()` y el `@ResponseStatus` provisional con su comentario.
  - `CommentService.java`, `@Service`, que recibe `IncidentService`, `CommentRepository` y `CurrentUserService`:
    - **`add` (`@Transactional`):** `findForCurrentUser` → si `isFinal()`, 409 → `save(Comment.post(..., Instant.now()))` → respuesta.
    - **`findForIncident` (`readOnly`):** primero decodifica el token, después `findForCurrentUser`, `Limit.of(pageSize+1)` y `CursorPage.of`, igual que en adjuntos.
  - `IncidentStatus.java`: solo el Javadoc de `isFinal()` (ver la decisión de arriba).
- **Verificar:** `./mvnw -Dtest='CommentServiceTest,ModularityTests' test`.
- [x] Hecho

### 3. Controlador (primero el test)
- **Tests:** `incidents/web/CommentControllerTest`, con `@WebMvcTest(CommentController.class)` y `@MockitoBean CommentService`:
  - `add_returns201WithLocationAndBody`: `Location` termina en `/api/v1/incidents/42/comments/9` y el JSON trae los 5 campos.
  - `add_withInvalidBody_returns400WithoutCallingService`, parametrizado con `{"body":""}`, `{"body":"   "}`, `{}` y 2001 caracteres (criterio 2).
  - `add_withExactly2000Chars_returns201` (criterio 2, el límite).
  - `list_withInvalidParams_returns400WithoutCallingService` (`pageSize=0` y `101`) y `list_withDefaults_passesPageSize20AndNullToken`.
- **Ficheros:**
  - `incidents/web/CommentCreateRequest.java`: `record(@NotBlank @Size(max = 2000) String body)`.
  - `incidents/web/CommentController.java`:
    - `@RestController @RequestMapping("/api/v1")`.
    - `POST /incidents/{id}/comments`, con `@Valid @RequestBody`. `Location` con `ServletUriComponentsBuilder.fromCurrentRequest().path("/{commentId}")`, que da la URL absoluta, como el ejemplo de la spec. Responde `created(...)`.
    - `GET /incidents/{id}/comments`, igual que el listado de adjuntos.
- **Verificar:** `./mvnw -Dtest=CommentControllerTest test`.
- [x] Hecho

### 4. Integración de punta a punta
- **Test:** `incidents/CommentIntegrationTest`, con `@SpringBootTest`, `@AutoConfigureMockMvc`, Testcontainers, `@MockitoBean CurrentUserService` y un `AtomicLong` con usuarios propios a partir de 9000. Los helpers son los de `AttachmentIntegrationTest` (`createIncidentFor`, `countRows`, `list`, `idsOf`, `assertIncidentNotFound`). Los casos:
  - Criterio 1: 201, la `Location` exacta, `authorId` igual al usuario y la fila en `comments`.
  - Criterio 2: vacío, solo espacios, sin campo y 2001 caracteres dan 400 y `countRows()` no cambia. Con 2000, 201.
  - Criterio 3: comentar y listar en una incidencia ajena o inexistente dan la misma excepción, `code` y mensaje (con el id pedido).
  - Criterio 4: en REJECTED y CLOSED (vía `incidentService.changeStatus`), comentar da 409 `IncidentNotAcceptingCommentsException` y nada guardado; listar da 200.
  - Criterio 5: en REPORTED, 201. Hoy no existe `:request-info` (P3), así que se prueba con el estado que deja: REPORTED sin cambiar.
  - Criterio 6: 3 comentarios con `pageSize=2` dan 2 (los más recientes) y un token; con el token, 1 y `null`.
  - Criterio 7: 2 inserts con `JdbcTemplate` y el mismo `Timestamp`. Con `pageSize=1`, salen los dos en orden de `id` descendente.
  - Criterio 8: `pageToken=%%%` da 400. `pageSize` fuera de rango ya lo prueba el controlador.
  - `listingQueries_withMoreRowsThanLimit_returnOnlyLimit`, en el repositorio (ver los hechos).
- **Verificar:** `./mvnw -Dtest=CommentIntegrationTest test`.
- [x] Hecho

### 5. Deuda y CHANGELOG
- **`docs/specs/incidents/deuda-tecnica.md`** (CRLF):
  - D-18 a D-21, con las 8 columnas. "Por qué" y "Riesgo" salen de la spec, y "Origen" es `spec 006`.
  - D-01 añade `IncidentNotAcceptingCommentsException` y `006` en su origen.
- **`CHANGELOG.md`, en `[Unreleased]` → `### Added`:** comentarios de una incidencia (RF13):
  - `POST` y `GET /api/v1/incidents/{id}/comments`, solo para el dueño.
  - 409 si la incidencia está rechazada o cerrada.
  - `body` de hasta 2000 caracteres, inmutable.
  - Migración `comments`.
- **Lo ejecuta:** subagente general (`sonnet`). Yo reviso el diff.
- [x] Hecho

### Fase C
1. `./mvnw -B verify` completo. Compruebo que `git diff` no toca `Attachment*Test` (criterio 9).
2. **Prueba manual:** `docker compose up -d` y `./mvnw spring-boot:run` en segundo plano. Con `curl`:
   - Crear una incidencia.
   - Comentar: 201 + `Location`.
   - Listar: 200.
   - Comentar con `{"body":""}`: 400.
   - Al terminar, paro la JVM por su PID.
3. `spec-verifier` (`opus`) con la ruta de la spec.
4. Corrijo los CRITICAL e IMPORTANT, y los MINOR si son pocas líneas. Después vuelvo a ejecutar `verify`.
5. La spec pasa a `estado: implementada` y marco los pasos en `plan.md`.
6. Informe (9 secciones), commit y descripción del PR.

## Criterio → test

| # | Test(s) |
|---|---|
| 1 | `CommentServiceTest.add_onOwnIncident_…`, `CommentControllerTest.add_returns201…`, `CommentIntegrationTest` |
| 2 | `CommentControllerTest.add_withInvalidBody_…` / `add_withExactly2000Chars_…`, `CommentIntegrationTest` (filas sin cambios), `DatabaseMigrationTest.commentsBodyCheck_…` |
| 3 | `CommentServiceTest.add_onOthersOrMissing…`, `CommentIntegrationTest` (comentar y listar) |
| 4 | `CommentServiceTest.add_inFinalStatus_…` / `findForIncident_inFinalStatus_…`, `CommentIntegrationTest` |
| 5 | `CommentServiceTest.add_inNonFinalStatus_saves`, `CommentIntegrationTest` (REPORTED) |
| 6 | `CommentServiceTest.findForIncident_*`, `CommentIntegrationTest` (3 comentarios) |
| 7 | `CommentIntegrationTest` (mismo `created_at`) |
| 8 | `CommentControllerTest.list_withInvalidParams_…`, `CommentServiceTest.findForIncident_withUndecodableToken_…`, `CommentIntegrationTest` |
| 9 | Los tests de adjuntos sin cambios (`git diff` vacío en `Attachment*`) y en verde dentro de `verify` |
| 10 | `DatabaseMigrationTest.comments*` |
| 11 | `ModularityTests` |

## ¿Qué haría fallar esto?

- **Un comentario de solo espacios se guarda:** `@NotBlank` lo para en la API y la `CHECK` en la base de datos (criterio 2 y `DatabaseMigrationTest`).
- **Se distingue una incidencia ajena de una inexistente:** se comparan la excepción, el `code` y el mensaje (criterio 3).
- **Se comenta en REJECTED o CLOSED, o al revés, se bloquea el listado:** criterio 4, en la unidad y en la integración.
- **El cursor repite o se salta filas con el mismo `createdAt`:** criterio 7, con un `Timestamp` fijo.
- **La consulta con cursor no aplica `Limit`:** test en el repositorio, porque `CursorPage` lo oculta por HTTP.
- **Se rompen los adjuntos:** sus tests no cambian y deben seguir en verde (criterio 9).
- **Un acceso entre módulos no permitido:** `ModularityTests`. Todo vive dentro de `incidents`, y `identity` solo aporta `CurrentUserService`, como ya pasaba.
- **La migración no pasa `validate`** (por ejemplo, un `varchar(2000)` frente a `length`): lo detecta `BackendApplicationTest` en el paso 1.

## Decisiones menores (irán al informe)

1. **No se extrae la regla:** ya está en `isFinal()` (ver arriba). Solo cambia el Javadoc de `isFinal()`.
2. **`findForIncident` repite en adjuntos y comentarios unas 6 líneas** propias de cada repositorio. Lo común ya está en `CursorPage` y `PageCursor`, y abstraerlo más (repositorio genérico) no compensa con dos usos.
3. **La `Location` sale de `fromCurrentRequest()`**, con la URL absoluta del ejemplo de la spec.
4. **El log de acceso denegado es el de `findForCurrentUser`**, ya probado en los tests de 004. No se duplica.
5. **El criterio 5 se prueba con REPORTED**, porque `:request-info` aún no existe. Lo marco como NO VERIFICADO con la acción real de P3.

## Preguntas abiertas

Ninguna bloquea. Necesito que confirmes la decisión de **no extraer** más la regla "admite aportaciones": ya vive en `IncidentStatus.isFinal()`, y cada fachada mantiene su excepción y su código. Si prefieres otra cosa, dímelo al aprobar.
