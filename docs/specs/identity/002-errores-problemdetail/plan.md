# Plan · identity/002 · Errores ProblemDetail y cabecera `X-Request-ID`

Spec: [spec.md](spec.md) · Issue: #40 (`Closes #40`) · Rama: `feature/problemdetail-errors`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

Ficheros nuevos de `shared` (P1):

- `shared/DomainException.java`: API pública.
- `shared/web/ApiExceptionHandler.java` y `shared/web/RequestIdFilter.java`: internos.
- En los tests, `shared/web/ErrorTestController.java`: un controlador solo de test que lanza cada tipo de error, para probar el manejador sin depender de los endpoints de otros bloques.

### 0. Línea base, después de los PR de P2

- Esperar a que estén fusionados en `develop` los PR #50, #52, #53 y #54 (supuesto 1), y traer `develop` a esta rama.
- Volver a contar las excepciones con `@ResponseStatus` y las aserciones `isBadRequest()` de los tests. Si han cambiado respecto a la spec (7 y 12), se actualiza la spec antes de seguir.
- Ejecutar `./mvnw -B verify` para saber de qué estado partimos.
- Spec en `estado: aprobada`.
- Verificar: `./mvnw -B verify` y `git grep -n "@ResponseStatus" -- src/main`.
- [x] Hecho

### 1. `DomainException` y el manejador de los errores de dominio y de Spring

- Ficheros:
  - `shared/DomainException.java`: abstracta, con `status()`, `code()` y el mensaje.
  - `shared/web/ApiExceptionHandler.java`:
    - Es un `@RestControllerAdvice` que extiende `ResponseEntityExceptionHandler`.
    - `@ExceptionHandler(DomainException.class)` construye el ProblemDetail con el estado, `detail` y `code` de la excepción.
    - Sobrescribe `handleExceptionInternal`, el punto por el que pasan todos los errores de Spring, para añadir `code` e `instance`.
    - El `code` de los errores de Spring sale de una tabla explícita. No se usa el nombre de `HttpStatus` para el 413 ni el 422, porque en Spring 7 se llaman `CONTENT_TOO_LARGE` y `UNPROCESSABLE_CONTENT`, y la spec fija `PAYLOAD_TOO_LARGE` y `VALIDATION_ERROR`.
  - En los tests, `shared/web/ErrorTestController.java` y `shared/web/ApiExceptionHandlerTest.java` (`@WebMvcTest`).
- Test que lo demuestra:
  - Criterio 1: una `DomainException` de prueba da su estado, `application/problem+json`, `detail`, `instance` y `code`.
  - Criterio 7: una ruta que no existe da 404 `NOT_FOUND`, un método no admitido da 405 `METHOD_NOT_ALLOWED`, un `Content-Type` no admitido da 415 `UNSUPPORTED_MEDIA_TYPE`, y `MaxUploadSizeExceededException` da 413 `PAYLOAD_TOO_LARGE`.
  - Supuesto 7: `IncidentControllerTest`, de P2, ya ve el manejador sin cambiar su configuración. Se comprueba con su test de 404, que ahora también trae `code`.
- Verificar: `./mvnw -Dtest=ApiExceptionHandlerTest test` y después `./mvnw -B verify`. Las excepciones de P2 aún tienen su `@ResponseStatus` y la validación sigue en 400, así que sus tests no cambian.
- [x] Hecho

### 2. Migrar las 7 excepciones a `DomainException`

- Ficheros (declarado: los de `incidents` los revisa fernando):
  - `incidents/`: `IncidentNotFoundException`, `InvalidStatusTransitionException`, `AttachmentNotFoundException`, `AttachmentTypeNotAllowedException`, `IncidentNotAcceptingAttachmentsException` e `IncidentNotAcceptingCommentsException`.
  - `shared/PageCursor.java`: `InvalidPageTokenException`.
  - En cada una: extienden `DomainException(status, CODE, mensaje)`, y se quitan el `@ResponseStatus`, el comentario "Provisional" y su `code()` propio, que ahora se hereda con el mismo valor.
