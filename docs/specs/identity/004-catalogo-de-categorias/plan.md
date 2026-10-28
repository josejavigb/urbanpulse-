# Plan · identity/004 · Catálogo de categorías

Spec: [spec.md](spec.md) · Issue: #22 (`Closes #22`) · Rama: `feature/identity-categories`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

La rama sale de la del PR #66 (`feature/identity-facade-signatures`), que a su vez sale de la del PR #65. Se puede construir ya. El PR se abre contra `develop` y se fusiona después de los PR #65 y #66.

Ficheros nuevos de `identity` (P1), en `src/main/java/com/urbanpulse/backend/identity/`:

- `domain/Category.java` y `domain/CategoryRepository.java`: internos.
- `catalog/DatabaseCatalogService.java`: la implementación real de `CatalogService`. Es interna; los demás módulos solo ven la interfaz.
- `web/CategoryController.java` y `web/CategoryResponse.java`.

Los tests van en `src/test/java/com/urbanpulse/backend/identity/`, con la misma estructura.

### 0. Línea base

- Comprobar que la rama tiene los commits de los PR #65 y #66, y ejecutar la suite.
- Si alguno de los dos PR ha cambiado por la review antes de construir, traer esos cambios a esta rama.
- Verificar: `./mvnw -B verify`.
- [x] Hecho

### 1. Tabla `categories`, lista inicial y entidad `Category`

- Ficheros:
  - `src/main/resources/db/migration/V<yyyyMMddHHmm>__identity_create_categories.sql`:
    - la tabla de la sección "Datos" de la spec, con `constraint categories_name_key unique (name)`;
    - un `insert` con las 8 categorías de la lista inicial.
  - `identity/domain/Category.java`: `id` y `name`. La crea la migración, así que la entidad solo tiene un constructor protegido para JPA y getters.
  - `identity/domain/CategoryRepository.java`: `List<Category> findAllByOrderByNameAsc()`.
- Test que lo demuestra:
  - `identity/domain/CategoryRepositoryIntegrationTest` (Testcontainers):
    - criterio 1, en la base de datos: `findAllByOrderByNameAsc` devuelve los 8 nombres de la spec en ese orden exacto;
    - criterio 5: un `insert` con un nombre que ya existe da `DataIntegrityViolationException` con `categories_name_key`.
  - La aplicación arranca con `validate`, así que la entidad coincide con la migración.
- Verificar: `./mvnw -Dtest=CategoryRepositoryIntegrationTest test` y después `./mvnw -B verify`.
- [x] Hecho

### 2. `CatalogService.categoryExists` y la implementación real

- Ficheros:
  - `identity/CatalogService.java`: añade `boolean categoryExists(Long categoryId)`, con su Javadoc. Actualiza el Javadoc de la interfaz: las categorías ya son reales y los departamentos siguen pendientes del issue #43.
  - `identity/catalog/DatabaseCatalogService.java` (`@Service`):
    - `categoryExists`: `false` con `null`; si no, `CategoryRepository.existsById`.
    - `departmentOf`: vacío. `departmentExists`: `false`. Los dos con un comentario que remite a la deuda D-I1 y al issue #43.
    - `findCategories()`, público pero fuera de la interfaz: lo usa el controlador del paso 3.
  - Se borran `identity/ProvisionalCatalogService.java` y su test.
  - `docs/specs/identity/deuda-tecnica.md`: la deuda D-I1 se queda solo con los departamentos.
- Test que lo demuestra:
  - `identity/catalog/DatabaseCatalogServiceIntegrationTest` (Testcontainers):
    - criterio 3: `categoryExists` con el id de una categoría de la lista inicial da `true`; con un id que no existe y con `null`, `false`;
    - criterio 4: `departmentOf` de una categoría que existe da vacío, y `departmentExists(1L)`, `false`.
  - Criterio 6: `git grep -n ProvisionalCatalogService -- src` sin resultados, y `ModularityTests` pasa.
- Verificar: `./mvnw -Dtest='DatabaseCatalogServiceIntegrationTest,ModularityTests' test` y después `./mvnw -B verify`.
- [x] Hecho

### 3. `GET /api/v1/categories`

- Ficheros:
  - `identity/web/CategoryResponse.java`: `record CategoryResponse(Long id, String name)`, con `from(Category)`.
  - `identity/web/CategoryController.java`: `GET /api/v1/categories` devuelve `List<CategoryResponse>` con `DatabaseCatalogService.findCategories()`. No llama a `CurrentUserService`, así que no pide token.
