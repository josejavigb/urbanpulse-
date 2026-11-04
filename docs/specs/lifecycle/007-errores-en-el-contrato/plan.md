# Plan · 007 · Errores de lifecycle en el contrato OpenAPI

Spec: [spec.md](spec.md)

## Pasos

### 1. Test del contrato de errores (en rojo)

- Ficheros: `src/test/java/com/urbanpulse/backend/lifecycle/web/LifecycleOpenApiErrorsIntegrationTest.java` (nuevo; `@SpringBootTest` + `@AutoConfigureMockMvc` + `TestcontainersConfiguration`, como `OpenApiDescriptionIntegrationTest`).
- Qué comprueba, para cada una de las 16 operaciones, contra `/v3/api-docs`:
  - los códigos de error documentados son exactamente los de la tabla de la spec (ni más ni menos), y el 200 sigue presente;
  - cada error tiene `content["application/problem+json"].schema.$ref = #/components/schemas/ProblemDetail`;
  - su `description` nombra cada `code` de la tabla;
  - existe `components.schemas.ProblemDetail`.
- Test que lo demuestra: el propio test, que falla ahora porque las operaciones solo tienen 200 (criterio 1).
- Verificar: `./mvnw -Dtest=LifecycleOpenApiErrorsIntegrationTest test` → rojo.
- [x] Hecho

### 2. Errores de los cambios de estado (operaciones 1 a 8)

- Ficheros: `src/main/java/com/urbanpulse/backend/lifecycle/web/IncidentLifecycleController.java`.
- Test que lo demuestra: `LifecycleOpenApiErrorsIntegrationTest`, con las operaciones 1 a 8 en verde; `IncidentLifecycleControllerTest` sin cambios y en verde (criterio 2).
- Verificar: `./mvnw -Dtest='LifecycleOpenApiErrorsIntegrationTest,IncidentLifecycleControllerTest' test` (de las 16 operaciones, en verde solo las 1 a 8).
- [x] Hecho

### 3. Errores de asignación y prioridad (operaciones 9, 10, 13 y 14)

- Ficheros: `lifecycle/web/AssignmentController.java` y `lifecycle/web/PriorityController.java`.
- Test que lo demuestra: `LifecycleOpenApiErrorsIntegrationTest` (9, 10, 13 y 14), `AssignmentControllerTest` y `PriorityControllerTest`, estos dos sin cambios.
- Verificar: `./mvnw -Dtest='LifecycleOpenApiErrorsIntegrationTest,AssignmentControllerTest,PriorityControllerTest' test`.
- [x] Hecho

### 4. Errores de avisos y preferencias (operaciones 11, 12, 15 y 16)

- Ficheros: `lifecycle/web/NotificationController.java` y `lifecycle/web/NotificationPreferenceController.java`.
- Test que lo demuestra: `LifecycleOpenApiErrorsIntegrationTest` entero en verde, y los tests `Notification*ControllerTest` y `Notification*ControllerAuthenticationTest` sin cambios.
- Verificar: `./mvnw -Dtest='LifecycleOpenApiErrorsIntegrationTest,Notification*Test' test`.
- [x] Hecho

### 5. Revisar el esquema `ProblemDetail` generado

- Ficheros: ninguno, salvo que haga falta corregir algo.
- Qué se mira: el componente que genera springdoc a partir de `org.springframework.http.ProblemDetail` (`type`, `title`, `status`, `detail`, `instance` y cómo sale `properties`). Si sale vacío o engañoso, **paro y lo consulto**, porque el supuesto `[CONFIRMADO]` de la spec no se cumpliría.
- Verificar: `./mvnw -Dtest=OpenApiContractTest test` en rojo con el diff esperado; reviso la parte de `components.schemas.ProblemDetail`.
- [x] Hecho

### 6. Corregir los errores comunes de las specs 001 a 005 y documentar el 400