- Test que lo demuestra (criterio 9): en `ApiExceptionHandlerTest`, un test parametrizado con las 7 excepciones comprueba:
  - su estado y su `code` en la respuesta, que son los mismos de la tabla de la spec;
  - que ninguna clase lleva `@ResponseStatus`.
  - Además, los tests de P2 siguen en verde sin tocarlos, porque los estados no cambian.
- Verificar: `./mvnw -Dtest=ApiExceptionHandlerTest test`, `git grep -n "@ResponseStatus" -- src/main` sin resultados y después `./mvnw -B verify`.
- [x] Hecho

### 3. Validación en 422 y peticiones mal formadas en 400

- Ficheros:
  - `shared/web/ApiExceptionHandler.java`: sobrescribe `handleMethodArgumentNotValid` (cuerpo) y `handleHandlerMethodValidationException` (parámetros de la URL). Los dos responden 422 `VALIDATION_ERROR` con `errors[]` (`field`, `message`).
  - En la tabla de códigos, `MALFORMED_REQUEST` (400) para `HttpMessageNotReadableException`, `TypeMismatchException`, `MissingServletRequestParameterException` y `MissingServletRequestPartException`.
  - Tests de P2 (declarado para fernando): se revisan una a una las 14 aserciones de 400 de `IncidentControllerTest`, `IncidentApiIntegrationTest`, `IncidentListIntegrationTest`, `AttachmentControllerTest`, `CommentControllerTest` y `CommentIntegrationTest` (12 con `isBadRequest()` y 2 que comparan el estado con `400`; estas 2 no salieron en el recuento del paso 0 y se vieron al ejecutar la suite):
    - Las de validación (por ejemplo, `title` vacío, coordenadas fuera de rango, `pageSize=0` o `reporter=otro`) pasan a `isUnprocessableEntity()` y comprueban `code = VALIDATION_ERROR`.
    - Las de petición mal formada (JSON roto, `locationSource` desconocido, `pageSize=abc`, `reporter` ausente o `file` ausente) siguen en `isBadRequest()` y comprueban `code = MALFORMED_REQUEST`.
    - Las de `pageToken` siguen en 400 y comprueban `INVALID_PAGE_TOKEN`.
    - Ninguna pierde lo que ya comprobaba (por ejemplo, que no se guarda nada).
- Test que lo demuestra:
  - En `ApiExceptionHandlerTest`:
    - Criterio 2: un cuerpo no válido da 422 con un elemento de `errors[]` por cada campo incumplido.
    - Criterio 3: un parámetro fuera de rango da 422 con el nombre del parámetro en `field`.
    - Criterio 4: el JSON roto, el tipo incorrecto y el parámetro ausente dan 400 `MALFORMED_REQUEST`.
    - Criterio 5: un `pageToken` corrupto da 400 `INVALID_PAGE_TOKEN`.
  - Los tests de P2 actualizados.
