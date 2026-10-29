# Plan · 009 · Categoría de la incidencia desde el catálogo de P1

Spec: [spec.md](spec.md) · Issue: **#113** (`Closes #113`) · Rama: `feature/incidents-category-catalog` (sobre `feature/incidents-staff-access`, PR #117, spec 008)

## Contexto

La categoría de una incidencia es texto libre (`category varchar(100)`, deuda D-04). P3 la necesita como id para proponer el departamento con `departmentOf` (D-L2), y P4 para filtrar (RF07). Esta spec la cambia por `categoryId`:
- validado con `CatalogService.categoryExists` (422 `INVALID_CATEGORY`);
- en la misma posición de los records;
- con una migración que añade `category_id` y borra `category`;
- y regenerando el contrato.

`IncidentCreated` no cambia.

## Hechos comprobados (Explore A, B y C)

- **Spec:** `aprobada`, sin ningún `[PENDIENTE]`. La rama incluye la 007 y la 008 (`c7833cd`); no se toca nada de ellas.

**Posición de `category`** (se mantiene para `categoryId`):

| Tipo | Índice | Posición |
|---|---|---|
| `ReportIncidentCommand` | 2 | 3.º argumento |
| `IncidentCreateRequest` | 2 | 3.º argumento |
| `IncidentResponse` | 4 | 5.º argumento |
| `IncidentSummary` | 3 | 4.º argumento |

En el código de producción la usan:
- `Incident.java:46-47, 89`
- `IncidentService.java:195, 208` (`toSummary` y `toResponse`)
- `IncidentController.java:70` (`toCommand`)

