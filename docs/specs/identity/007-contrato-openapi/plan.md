# Plan · identity/007 · Test de contrato OpenAPI

Spec: [spec.md](spec.md) · Issue: #39 (`Closes #39`) · Rama: `test/openapi-contract`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

La rama sale de `develop` e incluye el PR #94 (departamentos), ya fusionado.

Ficheros:

- **`shared/web/` (P1):** nuevo `OpenApiConfiguration.java`.
- **`identity/web/` (P1):** `AuthController`, `CategoryController` y `DepartmentController` marcan sus endpoints públicos.
- **Tests, en `src/test/java/com/urbanpulse/backend/`:**
  - nuevos: `OpenApiSnapshot.java` (la lógica de la instantánea), `OpenApiSnapshotTest.java`, `OpenApiContractTest.java` y `OpenApiDescriptionIntegrationTest.java`;
  - se mantiene sin cambios `OpenApiDocsIntegrationTest`, la regresión del PR #88.
- **Nuevo:** `docs/api/openapi.json`, la primera instantánea.

### 0. Línea base

- Comprobar que la rama tiene el PR #94 y ejecutar la suite desde cero: hace falta `clean`, porque `target/` puede tener ficheros de recursos viejos.
- Verificar: `./mvnw -B clean verify`.
- [x] Hecho

### 1. Descripción de la API y endpoints públicos

- Ficheros:
  - `shared/web/OpenApiConfiguration.java`: un bean `OpenAPI` con:
    - `info`: título `UrbanPulse API` y versión `v1`;
    - el esquema `bearerAuth` (`http`, `bearer`, `JWT`) en `components.securitySchemes`;
    - el requisito global `security: [{bearerAuth: []}]`.
  - `identity/web/AuthController.java`: `@SecurityRequirements` (vacío) en `register` y `login`.
  - `identity/web/CategoryController.java` y `DepartmentController.java`:
    - `@SecurityRequirements` en el listado y en el `GET` por id;
    - `@Parameter(description = ...)` en `includeInactive`, que explica que `true` pide un token de `ADMIN` (supuesto de la spec).
- Test que lo demuestra: `OpenApiDescriptionIntegrationTest` (`@SpringBootTest` + `TestcontainersConfiguration`, con `jsonPath` sobre `/v3/api-docs`).
  - Criterio 5:
    - título y versión;
    - el esquema `bearerAuth` y el requisito global;
    - `security: []` en los 6 endpoints públicos;
    - sin `security` propia (así se aplica la global) en `GET /api/v1/users/me`, `POST /api/v1/incidents` y `POST /api/v1/categories`.
  - Criterio 6: lo sigue cubriendo `OpenApiDocsIntegrationTest`.
- Verificar: `./mvnw -Dtest='OpenApiDescriptionIntegrationTest,OpenApiDocsIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 2. La instantánea: comparar, regenerar y fallar sin ella

- Ficheros (solo tests):
  - `OpenApiSnapshot.java`: clase de test sin Spring, para poder probarla sola.
    - `normalize(String json)`: parsea el JSON y lo escribe con las claves ordenadas, sangría de 2 espacios, `\n` como fin de línea (también en Windows) y un salto de línea final.
    - `verify(Path snapshot, String actual, boolean update)`:
      - con `update`, escribe `normalize(actual)` y termina;
      - sin el fichero, falla con el mensaje de cómo generarlo;
      - si no, compara `normalize(contenido del fichero)` con `normalize(actual)`. Así compara el contenido y no el formato, y AssertJ enseña el diff línea a línea con el mensaje de cómo regenerar.
  - `OpenApiContractTest.java`: descarga `/v3/api-docs` con MockMvc y llama a `OpenApiSnapshot.verify(Path.of("docs/api/openapi.json"), json, Boolean.getBoolean("updateSnapshot"))`.
  - `docs/api/openapi.json`: se genera con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.
- Test que lo demuestra:
  - `OpenApiSnapshotTest` (unitario, con `@TempDir`):
    - criterio 1: con el mismo contenido en otro formato (otro orden de claves, CRLF, sin sangría), pasa;
    - criterio 2: con un campo, un endpoint o un parámetro de más o de menos, falla con un mensaje que contiene `-DupdateSnapshot=true`;
    - criterio 3: con `update`, escribe el fichero; dos escrituras dan los mismos bytes, sin `\r` y con salto de línea final;
    - criterio 4: sin el fichero y sin `update`, falla con el mensaje y no crea el fichero.
  - `OpenApiContractTest`, con la instantánea recién generada, pasa (criterio 1 de punta a punta).
  - Comprobación manual del criterio 2 de punta a punta: cambiar a mano una línea de `openapi.json`, ver que el test falla y deshacer el cambio. También se comprueba que surefire pasa `-DupdateSnapshot` al test y que regenerar dos veces seguidas no deja diff en git.
- Verificar: `./mvnw -Dtest='OpenApiSnapshotTest,OpenApiContractTest' test`, `git diff --exit-code docs/api/openapi.json` tras regenerar otra vez, y `./mvnw -B verify`.
- [x] Hecho

### 3. Guía y documentación

- Ficheros:
  - `docs/api/README.md`:
    - el comando con `./mvnw`;
    - el test falla si falta el fichero;
    - un conflicto en `openapi.json` se resuelve trayendo `develop` y regenerando, nunca a mano.
  - `.agents/skills/testing/reference.md`: la sección "Contrato" remite al test real y corrige el esqueleto: usa `TestcontainersConfiguration` y falla sin instantánea, no la crea.
  - `.agents/skills/backend-module/SKILL.md` (y `references/examples.md` si hace falta): un endpoint público se marca con `@SecurityRequirements`; sin nada, sale protegido en el contrato. Si el PR cambia la API, regenera la instantánea.
  - Después, `bash .agents/scripts/sync-claude.sh`.
  - `AGENTS.md`: la línea "Pendiente: `OpenApiContractTest`" pasa a "implantado", con el comando para regenerar. También se actualizan las menciones a #39 en "Tests" y en "Mapa del repositorio" (`openapi.json` "aún no existe").
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`.
  - La spec pasa a `estado: implementada`.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --porcelain .claude` (sin cambios pendientes después de añadirlos) y `./mvnw -B verify`.
- [x] Hecho

### 4. Revisión y PR

- Lanzar el subagente `spec-verifier` con la spec y, después, `/code-review` sobre el diff respecto a `develop`.
- Preparar el texto del PR con `Closes #39` y unas notas finales breves: desde este PR, quien cambie la API tiene que regenerar `openapi.json`.

  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 725, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-28)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterios 1 a 4 → `OpenApiSnapshotTest`, y 1 también `OpenApiContractTest`
  - Criterio 5 → `OpenApiDescriptionIntegrationTest`
  - Criterio 6 → `OpenApiDocsIntegrationTest`
  - Criterio 7 → `ModularityTests` y `./mvnw -B verify`