- Test que lo demuestra:
  - `identity/web/CategoryControllerTest` (`@WebMvcTest` con `DatabaseCatalogService` simulado): 200 con `id` y `name` en el orden que devuelve el servicio, y sin más campos.
  - `identity/CategoryApiIntegrationTest` (Testcontainers, la aplicación entera):
    - criterio 1: sin token, 200 con los 8 nombres de la spec en orden y un `id` en cada uno;
    - criterio 2: con `Authorization: Bearer token-caducado-o-roto`, también 200.
- Verificar: `./mvnw -Dtest='CategoryControllerTest,CategoryApiIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 4. Documentación

- Ficheros:
  - `AGENTS.md`, "Estado de implantación": en la línea del catálogo, `categoryExists` y `GET /api/v1/categories` son reales; los departamentos siguen pendientes del issue #43.
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`: el catálogo de categorías, el endpoint público y `categoryExists`.
  - La spec pasa a `estado: implementada`.
- Verificar: `./mvnw -B verify`.
- [x] Hecho

### 5. Revisión y PR

- Lanzar el subagente `spec-verifier` con `docs/specs/identity/004-catalogo-de-categorias/spec.md`, y después `/code-review` sobre el diff de esta rama respecto a la del PR #66.
- Preparar el texto del PR con la plantilla del repositorio, `Closes #22` y estas notas:
  - para Fernando: ya puede validar el `categoryId` (deuda D-04);
  - para José: `departmentOf` sigue vacío hasta el issue #43;
  - para el frontend: el endpoint es público.
  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 477, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-27)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterio 1 → `CategoryRepositoryIntegrationTest` (orden en la base de datos) y `CategoryApiIntegrationTest` (sin token)
  - Criterio 2 → `CategoryApiIntegrationTest` (con un token mal formado y con uno caducado)
  - Criterio 3 → `DatabaseCatalogServiceIntegrationTest`
  - Criterio 4 → `DatabaseCatalogServiceIntegrationTest`
  - Criterio 5 → `CategoryRepositoryIntegrationTest`
  - Criterio 6 → `git grep`, `ModularityTests` y `./mvnw -B verify`
- [x] `docs/api/openapi.json`: todavía no existe (issue #39). No aplica.
- [x] `workspace.dsl` y ADR: no cambian. La excepción a la paginación de ADR-0008 queda anotada en la spec.

## ¿Qué haría fallar esto?

- **El orden alfabético depende de la ordenación de PostgreSQL.** Con otra configuración regional, los nombres acentuados podrían cambiar de sitio. Se detecta con el test del orden exacto contra `postgres:16`, la misma imagen de `docker compose`.
- **Un `@SpringBootTest` de otro módulo que simule `CatalogService` y dependa de la provisional:** hoy no hay ninguno, porque el PR #66 acaba de crearla. Se detecta con la suite completa.
- **Fusionar este PR antes que los PR #65 o #66:** su diff arrastraría sus commits. Se avisa en el PR.

## Riesgos y notas

- La migración inserta datos reales en todos los entornos. Si el issue #43 cambia la lista, lo hará con el endpoint de administración o con una migración nueva, nunca editando esta.
- Las bases de datos locales que ya tengan las migraciones anteriores solo reciben la nueva al arrancar (`out-of-order` está activado), sin recrearlas.
- Cambios del build respecto al plan, tras `/code-review`:
  - El listado no está en `DatabaseCatalogService`, sino en `CategoryQueryService`. Si el controlador dependiera de la implementación de la fachada, un `@SpringBootTest` de otro módulo que simule `CatalogService` (como pide `AGENTS.md`) no arrancaría. Lo comprueba `CatalogServiceMockedIntegrationTest`.
  - `DatabaseCatalogService` deja de ser pública: solo se usa a través de la interfaz.
- Hallazgos de `/code-review` que se dejan como están:
  - La lista sin envoltorio `{items}`: es la excepción a ADR-0008 que decidió Ignacio en la spec.
  - El orden depende de la ordenación de PostgreSQL: ya está en "¿Qué haría fallar esto?". Si algún día se despliega con otra ordenación, se fija con un `COLLATE` en la consulta.
  - El nombre único no se repite con otras mayúsculas o acentos: lo decide el issue #43, como dice la spec.
