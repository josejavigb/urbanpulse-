---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: []                  # transversal: no cierra ningún RF, da el formato de error de ADR-0008 a todos los endpoints
autor: Ignacio
fecha: 2026-10-26
---

# 002 · Errores ProblemDetail y cabecera `X-Request-ID`

Issue: #40

## Objetivo

ADR-0008 fija un formato de error común para toda la API, pero no existe ningún manejador. Hoy cada error sale con el cuerpo por defecto de Spring:

- Sin `code` ni `requestId`.
- La validación devuelve 400 en vez de 422.
- Las excepciones de dominio llevan un `@ResponseStatus` provisional: P2 tiene 7 (deuda D-01).

Esta spec añade, en el módulo `shared` que mantiene P1:

- Una excepción de dominio base.
- El manejador que traduce cualquier error a ProblemDetail.
- La cabecera `X-Request-ID`.

También migra a la excepción base las excepciones que ya existen. Así el frontend y los demás bloques pueden decidir qué hacer según el `code` desde ya.

## Alcance

- Incluye:
  - `shared.DomainException`, la excepción base con estado HTTP, `code` y mensaje. Va en el paquete raíz de `shared` para que otros módulos puedan extenderla (ADR-0003).
  - Un manejador `@RestControllerAdvice` en un subpaquete interno de `shared`, que extiende `ResponseEntityExceptionHandler` y responde siempre en ProblemDetail (`application/problem+json`).
  - Un filtro de `X-Request-ID` en el mismo subpaquete interno: genera o propaga el identificador, lo devuelve en la respuesta y lo añade al MDC. El patrón de log de `application.yml` lo muestra.
  - **Código de P2 (incidents), declarado para que lo revise fernando:**
    - Las 6 excepciones de `incidents` pasan a extender `DomainException`, sin `@ResponseStatus`.
    - `IncidentNotFoundException`, `InvalidStatusTransitionException`, `AttachmentNotFoundException`, `AttachmentTypeNotAllowedException`, `IncidentNotAcceptingAttachmentsException` e `IncidentNotAcceptingCommentsException` mantienen su código y su estado HTTP.
    - En los tests de P2 que esperan 400 (14 aserciones en 6 ficheros: 12 con `isBadRequest()` y 2 de `CommentIntegrationTest` que comparan el estado con `400`):
      - Las de validación pasan a **422** y comprueban `code = VALIDATION_ERROR`.
      - Las de petición mal formada siguen en **400** y comprueban `code = MALFORMED_REQUEST`.
      - Ninguna se debilita: todas ganan la comprobación del `code`.
  - **Código de P1 en `shared`:** `PageCursor.InvalidPageTokenException` pasa a extender `DomainException`, sin `@ResponseStatus`.
  - **Documentación:**
    - `AGENTS.md` ("Estado de implantación").
    - Skills `backend-module` (el ejemplo del manejador y el paquete de `DomainException`) y `testing` (cómo comprobar un ProblemDetail).
    - `docs/specs/incidents/deuda-tecnica.md`: la D-01 pasa a cerrada, declarado para P2.
    - `CHANGELOG.md`.