- [x] `docs/api/openapi.json`: creado y regenerado sin diff.
- [x] `workspace.dsl` y ADR: no cambian. Se aplica ADR-0008 tal como está.

## ¿Qué haría fallar esto?

- **Una salida de springdoc que cambie entre ejecuciones** (orden de claves o de elementos): el test fallaría sin que nadie cambie nada. JSONAssert compara sin mirar el orden de las claves y `normalize()` las ordena al escribir, y el paso 2 comprueba que regenerar dos veces no deja diff. Si algún array saliera en distinto orden, se para y se replantea.
- **`servers` con la URL de la petición:** springdoc la rellenaría con la de MockMvc (`http://localhost`). Se fija a `/` en `OpenApiConfiguration` para que no dependa del entorno.
- **Surefire no pasa `-DupdateSnapshot` al test:** el comando no regeneraría nada. Lo comprueba el paso 2.
- **Fin de línea en Windows:** se escribe siempre `\n` y se compara el contenido, así que regenerar en Windows no deja diff.

## Riesgos y notas

- Desde que se fusione, todos los PR que cambien la API tocan `openapi.json`. Se avisa por el grupo con el comando para regenerar.
- Cambios durante el build:
  - `OpenApiSnapshot.verify` compara con JSONAssert (`STRICT`, de `spring-boot-starter-test`) en lugar de con el diff de texto de AssertJ. Compara igual por contenido, y su mensaje dice la ruta JSON de cada diferencia (`info.version`, `paths./api/v1/...`), que en un fichero de 29 KB se lee mejor que dos textos enteros.
  - Tras `/code-review`: `servers` fijo a `/` (springdoc ponía la URL de la petición, `http://localhost`, que depende del entorno) y fuera `writer-with-order-by-keys`, que no hacía falta: `normalize()` ya ordena las claves y JSONAssert no mira su orden. `.gitattributes` fija LF para `openapi.json` y `docs/api/README.md` avisa de que regenerar necesita Docker (sugerencias de `spec-verifier`).
  - Se deja como está, del `/code-review`:
    - **Comparar también el formato del fichero:** la spec decide comparar por contenido. Un fichero editado a mano se normaliza en la siguiente regeneración.
    - **Seguridad opcional en los listados:** es un supuesto aprobado de la spec.
    - **Un test que llame sin token a cada endpoint `security: []`:** necesita parámetros y cuerpos de cada endpoint. Lo cubren los tests de cada controlador.
    - **Juntar las tres clases de test de OpenAPI:** comparten contexto, así que no cuesta tiempo, y `OpenApiDocsIntegrationTest` es la regresión del PR #88.
  - Comprobado en el paso 2: sin instantánea falla; surefire pasa `-DupdateSnapshot`; tres regeneraciones, una de ellas tras `clean`, dan el mismo fichero byte a byte; y un cambio a mano en `openapi.json` hace fallar el test.
- Los PR abiertos de otros bloques que añaden endpoints (por ejemplo, los de urbancontext) fallarán en el CI hasta regenerar. Es lo esperado: se arregla con un comando.