- Verificar: `./mvnw -Dtest='ApiExceptionHandlerTest,IncidentControllerTest,AttachmentControllerTest,CommentControllerTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 4. Excepciones no previstas: 500 sin detalles

- Ficheros: `shared/web/ApiExceptionHandler.java`, con `@ExceptionHandler(Exception.class)`. Responde 500 `INTERNAL_ERROR` con un `detail` genérico y escribe el error en el log con su traza.
- Test que lo demuestra:
  - Criterio 6: `ErrorTestController` lanza una `IllegalStateException` con un mensaje "secreto". La respuesta es 500 `INTERNAL_ERROR` y el cuerpo no contiene ni el mensaje ni el nombre de la clase. Con `OutputCaptureExtension` se comprueba que el log sí tiene la traza.
  - Además, una `ResponseStatusException(HttpStatus.CONFLICT)` sigue dando 409. Así se comprueba que el manejador genérico no se come los errores que Spring ya sabe tratar.
- Verificar: `./mvnw -Dtest=ApiExceptionHandlerTest test` y después `./mvnw -B verify`.
- [x] Hecho

### 5. Filtro de `X-Request-ID`, MDC y `requestId` en el cuerpo

- Ficheros:
  - `shared/web/RequestIdFilter.java`: un `OncePerRequestFilter` que se ejecuta el primero.
    - Si la cabecera llega y es válida (`^[A-Za-z0-9._-]{1,64}$`), la usa; si no, genera un UUID.
    - Lo devuelve en la respuesta antes de seguir con la cadena, así que también llega cuando hay error.
    - Lo pone en el MDC (`requestId`) y lo borra en un `finally`.
  - `ApiExceptionHandler`: añade `requestId`, sacado del MDC, a todos los ProblemDetail.
  - `src/main/resources/application.yml`: `logging.pattern.level: "%5p [%X{requestId:-}]"`, para que cada línea de log lleve el identificador.
- Test que lo demuestra (criterio 8):
  - `RequestIdFilterTest` (unitario, con `MockFilterChain`):
    - sin cabecera, genera un UUID;
    - con una válida, la propaga;
    - con una vacía, de 65 caracteres o con caracteres no admitidos, genera otra;
    - durante la cadena el MDC tiene el valor, y al terminar está vacío, incluso si la cadena lanza una excepción.
  - En `ApiExceptionHandlerTest`: en una respuesta de error, el `requestId` del cuerpo es igual a la cabecera `X-Request-ID`. El log del 500 del paso 4 lleva ese mismo `requestId`.
- Verificar: `./mvnw -Dtest='RequestIdFilterTest,ApiExceptionHandlerTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 6. Documentación

- Ficheros:
  - `AGENTS.md`, "Estado de implantación": el manejador está implantado, y cada excepción de dominio extiende `shared.DomainException`, sin `@ResponseStatus`.
  - Skills, en `.agents/`:
    - `backend-module/SKILL.md`, regla 5: dónde está `DomainException` y cómo se crea una excepción.
    - `backend-module/references/examples.md`: el ejemplo del manejador con los paquetes reales (`shared` y `shared.web`).
    - `testing/SKILL.md` y `testing/reference.md`: cómo comprobar un ProblemDetail (`jsonPath("$.code")`) y que la validación es 422.
  - Regenerar `.claude/` con `bash .agents/scripts/sync-claude.sh`.
  - `docs/specs/incidents/deuda-tecnica.md` (declarado para P2): la D-01 pasa a "Cerrada".
  - `CHANGELOG.md`: en `Added`, el formato ProblemDetail y `X-Request-ID`; en `Changed`, que la validación pasa de 400 a 422.
- Test que lo demuestra:
  - La comprobación de `.claude/` del CI.
  - `git grep -n "Provisional: el" -- src/main` sin resultados.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --porcelain .claude` y el `git grep` anterior.
- [x] Hecho

### 7. Revisión final y PR

- `./mvnw -B verify` completo (criterios 10 y 11).
- Subagente `spec-verifier` con la ruta de la spec y, después, `/code-review` sobre el diff.
- Spec en `estado: implementada`.
- Texto del PR: lo preparo y tú lo abres desde la web contra `develop`, con `Closes #40`. Avisos:
  - a fernando, que revise las excepciones, sus tests y la D-01;
  - a P3 y al frontend, sobre el formato de error.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 402, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-26)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterio 1 → `ApiExceptionHandlerTest` (excepción de dominio de prueba)
  - Criterio 2 → `ApiExceptionHandlerTest` (cuerpo no válido) y los tests de validación del cuerpo de P2
  - Criterio 3 → `ApiExceptionHandlerTest` (parámetros) y `IncidentControllerTest.findMine_withInvalidParams_…`
  - Criterio 4 → `ApiExceptionHandlerTest` (mal formada) y los tests de P2 que siguen en 400
  - Criterio 5 → `ApiExceptionHandlerTest` y los tests de `pageToken` de P2
  - Criterio 6 → `ApiExceptionHandlerTest` (500 sin detalles y con el log)
  - Criterio 7 → `ApiExceptionHandlerTest` (404, 405, 415 y 413) y `AttachmentUploadLimitIntegrationTest`
  - Criterio 8 → `RequestIdFilterTest` y `ApiExceptionHandlerTest`
  - Criterio 9 → `ApiExceptionHandlerTest` (las 7 excepciones, parametrizado)
  - Criterio 10 → `ModularityTests`
  - Criterio 11 → `./mvnw -B verify`