- Fuera de alcance:
  - 401 y 403: llegan con el usuario autenticado y los roles (#41 y #42), que usarán esta misma excepción base.
  - La instantánea OpenAPI del formato de error (#39).
  - `IllegalArgumentException` en `Incident.report`. Solo puede salir si otro módulo llama a la fachada con datos que la API ya habría rechazado, y seguirá dando 500 `INTERNAL_ERROR`.
  - Traducir los mensajes de Bean Validation: `errors[].message` usa el mensaje por defecto de cada restricción.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dada una `DomainException` (por ejemplo, `IncidentNotFoundException`), cuando se lanza desde un endpoint, entonces la respuesta:
   - tiene su estado HTTP (404) y `Content-Type: application/problem+json`;
   - y un cuerpo con `status`, `title`, `detail` (el mensaje de la excepción), `instance` (la ruta pedida), `code` (`INCIDENT_NOT_FOUND`) y `requestId`.
2. Dado un cuerpo JSON que incumple Bean Validation (por ejemplo, `POST /api/v1/incidents` sin `title`), cuando se envía, entonces responde **422** con `code = VALIDATION_ERROR` y un `errors[]` con un elemento `{ field, message }` por cada campo incumplido (`field = "title"`).
3. Dado un parámetro de la URL que incumple su restricción (`pageSize=0`, `pageSize=101` o `reporter=otro`), cuando se pide el listado, entonces responde **422** con `code = VALIDATION_ERROR` y `errors[]` con el nombre del parámetro en `field`.
4. Dada una petición que no se puede interpretar, entonces responde **400** con `code = MALFORMED_REQUEST`. Los casos son:
   - un JSON roto;
   - un valor de tipo incorrecto (`GET /api/v1/incidents/abc`, o `locationSource` con un valor que no existe);
   - un parámetro obligatorio ausente (`GET /api/v1/incidents` sin `reporter`).
5. Dado un `pageToken` que no se puede decodificar, entonces responde **400** con `code = INVALID_PAGE_TOKEN`.
6. Dada una excepción no prevista dentro de un endpoint, entonces responde **500** con `code = INTERNAL_ERROR` y un `detail` genérico.
   - El cuerpo no incluye ni el mensaje, ni la clase, ni la traza de la excepción.
   - El error queda en el log con su traza y su `requestId`.
7. Dados los errores propios de Spring MVC, entonces responden en ProblemDetail con su estado y un `code`:
   - una ruta que no existe → 404 `NOT_FOUND`;
   - un método no admitido → 405 `METHOD_NOT_ALLOWED`;
   - un `Content-Type` no admitido → 415 `UNSUPPORTED_MEDIA_TYPE`;
   - un adjunto demasiado grande → 413 `PAYLOAD_TOO_LARGE`.
8. `X-Request-ID`:
   - Dada una petición sin `X-Request-ID`, entonces la respuesta trae la cabecera `X-Request-ID` con un UUID nuevo, y es el mismo valor que el `requestId` del cuerpo cuando hay error.
   - Dada una petición con un `X-Request-ID` válido (de 1 a 64 caracteres de `A-Z a-z 0-9 . _ -`), entonces la respuesta devuelve ese mismo valor.
   - Dado un `X-Request-ID` no válido (vacío, demasiado largo o con otros caracteres), entonces se descarta y se genera uno nuevo.
   - Durante la petición, el identificador está en el MDC con la clave `requestId`, y al terminar se borra.
9. Dadas las 7 excepciones de dominio existentes, entonces todas extienden `DomainException`, ninguna lleva `@ResponseStatus`, y cada una responde con el mismo estado HTTP y el mismo `code` que tenía. La tabla está en "Contrato".
10. Cuando se ejecuta `ModularityTests`, entonces pasa: los demás módulos usan `DomainException` del paquete raíz de `shared`, y el manejador y el filtro quedan en un subpaquete interno que nadie más usa.
11. Cuando se ejecuta `./mvnw -B verify`, entonces todos los tests pasan y ninguno se ha borrado, desactivado ni debilitado.

## Contrato (ADR-0008)

No cambia ninguna ruta. Cambia el **cuerpo de todos los errores**, que pasa a ser este:

```json
{
  "type": "about:blank",
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "La petición tiene datos no válidos",
  "instance": "/api/v1/incidents",
  "code": "VALIDATION_ERROR",
  "requestId": "6f1c2b0e-3a51-4d0c-9a7e-0b2f8c1d4e5a",
  "errors": [
    { "field": "title", "message": "must not be blank" }
  ]
}
```

`errors` solo aparece con `VALIDATION_ERROR`.

Códigos:

| Código | Estado | Cuándo | Origen |
|---|---|---|---|
| `VALIDATION_ERROR` | 422 | Bean Validation en el cuerpo o en los parámetros | manejador |
| `MALFORMED_REQUEST` | 400 | JSON roto, tipo incorrecto, parámetro obligatorio ausente | manejador |
| `INVALID_PAGE_TOKEN` | 400 | `pageToken` que no se puede decodificar | `shared` |
| `NOT_FOUND` | 404 | Ruta que no existe | manejador |
| `METHOD_NOT_ALLOWED` | 405 | Método no admitido en la ruta | manejador |
| `PAYLOAD_TOO_LARGE` | 413 | Adjunto por encima del límite | manejador |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | `Content-Type` no admitido | manejador |
| `INTERNAL_ERROR` | 500 | Cualquier excepción no prevista | manejador |
| `INCIDENT_NOT_FOUND` | 404 | Sin cambios | P2 |
| `ATTACHMENT_NOT_FOUND` | 404 | Sin cambios | P2 |
| `INVALID_STATUS_TRANSITION` | 409 | Sin cambios | P2 |
| `INCIDENT_NOT_ACCEPTING_ATTACHMENTS` | 409 | Sin cambios | P2 |
| `INCIDENT_NOT_ACCEPTING_COMMENTS` | 409 | Sin cambios | P2 |
| `ATTACHMENT_TYPE_NOT_ALLOWED` | 422 | Sin cambios | P2 |

Cualquier otro error de Spring MVC que no esté en la tabla lleva como `code` el nombre de su estado HTTP (por ejemplo, `NOT_ACCEPTABLE`).

```java
// shared/DomainException.java (API pública de shared)
public abstract class DomainException extends RuntimeException {
    protected DomainException(HttpStatus status, String code, String message) { ... }
    public HttpStatus status() { ... }
    public String code() { ... }
}
```

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios de esquema.

## Impacto en otros módulos

- **P2 (incidents):** sus 6 excepciones extienden `DomainException`, y sus tests de 400 pasan a 422 o comprueban `MALFORMED_REQUEST`, según el caso. Se cierra su deuda D-01. Lo revisa fernando.
- **P3 (lifecycle):** los 409 `INVALID_STATUS_TRANSITION` y 422 `VALIDATION_ERROR` de su spec 001 ya salen en el formato definitivo. Sus excepciones nuevas extenderán `DomainException`.
- **Frontend:** todos los errores llegan como ProblemDetail con `code`. La interfaz decide según el `code`, nunca según el texto (ADR-0008 y ADR-0012).
- **Todos:** cada excepción de dominio nueva extiende `DomainException`. No se usa `@ResponseStatus` ni se construyen respuestas de error a mano.

## Supuestos

- `[CONFIRMADO]` Las 7 excepciones de dominio son las de los PR #50, #53 y #54 de fernando, más las 2 que ya están en `develop`. La implementación empieza cuando esos PR se fusionen (decisión de P1).
- `[CONFIRMADO]` Toda regla de validación incumplida da **422**, en el cuerpo o en la URL. **400** queda para lo que no se puede ni interpretar (decisión de P1, siguiendo ADR-0008).
- `[CONFIRMADO]` La migración de las excepciones y de los tests de P2 va en este PR, declarada para su dueño (decisión de P1). Sin ella, el CI de este PR fallaría en los tests de P2 que esperan 400.
- `[CONFIRMADO]` `DomainException` va en el paquete raíz de `shared`. Un subpaquete como `shared.error` sería interno para Spring Modulith, y `ModularityTests` fallaría en cuanto `incidents` lo usara. Así se aparta de los comentarios provisionales de P2, que decían `shared/error`.
- `[CONFIRMADO]` `DomainException` recibe el `HttpStatus`, como en el ejemplo de la skill `backend-module`. Es lo más sencillo: las excepciones de P2 ya dependen de `spring-web` por el `@ResponseStatus`.
- `[INFERIDO]` En Spring Boot 4, `ResponseEntityExceptionHandler` ya genera ProblemDetail para los errores de Spring MVC, incluidos `HandlerMethodValidationException` (parámetros) y `MaxUploadSizeExceededException` (413). Solo hay que sobrescribir los métodos que cambian el estado (422) o añadir el `code`. Se comprueba en el primer paso del plan.
- `[INFERIDO]` `@WebMvcTest` carga los `@RestControllerAdvice` y los filtros, así que los tests web de P2 ven el manejador sin cambiar su configuración. Se comprueba en el plan.

## Preguntas abiertas

Ninguna.