- Ficheros: `docs/specs/lifecycle/001-cambios-de-estado/spec.md` a `005-correo/spec.md` (solo el párrafo de errores comunes o el que sigue a la tabla del contrato), los cinco controladores (400 `MALFORMED_REQUEST` donde el código lo produce, con la misma anotación que los demás), `LifecycleOpenApiErrorsIntegrationTest` y la tabla de esta spec.
- Test que lo demuestra: `LifecycleOpenApiErrorsIntegrationTest` con el 400 en las 15 operaciones que lo producen (criterio 1), los tests de `lifecycle.web` sin cambios (criterio 2) y la revisión de las frases cambiadas (criterio 4).
- Verificar: `./mvnw -Dtest='LifecycleOpenApiErrorsIntegrationTest,*ControllerTest,*ControllerAuthenticationTest' test`.
- [x] Hecho

### 7. Integrar develop y regenerar la instantánea (último paso)

- Requisito: la #152 está fusionada en `develop`. Si no lo está, no se regenera; se avisa y se espera.
- Ficheros: `docs/api/openapi.json`.
- Comandos: `git fetch origin`, `git merge origin/develop` (merge, nunca rebase) y `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.
- Test que lo demuestra: `OpenApiContractTest` en verde, y en el diff de `openapi.json` solo cambian las respuestas de `lifecycle` y aparece `ProblemDetail` (criterio 3).
- Verificar: `./mvnw -Dtest=OpenApiContractTest test`.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1413, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`. Tras integrar la #154: `OpenApiContractTest`, `ModularityTests` y los tests de `lifecycle`, `Tests run: 500, Failures: 0, Errors: 0`
- [x] Frontend: `cd frontend && npm ci && npm run lint && npm run build && npm test` en verde (regenera los tipos de `src/api/generated`, que no se suben); `src/features/urbancontext/generated/api.d.ts` sin cambios tras `npm run generate:urban-context`: verificado en el CI
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `LifecycleOpenApiErrorsIntegrationTest`
  - Criterio 2 → los tests existentes de `lifecycle.web` y `lifecycle`, sin cambios y en verde (`./mvnw -B verify`)
  - Criterio 3 → `OpenApiContractTest`
  - Criterio 4 → revisión de las frases cambiadas en las specs 001 a 005 (`spec-verifier`)
- [x] `docs/api/openapi.json` regenerado, si cambió el contrato (paso 7)
- [x] `workspace.dsl` y ADR actualizados, si cambió la estructura: no aplica
- [x] `CHANGELOG.md` `[Unreleased]`, spec en `estado: implementada` y fila 007 en `docs/specs/lifecycle/README.md`

## ¿Qué haría fallar esto?

- Que anotar errores haga desaparecer el 200 generado → lo detecta `LifecycleOpenApiErrorsIntegrationTest`, que exige el 200.
- Que se cuele un error de más o de menos respecto a la tabla de la spec → el mismo test compara conjuntos exactos.
- Que el cambio afecte al comportamiento → no se toca ningún servicio ni firma; los tests existentes deben seguir en verde sin editarlos.
- Conflicto en `openapi.json` con la #152 → se regenera solo después de fusionarla, y siempre con el comando, nunca a mano.
- Que los tipos del frontend dejen de compilar porque cambian los tipos de error de las operaciones → `npm run build` y `npm test`.

## Riesgos y notas

- Desviación en el paso 2: al declarar errores con `@ApiResponse`, springdoc deja de generar el 200. Cada método anota también `@ApiResponse(responseCode = "200", description = "OK")` sin `content`, y así el 200 queda idéntico al de antes (`*/*` con el tipo de retorno).
- Paso 5: el esquema generado tiene `type`, `title`, `status`, `detail`, `instance` y un `properties` ficticio; `code`, `requestId` y `errors[]` llegan en el nivel raíz sin nombre en el esquema. Aceptado y registrado en la decisión 2 de la spec y en D-L19, a la espera de un esquema común en `shared`.
- Solo se tocan `lifecycle.web` y el test nuevo, más la instantánea y los docs de esta spec.