- [x] `docs/api/openapi.json` regenerado, si cambió el contrato: no aplica, la instantánea aún no existe (#39).
- [x] `workspace.dsl` y ADR actualizados, si cambió la estructura: no aplica, se implanta ADR-0008 tal como está.

## ¿Qué haría fallar esto?

- **Los PR de P2 cambian antes de fusionarse** (más excepciones o tests de 400) → se detecta al recontar en el paso 0, y se actualiza la spec antes de tocar código.
- **El manejador genérico de `Exception` se come errores que deberían tener otro estado** (por ejemplo, `ResponseStatusException`) → lo detecta el test del 409 del paso 4.
- **Los nombres de `HttpStatus` en Spring 7** (`CONTENT_TOO_LARGE`, `UNPROCESSABLE_CONTENT`) no coinciden con los códigos de la spec → la tabla explícita del paso 1, y los tests comprueban el `code` exacto.
- **`@WebMvcTest` no carga el manejador o el filtro** (supuesto 7) → se detecta en el paso 1 con el test de 404 de P2. Si pasa, se añade un `@Import` común para los tests web y se avisa a P2.
- **`ModularityTests` falla porque otro módulo usa `shared.web`** → se detecta en cada `verify`. Nadie debe usarlo: solo lo cargan Spring y los tests de `shared`.
- **Cambiar una aserción de P2 de 400 a 422 sin que sea validación** → se revisa cada una contra la regla de la spec (criterios 2 a 4) y se anota en el PR cuál va a 422 y cuál se queda en 400, para que fernando lo compruebe.

## Riesgos y notas

- El `detail` de una `DomainException` es su mensaje, que se escribe en el servidor. `InvalidPageTokenException` incluye en él el token recibido, así que el `detail` repite lo que mandó el cliente. Es inofensivo, porque sale escapado en JSON y no es un dato sensible, pero no se debe copiar esa costumbre con datos personales.
- 401 y 403 no entran aquí: llegarán con los issues #41 y #42 como `DomainException` (o como errores del filtro de JWT), con el mismo formato.
- Cambios del build respecto al plan, tras `spec-verifier` y `/code-review`:
  - `ErrorTestController` va anidado en `ApiExceptionHandlerTest`, registrado con `@Import`, para que el escaneo de componentes de los `@SpringBootTest` no lo cargue.
  - Todos los 400 de Spring MVC se traducen a `MALFORMED_REQUEST` por su estado, en lugar de con una lista de excepciones.
  - Una excepción que todavía lleve `@ResponseStatus` conserva su estado, con el nombre del estado como `code`. Sin esto, el manejador genérico la convertiría en 500. Ocurre con las 2 excepciones de la rama `feature/search-duplicate-candidates` de P4. La regla sigue siendo extender `DomainException`.
  - Un fallo al validar el valor de retorno de un controlador da 500, no 422, porque no es culpa del cliente.
  - Una restricción a nivel de clase da un elemento de `errors[]` con `field` a `null`.
  - En `errors[].field` va el nombre que envía el cliente (`@RequestParam("page_size")`).
  - Todo 500 deja su traza en el log, también los que genera Spring.
  - `AttachmentUploadLimitIntegrationTest` (P2) comprueba también el `code` `PAYLOAD_TOO_LARGE` del 413 con el servidor real.
- Los errores que se lancen desde un filtro de servlet no pasan por el manejador: llegan a `/error` con el cuerpo de Spring Boot. Hoy no hay ninguno. Las specs que añadan filtros, como la autenticación de los issues #41 y #42, deben tenerlo en cuenta.