**Fuera de `incidents`:**
- Todos los `ReportIncidentCommand` de P3 y P5 pasan `null`, y siguen compilando.
- `IncidentResponse` con texto solo aparece en `lifecycle/StatusChangeServiceTest.java:445` y `lifecycle/web/IncidentLifecycleControllerTest.java:294`. `NotificationListenerTest:211` pasa `null`.
- `IncidentSummary` e `IncidentCreateRequest`: ningún uso.
- El frontend no usa la categoría.
- Los PR abiertos (#117, #116, #92 y #55) no construyen estos tipos ni envían `category`.

**Tests de P2 que se rompen al cambiar el tipo.** La lista de la spec se queda corta.
- **No compilan:** `IncidentServiceTest` (`:99, 291, 306, 542, 587`), `domain/IncidentTest` (`:37, 193`), `web/IncidentControllerTest` (`:43, 95, 197, 263`), `web/IncidentCreateRequestValidationTest` (`:96-104, 135-142`), `AttachmentServiceTest:403` y `CommentServiceTest:270`.
- **Fallan al ejecutar:** `IncidentApiIntegrationTest` (`:131-152`, `$.category`, y `:210`, la columna). Además, el caso de 101 caracteres de `IncidentControllerTest`: el campo desconocido se ignora, la petición se vuelve válida y deja de dar 422.
- **Compilación:** Maven compila todos los tests juntos, así que el cambio de tipo es una sola unidad. Lo decidiste tú: un único paso para el tipo.

**Migraciones:**
- La última es `V202610291000__lifecycle_create_notifications.sql`, en ASCII y CRLF. La nueva debe tener una versión posterior.
- Ninguna migración lee `incidents.category`; el `category` de `identity_create_departments` es un alias de `categories.name`.
- **Patrón para el criterio 5:** `DatabaseMigrationTest.migrate_withExistingRows_*` migra un esquema aparte (`legacy_rows`) hasta un `target`, inserta filas y migra el resto. Aquí el `target` es `202610291000`, y el `INSERT` necesita `reporter_id` y `location_source`, que son obligatorios desde la 003.

**`CatalogService`** (raíz de `identity`, API pública; `incidents → identity` está permitido):
- `categoryExists(Long)` da `false` con `null`, con categorías inactivas y con las que no existen. Por eso solo se llama si `categoryId != null`; si no, se rechazarían todas las incidencias sin categoría (criterio 2).
- `IncidentService.create` es `@Transactional`, y el orden es `report` → `save` → `publishEvent`. La validación va antes de `report`.
- Hoy ningún test de `incidents` simula `CatalogService`. Todas las altas de los tests pasan `null`, así que no lo necesitan.

**Jackson 3.1.0:** `FAIL_ON_UNKNOWN_PROPERTIES` está desactivado por defecto (comprobado con `javap`), y Boot no lo cambia. Un `category` antiguo se ignora (decisión 4).

**Contrato:** las claves de la instantánea van en orden alfabético, y `categoryId` cae donde estaba `category`. Se esperan 3 bloques: `{"maxLength":100,"minLength":0,"type":"string"}` / `{"type":"string"}` → `{"format":"int64","type":"integer"}`.

**Catálogo real:** las 8 categorías vienen de las migraciones de `identity`, así que existen en cualquier base. `GET /api/v1/categories` es público.

## Diseño

```java
// ReportIncidentCommand, IncidentCreateRequest: Long categoryId en el índice 2 (opcional, sin @Size)
// IncidentResponse: Long categoryId en el índice 4; IncidentSummary: Long categoryId en el índice 3
// Incident: @Column(name = "category_id") private Long categoryId;   (sin FK: categories es de identity)

// IncidentService (constructor + CatalogService)
@Transactional
public IncidentResponse create(ReportIncidentCommand command) {
    // La categoría es opcional; si llega, tiene que existir y estar activa (spec 009, decisión 1)
    if (command.categoryId() != null && !catalogService.categoryExists(command.categoryId())) {
        throw new InvalidCategoryException(command.categoryId());   // antes de guardar y de publicar
    }
    ... // igual que hoy
}
// InvalidCategoryException extends DomainException: 422 UNPROCESSABLE_CONTENT, "INVALID_CATEGORY"
```

**Migración `V<yyyyMMddHHmm>__incidents_replace_category_with_category_id.sql`** (timestamp del momento del build, posterior a `202610291000`; ASCII y CRLF):

```sql
-- Categoria de la incidencia desde el catalogo de P1 (P2, spec incidents/009, RF03).
-- category_id sin clave ajena: categories es de identity (ADR-0003). Los textos antiguos no se traducen:
-- solo hay datos de prueba, y traducirlos exigiria leer la tabla de identity (decision 2).
alter table incidents add column category_id bigint;
alter table incidents drop column category;
```

## Pasos

Uno cada vez y en orden; cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`.

| Paso | Quién | Modelo |
|---|---|---|
| 0 (línea base, guardar el plan) | yo | — |
| 1 (cambio de tipo) y 2 (validación) | subagente general, uno por paso | `sonnet` |
| 3 (contrato) | subagente general | `sonnet` |
| 4 (deuda y `CHANGELOG.md`) | subagente general | `sonnet` |
| Comprobar cada paso (diff y test del paso) | yo | — |

A cada subagente: el paso exacto, los principios, que no amplíe el alcance, y que devuelva el diff resumido y la salida del test. Si un paso falla, como mucho 2 intentos y después pregunto.

### 0. Preparación (yo)
- `./mvnw -B verify` como línea base: debería dar 1010 tests, todos en verde.
- Guardo el plan en `docs/specs/incidents/009-categoria-catalogo/plan.md`.
- [x] Hecho

### 1. Cambio de tipo: migración, entidad, comando, DTO, controlador y tests de P3
Es un único punto en verde, con este orden dentro.

**a) Migración y entidad**
- La migración nueva.
- `Incident.java`: `category` pasa a `@Column(name = "category_id") Long categoryId`, y `report` copia `command.categoryId()`.
- Test en **`DatabaseMigrationTest`**, `migrate_withRowsBeforeCategoryId_dropsCategoryAndAddsNullableCategoryId` (criterio 5):
  - esquema `legacy_rows` con `target("202610291000")`;
  - `INSERT` con `category = 'alumbrado'`, `reporter_id` y `location_source`;
  - migra el resto;
  - en `information_schema` del esquema: `category` no existe, `category_id` es `bigint` con `is_nullable = YES`, y la fila queda con `category_id` nulo;
  - `DROP SCHEMA` en el `finally`.

**b) Comando y mapeos**
- `ReportIncidentCommand`: `Long categoryId` en el índice 2.
- `IncidentService.toResponse` y `toSummary` usan `getCategoryId()`.

**c) DTO y controlador**
- `IncidentResponse` (índice 4), `IncidentSummary` (índice 3) e `IncidentCreateRequest` (índice 2, sin `@Size`; el comentario D-04 desaparece).
- `IncidentController.toCommand`: `request.categoryId()`.

**d) Tests de P2, solo el tipo**
- Los `"alumbrado"` y `"lighting"` de las posiciones de la categoría pasan a un `Long`, por ejemplo `3L`, y los accesores pasan a `categoryId()` / `getCategoryId()`. Ficheros: `IncidentServiceTest`, `IncidentTest`, `IncidentControllerTest`, `AttachmentServiceTest` y `CommentServiceTest`.
- `IncidentControllerTest`:
  - `VALID_BODY` envía `"categoryId": 3`;
  - se quita el caso de `category` de 101 caracteres, porque esa regla ya no existe.
- `IncidentCreateRequestValidationTest`:
  - el helper recibe `Long categoryId`;
  - se quitan `validate_categoryTooLong_*` y el caso de 100 caracteres, porque sus reglas desaparecen;
  - el caso `null` sigue.
- `IncidentApiIntegrationTest`:
  - `create_withAndWithoutCategory_returnsIt` envía `categoryId` y comprueba `$.categoryId`. Hasta el paso 2 no se valida, así que no hace falta simular nada.
  - `schema_afterStartup_matchesSpecColumns` comprueba `category_id`: `bigint`, que admite nulos.

**e) Tests de P3** (único código de otro bloque, declarado en el PR)
- En `lifecycle/StatusChangeServiceTest.java:445` y `lifecycle/web/IncidentLifecycleControllerTest.java:294`, el argumento `"alumbrado"` pasa a `null`. Ninguno de los dos comprueba la categoría. Nada más cambia.

**Verificar:** `./mvnw -Dtest='DatabaseMigrationTest,BackendApplicationTest,IncidentServiceTest,IncidentTest,IncidentControllerTest,IncidentCreateRequestValidationTest,IncidentApiIntegrationTest,AttachmentServiceTest,CommentServiceTest,StatusChangeServiceTest,IncidentLifecycleControllerTest,ModularityTests' test`. `BackendApplicationTest` demuestra que `validate` acepta la entidad.

- [x] Hecho

### 2. Validación con `CatalogService` (primero el test)
- **Tests primero, en `IncidentServiceTest`:** nuevo `@Mock CatalogService`. El constructor pasa a 6 argumentos con un único `replace_all`.
  - `create_withActiveCategory_savesCategoryId` (criterio 1).
  - `create_withoutCategory_savesWithoutAskingCatalog`: `verifyNoInteractions(catalogService)` (criterio 2).
  - `create_withUnknownOrInactiveCategory_throwsInvalidCategoryAndSavesNothing`: `categoryExists` da `false`. Lanza `InvalidCategoryException` con `code` `INVALID_CATEGORY`, sin tocar el repositorio ni el `eventPublisher` (criterio 3).
- **Tests de integración, en `IncidentApiIntegrationTest`** (añade `@MockitoBean CatalogService` y `@RecordApplicationEvents`):
  - Criterio 1: `categoryExists(3L)` da `true`. 201 con `$.categoryId` = 3.
  - Criterio 2: sin `categoryId`, 201 con `$.categoryId` nulo y sin llamar al catálogo.
  - Criterio 3: `categoryExists(999L)` da `false`. 422 con `$.code` `INVALID_CATEGORY`, el número de filas no cambia y no se publica `IncidentCreated`.
  - Criterio 4: se crea con la categoría 3 activa, después `categoryExists(3L)` da `false` y `GET /incidents/{id}` sigue devolviendo `categoryId` = 3.
  - Criterio 6: una petición con `"category": "alumbrado"` y sin `categoryId` da 201, `$.categoryId` nulo, sin `$.category` y sin llamar al catálogo.
- **Ficheros:** nuevo `incidents/InvalidCategoryException.java`, e `IncidentService.java` (constructor y validación al principio de `create`, con su Javadoc).
- **Verificar:** `./mvnw -Dtest='IncidentServiceTest,IncidentApiIntegrationTest,IncidentCreatedEventIntegrationTest,ModularityTests' test`
- [x] Hecho

### 3. Contrato
- **Comando:** `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`
- **Comprobación:** con `git diff docs/api/openapi.json`, que solo cambien los 3 bloques de `IncidentCreateRequest`, `IncidentResponse` e `IncidentSummary` (`category` → `categoryId` entero `int64`). Si cambia algo más, paro y lo explico.
- **Verificar:** `./mvnw -Dtest='OpenApiContractTest,OpenApiDescriptionIntegrationTest' test`
- [x] Hecho

### 4. Deuda y CHANGELOG
- **`deuda-tecnica.md`** (CRLF): D-04 pasa a "Cerrada (spec incidents/009): `categoryId` validado con `CatalogService.categoryExists`", con #113. Se corrige el texto: `CategoryService` → `CatalogService.categoryExists`, y se quita "#22 no existe".
- **`CHANGELOG.md`, en `[Unreleased]` → `### Changed`:** la categoría pasa a ser `categoryId` del catálogo (422 `INVALID_CATEGORY`; el campo `category` se ignora), y la migración borra `category`, así que en las bases locales se pierde ese texto.
- [x] Hecho

### Fase C
1. `./mvnw -B verify` completo: `ModularityTests`, `DatabaseMigrationTest`, `OpenApiContractTest`, P3 y P5. Reviso el diff de `openapi.json`.
2. **Prueba manual con `curl`** (perfil `dev`, con un `JWT_SECRET` aleatorio de un solo uso):
   - `GET /api/v1/categories` para elegir un id;
   - crear una incidencia con ese `categoryId` (201), sin categoría (201), con 999999 (422 `INVALID_CATEGORY`) y con `category` (201, ignorado);
   - `GET /incidents/{id}` devuelve `categoryId`.

   Al terminar, paro la JVM por su PID.
3. `spec-verifier` (`opus`) con las comprobaciones de la tarea.
4. Corrijo y vuelvo a ejecutar `verify`. Marco los pasos, la spec pasa a `implementada` y preparo el informe.

## Criterio → test

| # | Test(s) |
|---|---|
| 1 | `IncidentServiceTest.create_withActiveCategory_*`, `IncidentApiIntegrationTest` (201 y `categoryId`) |
| 2 | `IncidentServiceTest.create_withoutCategory_*`, `IncidentApiIntegrationTest` (201, nulo, sin consultar el catálogo) |
| 3 | `IncidentServiceTest.create_withUnknownOrInactiveCategory_*`, `IncidentApiIntegrationTest` (422, sin fila y sin `IncidentCreated`) |
| 4 | `IncidentApiIntegrationTest` (categoría dada de baja después: conserva el `categoryId`) |
| 5 | `DatabaseMigrationTest.migrate_withRowsBeforeCategoryId_*`, `IncidentApiIntegrationTest.schema_afterStartup_*`, `BackendApplicationTest` (`validate`) |
| 6 | `IncidentApiIntegrationTest` (`category` antiguo ignorado) |
| 7 | `OpenApiContractTest`, con la instantánea regenerada |
| 8 | `ModularityTests`, `StatusChangeServiceTest` e `IncidentLifecycleControllerTest` |

## ¿Qué haría fallar esto?

- **Se llama a `categoryExists(null)`,** que da `false`, y se rechazan las altas sin categoría: criterio 2. Además, todos los tests de P2, P3 y P5 que crean con `null` fallarían.
- **Se valida después de `save` o de `publishEvent`:** criterio 3, que comprueba que no hay fila ni evento.
- **`categoryId` cambia de posición:** dejan de compilar los tests de P3 y P5 que pasan `null` por posición.
- **La entidad no coincide con la migración:** falla `BackendApplicationTest`, por `validate`.
- **Se toca `IncidentCreated`:** fallan los tests de P5 y no compilan los suyos.
- **El contrato cambia de más:** el diff del paso 3 y `OpenApiContractTest` en modo `STRICT`.

## Decisiones menores (irán al informe)

1. **Los tests de P3 pasan `null`,** no un id. Así ningún test de otro bloque depende del catálogo, y la categoría es lo único que cambia.
2. **Se quitan los tests de "categoría de 101 caracteres"** (`IncidentCreateRequestValidationTest` e `IncidentControllerTest`), porque esa regla desaparece con el texto libre. No se añade `@Positive`: la spec no lo pide, y un id negativo da 422 `INVALID_CATEGORY` al no existir.
3. **`CatalogService` se simula solo en `IncidentApiIntegrationTest`.** Los tests de `incidents` no dependen de las tablas de `identity`.
4. **`InvalidCategoryException`** recibe el id en el mensaje, como `AttachmentTypeNotAllowedException`.
5. **La spec 003 no se toca;** la 009 ya dice qué queda superado.

## Desviaciones y revisión

1. **401 antes que 422 (orquestador, paso 2).**
   - **Problema:** la validación de la categoría quedó antes de `currentUserService.currentUserId()`, así que una petición sin sesión con una categoría inválida habría recibido 422 en vez de 401.
   - **Corrección:** `create` lee primero el usuario y después valida.
   - **Test:** `IncidentServiceTest.create_withoutSession_throwsUnauthenticatedBeforeAskingCatalog`.
2. **`verify` incremental (orquestador, Fase C).** Falló una vez con `NoClassDefFoundError: AttachmentTypeTest$1`: faltaba en `target/` la clase sintética que el compilador genera para el `switch` sobre un enum, un resto de la compilación incremental. `AttachmentTypeTest` no cambia, y con `./mvnw -B clean verify` todo pasa (1017 tests).
3. **`spec-verifier`: LISTO,** sin hallazgos críticos ni importantes.
   - **MINOR 1:** la spec y el plan seguían sin cerrar. Corregido.
   - **MINOR 2:** no hay ningún test web del caso "sin sesión y `categoryId` inexistente → 401". El orden lo demuestra el test unitario; se menciona en el PR.

## Preguntas abiertas

Ninguna. La estructura de los pasos la decidiste tú: un único paso para el cambio de tipo, y después la validación (test primero), el contrato y la documentación, cada uno en verde.
