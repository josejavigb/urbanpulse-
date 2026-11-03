---
estado: aprobada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF09, RF10, RF11, RF12, RF14]
autor: Jose Javier
fecha: 2026-11-03
---

# 007 · Errores de lifecycle en el contrato OpenAPI

Issue: #150 · ADR-0008 · Specs `lifecycle/001` a `005`

## Objetivo

Hoy, en `docs/api/openapi.json`, las 16 operaciones de `lifecycle` solo documentan la respuesta 200. Quien genere un cliente a partir del contrato no ve qué errores puede devolver cada acción. Esta spec documenta esos errores, con su cuerpo ProblemDetail, sin cambiar el comportamiento.

## Alcance

- Incluye: anotaciones `@ApiResponse` en los cinco controladores de `lifecycle.web`, la instantánea regenerada y la corrección de los errores comunes de las specs 001 a 005 para que cuadren con el código (decisión 6).
- Fuera de alcance: cambiar el comportamiento de los endpoints, tocar `shared` u otros bloques, y el 500 de `:start` (ver "Residuo").

## Criterios de aceptación

1. Dada cada operación de la tabla "Errores por operación", cuando se pide `/v3/api-docs`, entonces documenta exactamente esos códigos HTTP de error, incluido el 400 `MALFORMED_REQUEST` donde el código lo produce, cada uno con `application/problem+json` y el esquema `ProblemDetail`, y una descripción que nombra sus `code`.
2. Dada una operación de `lifecycle`, cuando se le pide algo que antes de esta spec daba error, entonces responde con el mismo código HTTP y el mismo `code` que antes: pasan sin cambios todos los tests existentes de `lifecycle`.
3. Dada la instantánea regenerada en `docs/api/openapi.json`, cuando se ejecuta `OpenApiContractTest`, entonces pasa. Solo cambian las respuestas de las rutas de `lifecycle` y aparece el componente `ProblemDetail`.
4. Dadas las specs 001 a 005, cuando se leen sus errores comunes, entonces el 403 `FORBIDDEN` solo se promete en las rutas que restringen el rol y el 400 `MALFORMED_REQUEST` aparece en las rutas donde el código lo produce, sin cambiar sus decisiones ni sus criterios.

## Decisiones

