---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF02]
autor: Ignacio
fecha: 2026-10-27
---

# 005 · Roles y permisos por acción

Issue: #42

## Objetivo

RF02 pide permisos distintos para `CITIZEN`, `OPERATOR`, `TECHNICIAN` y `ADMIN`. Desde los PR #65 y #66, cada bloque sabe quién es el usuario (`currentUserId()`) y qué roles tiene (`currentUserRoles()`), pero no hay una forma común de exigir un rol ni un 403 común. Por eso P3 ha tenido que planificar su propio 403 (`TransitionForbiddenException`, deuda D-L3 de `lifecycle`).

Esta spec añade a la fachada de `identity`:

- una forma de exigir uno o varios roles al empezar una acción;
- el 403 `FORBIDDEN` común, en ProblemDetail;
- una guía para que cada bloque la use en sus servicios y la pruebe.

## Alcance

- Incluye:
  - `CurrentUserService.requireAnyRole(Role... roles)`: si el usuario actual no tiene ninguno de esos roles, lanza el 403. Sin token, o con un token no válido, lanza el mismo 401 que `currentUserId()`.
  - `identity.ForbiddenException` (403 `FORBIDDEN`), en el paquete raíz para que otros módulos puedan usarla y probarla.
  - La guía en las skills `backend-module` (cómo exigir un rol en un servicio) y `testing` (cómo probar el 401 y el 403). Resuelve el `[PENDIENTE]` del 403 que dejó la spec `identity/003`.
- Fuera de alcance:
  - **Poner los roles en los endpoints de otros bloques.** Cada bloque los declara en su código (ADR-0007, "cada módulo declara las suyas"). En particular, las deudas D-10 y D-11 de `incidents` (el personal no puede ver incidencias ajenas) las resuelve P2 en su bloque, y la D-L3 de `lifecycle` la resuelve P3.
  - **Un filtro o un interceptor que valide el token antes de llegar al controlador.** El issue lo proponía, pero el token ya se valida al pedir el usuario (spec `identity/003`), y el rol se comprueba en el servicio. Por eso una petición con datos no válidos puede recibir un 422 antes que el 401 o el 403. Se acepta en la v1.
  - Roles que heredan de otros (por ejemplo, que `ADMIN` lo pueda todo), permisos sobre recursos concretos (por ejemplo, "solo el dueño"), y cambiar el rol de un usuario (issue #43).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un usuario con token cuyo rol está entre los pedidos, cuando un servicio llama a `requireAnyRole(...)`, entonces no lanza nada y el servicio sigue.
2. Dado un usuario con token cuyo rol no está entre los pedidos, cuando un servicio llama a `requireAnyRole(...)`, entonces lanza `ForbiddenException`, y la API responde **403** con `code = FORBIDDEN`, en ProblemDetail y con un `detail` que no dice qué roles hacían falta.
3. Dada una petición sin token, o con un token no válido, cuando un servicio llama a `requireAnyRole(...)`, entonces responde **401** (`UNAUTHENTICATED` o `INVALID_TOKEN`), igual que `currentUserId()`. El 401 va antes que el 403.
4. Dado un usuario `ADMIN`, cuando una acción pide `OPERATOR`, entonces responde **403**: `ADMIN` no hereda los permisos de los demás roles.
5. Dada una llamada a `requireAnyRole()` sin ningún rol, cuando se ejecuta, entonces lanza `IllegalArgumentException`. Es un error de programación, no del usuario, y responde 500.
6. Dado un test de otro módulo que simula `CurrentUserService` con `@MockitoBean`, cuando su servicio llama a `requireAnyRole(...)`, entonces la comprobación pasa sin configurar nada. Para probar el 403 basta con `doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(...)`. Así no se rompe ningún test que ya exista.
7. Después del cambio, `ModularityTests` pasa y `./mvnw -B verify` pasa entero.

## Contrato (ADR-0008)

No hay endpoints nuevos. Cambia la API pública de `identity` (la usan los demás bloques):

```java
// identity/CurrentUserService.java, método nuevo
/**
 * Exige que el usuario actual tenga al menos uno de estos roles.
 * Sin token o con un token no válido: 401. Sin ninguno de los roles: 403 FORBIDDEN.
 */
void requireAnyRole(Role... roles);

// identity/ForbiddenException.java (API pública), 403 FORBIDDEN
public class ForbiddenException extends DomainException { ... }
```

Cuerpo del 403, con el formato de la spec `identity/002`:

```json
{ "status": 403, "title": "Forbidden", "detail": "No tienes permiso para hacer esta acción",
  "instance": "/api/v1/incidents/7:validate", "code": "FORBIDDEN", "requestId": "..." }
```

Uso en un servicio de otro bloque:

```java
public IncidentResponse validate(Long incidentId) {
    currentUserService.requireAnyRole(Role.OPERATOR);        // 401 o 403 antes de tocar nada
    Long actorId = currentUserService.currentUserId();
    ...
}
```

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios de esquema.

## Impacto en otros módulos

- **lifecycle (P3):** puede usar `requireAnyRole` y `ForbiddenException` en lugar de `TransitionForbiddenException`, y cerrar su deuda D-L3. El `code` es el mismo, `FORBIDDEN`, que ya fija su spec 001.
- **incidents (P2), search (P4) y urbancontext (P5):** pueden proteger sus acciones con `requireAnyRole`. Esta spec no toca su código.
- **Todos:** `CurrentUserService` gana un método. Si lo simuláis con `@MockitoBean`, no hace nada, así que no se rompe ningún test (criterio 6).

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` El rol se comprueba en el servicio, con un método de la fachada de `identity`, y no con una anotación en el controlador (decisión de Ignacio, 2026-10-27). Es lo que ya ha planificado P3 (PR #86).
- `[CONFIRMADO]` El alcance es el mecanismo y la guía: cada bloque pone sus roles en su código (decisión de Ignacio, 2026-10-27).
- `[CONFIRMADO]` `ADMIN` no hereda los permisos de los demás roles. Cada acción lista los roles que la pueden hacer (decisión de Ignacio, 2026-10-27), como ya dice la spec `lifecycle/001`.
- `[INFERIDO]` `requireAnyRole` no devuelve nada. Si devolviera el id del usuario, un `@MockitoBean` devolvería `null` y habría que configurarlo en cada test. Quien necesite el id llama a `currentUserId()`.
- `[INFERIDO]` El `detail` del 403 no dice qué roles hacían falta, para no dar pistas sobre la configuración de permisos.
- `[INFERIDO]` En una acción que mira también si el recurso es del usuario (por ejemplo, un ciudadano que reabre su incidencia), se comprueba primero el rol y después la propiedad. Lo recoge la guía.
- `[INFERIDO]` Esta rama sale de la del PR #66, porque usa `currentUserRoles()`. Se fusiona después de los PR #65 y #66. No depende del PR #67.

## Preguntas abiertas

- Ninguna.