1. **Regla de inclusión [CONFIRMADO, #150].** Se documenta un error si su spec lo lista **y** el código lo produce. Antes, las specs 001 a 005 se corrigen para que cuadren con el código (decisión 6), así que, aparte de los errores genéricos (405, 415 y 500 del manejador), el único que el código produce y no se documenta es el 500 de "Residuo".
2. **Esquema [CONFIRMADO].** El cuerpo de error es `org.springframework.http.ProblemDetail`, declarado con `@Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class))` y solo en los controladores de `lifecycle`. El manejador ya responde con ese media type (`ApiExceptionHandlerTest`). Limitación: el esquema que genera springdoc incluye un campo `properties` que es ficticio (opcional, nunca llega en la respuesta real), mientras que `code`, `requestId` y `errors[]` llegan en el nivel raíz sin aparecer con nombre en el esquema. Por eso cada `description` nombra sus `code`. Se resuelve cuando `shared` publique un esquema común de error; queda registrado como D-L19.
3. **urbancontext no sirve de modelo.** `UrbanContextController` declara `@ApiResponses` sin `content`, así que springdoc asocia sus errores a `*/*` con el esquema de éxito `UrbanContextResponse`. Esta spec no lo copia y tampoco lo arregla, porque es de otro bloque. Se arreglaría con el esquema común de D-L19.
4. **El 401 lleva dos `code`:** `UNAUTHENTICATED` (sin token) e `INVALID_TOKEN` (token no válido), los que lanza `CurrentUserService`.
5. **El 404 de incidencia se documenta como `INCIDENT_NOT_FOUND`**, aunque las tablas de 001 y 004 no nombren el `code`: el estado está en la spec y el `code` es el que da el código.
6. **Corrección de las specs 001 a 005 [CONFIRMADO].** Cambio mínimo de texto en sus errores comunes, sin tocar decisiones ni criterios:
   - 001: la frase "Todas las rutas responden 401 sin sesión y 403 `FORBIDDEN` si el rol no corresponde" no se cumplía en GET `status-changes`, que pueden consultar los cuatro roles (nunca da 403; a un ciudadano que no es dueño le responde 404). Ahora el 403 solo se aplica a las rutas que restringen el rol. Las specs 002 a 005 no tenían esa generalización: sus rutas abiertas a cualquier usuario autenticado solo listan 401.
   - 001 a 005: una frase recoge el 400 `MALFORMED_REQUEST` (ADR-0008) que produce el manejador común cuando el `{id}` o `pageSize` no es un número, o el cuerpo falta o no se puede interpretar. La 004 ya lo listaba en `:set-priority`.

## Errores por operación

Leyenda: ✔ se documenta (en la spec, tras la decisión 6, y en el código); — la operación no lo produce.

| # | Operación | 400 | 401 | 403 | 404 | 409 | 422 |
|---|---|---|---|---|---|---|---|
| 1 | POST `/incidents/{id}:validate` | ✔ `MALFORMED_REQUEST` | ✔ `UNAUTHENTICATED`, `INVALID_TOKEN` | ✔ `FORBIDDEN` | ✔ `INCIDENT_NOT_FOUND` | ✔ `INVALID_STATUS_TRANSITION`, `INCIDENT_LOCKED` | ✔ `VALIDATION_ERROR` |
| 2 | POST `/incidents/{id}:reject` | ✔ | ✔ | ✔ | ✔ | ✔ ídem | ✔ |
| 3 | POST `/incidents/{id}:request-info` | ✔ | ✔ | ✔ | ✔ | ✔ ídem | ✔ |
| 4 | POST `/incidents/{id}:start` | ✔ (solo el `{id}`) | ✔ | ✔ | ✔ | ✔ ídem | — |
| 5 | POST `/incidents/{id}:resolve` | ✔ | ✔ | ✔ (rol o no es el técnico que aceptó) | ✔ | ✔ ídem | ✔ |
| 6 | POST `/incidents/{id}:close` | ✔ (solo el `{id}`) | ✔ | ✔ | ✔ | ✔ ídem | — |
| 7 | POST `/incidents/{id}:reopen` | ✔ | ✔ | ✔ | ✔ | ✔ ídem | ✔ |
| 8 | GET `/incidents/{id}/status-changes` | ✔ `MALFORMED_REQUEST`, `INVALID_PAGE_TOKEN` | ✔ | — (cuatro roles) | ✔ | — | ✔ (`pageSize`) |
| 9 | POST `/incidents/{id}:assign` | ✔ `MALFORMED_REQUEST` | ✔ | ✔ | ✔ | ✔ `INVALID_STATUS_TRANSITION`, `ASSIGNMENT_CONFLICT`, `INCIDENT_LOCKED` | ✔ `VALIDATION_ERROR`, `INVALID_DEPARTMENT` |
| 10 | GET `/incidents/{id}/assignments` | ✔ `MALFORMED_REQUEST`, `INVALID_PAGE_TOKEN` | ✔ | ✔ | ✔ | — | ✔ |
| 11 | GET `/notifications` | ✔ `MALFORMED_REQUEST`, `INVALID_PAGE_TOKEN` | ✔ | — | — | — | ✔ |
| 12 | POST `/notifications/{id}:read` | ✔ `MALFORMED_REQUEST` (solo el `{id}`) | ✔ | — | ✔ `NOTIFICATION_NOT_FOUND` | — | — |
| 13 | POST `/incidents/{id}:set-priority` | ✔ `MALFORMED_REQUEST` | ✔ | ✔ | ✔ | ✔ `PRIORITY_UNCHANGED`, `INCIDENT_NOT_ACCEPTING_PRIORITY`, `INCIDENT_LOCKED` | ✔ |
| 14 | GET `/incidents/{id}/priority-changes` | ✔ `MALFORMED_REQUEST`, `INVALID_PAGE_TOKEN` | ✔ | ✔ | ✔ | — | ✔ |
| 15 | GET `/notification-preferences` | — (sin parámetros ni cuerpo) | ✔ | — | — | — | — |
| 16 | PUT `/notification-preferences` | ✔ `MALFORMED_REQUEST` | ✔ | — | — | — | ✔ |

Todas las rutas cuelgan de `/api/v1`. Los 405 y 415, y el 500 `INTERNAL_ERROR`, son genéricos de Spring o del manejador, así que no se documentan en ninguna operación.

## Discrepancias corregidas

1. **400 `MALFORMED_REQUEST`:** el código lo producía en 14 operaciones que su spec no lo listaba (1-12, 14 y 16). Se recoge en las specs 001 a 005 (decisión 6) y se documenta en el contrato.
2. **403 `FORBIDDEN` en GET `status-changes`:** la spec 001 lo prometía con una frase general, pero `StatusChangeService.HISTORY_ROLES` admite los cuatro roles. Se corrige la frase (decisión 6) y el contrato no lo documenta.

## Residuo

- **500 `INTERNAL_ERROR` en `:start`** si una incidencia `ASSIGNED` no tiene asignación activa (`IllegalStateException` en `StatusChangeService`). Es un invariante roto, no un error esperado: no se recoge en la spec 001 ni se documenta en el contrato.

## Impacto en otros módulos

Ninguno en el código. El contrato gana el componente `ProblemDetail`. Los tipos del frontend (`src/api/generated/api.d.ts`, que no se sube al repositorio) se regeneran en `build` y `test`, y se verifican con `npm ci`, `lint`, `build` y `test`. Los tipos de urbancontext que sí se suben no cambian, porque solo proyectan sus dos rutas.

## Dependencias

La instantánea se regenera después de fusionar la #152, que añade rutas de `search` al contrato.

## Supuestos

- `[CONFIRMADO]` El manejador responde `application/problem+json` (`ApiExceptionHandlerTest`).
- `[CONFIRMADO]` springdoc genera el componente `ProblemDetail` a partir de la clase de Spring, con `type`, `title`, `status`, `detail`, `instance` y el campo ficticio `properties` (paso 5 del plan; aceptado con la limitación de la decisión 2).

## Preguntas abiertas

Ninguna.
