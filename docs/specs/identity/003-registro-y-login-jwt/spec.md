---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF01]
autor: Ignacio
fecha: 2026-10-26
---

# 003 · Registro e inicio de sesión con JWT

Issue: #41

> **Nota (2026-12-15):** la firma HS256 con `JWT_SECRET` de esta spec la sustituye la spec [`identity/015`](../015-tokens-rs256/spec.md): RS256 con `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` (ADR-0024). El resto (registro, login, duración y datos del token) no cambia.

## Objetivo

RF01 pide el registro y el acceso de la ciudadanía y la autenticación del personal autorizado. Hoy no hay usuarios: todas las peticiones se atribuyen al usuario 1 mediante `DevCurrentUserService`, una implementación provisional (deudas D-06 y D-08 de P2).

Esta spec añade al módulo `identity`:

- La entidad `User`.
- El registro de ciudadanos y el inicio de sesión, que devuelve un JWT firmado (ADR-0001).
- La implementación real de `CurrentUserService`, que obtiene el usuario de ese token.

Con esto, cada incidencia, adjunto y comentario queda a nombre de quien la crea, y el frontend puede iniciar sesión.

## Alcance

- Incluye:
  - La entidad `User` y su tabla `users`, con una migración de `identity`.
  - `POST /api/v1/auth/register`: crea siempre una cuenta de **ciudadano**.
  - `POST /api/v1/auth/login`: devuelve un token de acceso de 1 h.
  - `GET /api/v1/users/me`: datos del usuario del token. Le sirve al frontend para saber quién ha iniciado sesión y con qué rol.
  - Contraseñas con BCrypt (`spring-security-crypto`) y token HS256 con JJWT, firmado con el secreto de `JWT_SECRET` (ADR-0001). Sin el framework Spring Security (ADR-0007 sigue en propuesta).
  - La implementación real de `CurrentUserService.currentUserId()`, que lee la cabecera `Authorization: Bearer <token>` de la petición actual. Sin token, o con un token inválido, responde **401**.
  - Se borra `DevCurrentUserService` y se cierran las deudas D-06 y D-08.
  - Usuarios de ejemplo de los 4 roles para desarrollo, en `src/main/resources/db/seed/`. Solo se cargan con el perfil `dev` (ADR-0005).
  - La aplicación no arranca si falta `JWT_SECRET` o si es demasiado corto.
  - **Código de P2 (incidents), declarado para que lo revise fernando:** los 3 tests de integración que hoy dependen del usuario provisional pasan a simular `CurrentUserService` con `@MockitoBean`, igual que ya hacen los demás tests de P2:
    - `IncidentApiIntegrationTest`
    - `IncidentCreatedEventIntegrationTest`
    - `IncidentStatusChangeIntegrationTest`

    No cambia nada del código de producción de P2.
- Fuera de alcance:
  - **Roles y permisos por endpoint (403):** issue #42. En el #41 el token ya lleva el rol, pero ningún endpoint lo comprueba. Un endpoint que no llame a `currentUserId()` sigue sin pedir token hasta el #42. Hoy todos los endpoints de `incidents` lo llaman.
  - `currentUserRoles()` en la fachada: issue #22.
  - Alta de personal desde la aplicación (un administrador que crea operadores y técnicos): issue #43.
  - Refresh tokens, cierre de sesión en el servidor, lista de tokens revocados, recuperación de contraseña, verificación del correo y bloqueo tras varios intentos fallidos.
  - La cabecera `WWW-Authenticate` en las respuestas 401.
  - Cambiar la atribución de las incidencias que ya existen (deuda D-09 de P2).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

### Registro

1. Dado un correo que no está registrado, cuando se hace `POST /api/v1/auth/register` con un correo, una contraseña y un nombre válidos, entonces:
   - responde 201 con `UserResponse`, el rol `CITIZEN` y la cabecera `Location: /api/v1/users/me`;
   - en la base de datos queda guardado el hash BCrypt de la contraseña, nunca la contraseña.
2. Dado un cuerpo de registro que incluye `"role": "ADMIN"`, cuando se registra, entonces la cuenta se crea con el rol `CITIZEN`: el campo se ignora.
3. Dado un correo ya registrado, aunque se escriba con otras mayúsculas o con espacios alrededor, cuando se registra de nuevo, entonces responde 409 `EMAIL_ALREADY_REGISTERED` y no se crea ningún usuario.
4. Dado un correo con formato inválido, una contraseña de menos de 8 caracteres o de más de 72 bytes en UTF-8 (BCrypt no admite más; una "ñ" ocupa 2), o un nombre vacío o de más de 100 caracteres, cuando se registra, entonces responde 422 `VALIDATION_ERROR` con al menos un elemento en `errors[]` por cada campo inválido (un campo que incumple dos restricciones, como una contraseña vacía, da dos).

### Inicio de sesión

5. Dado un usuario registrado, cuando hace `POST /api/v1/auth/login` con su correo y su contraseña, entonces:
   - responde 200 con `TokenResponse` (`tokenType = "Bearer"`, `expiresInSeconds = 3600`);
   - el token, firmado con HS256, lleva `sub` igual al id del usuario, `roles` igual a `["CITIZEN"]`, `iat` y `exp` igual a `iat` más 1 h.
6. Dada una contraseña incorrecta o un correo que no existe, cuando se inicia sesión, entonces responde 401 `INVALID_CREDENTIALS` con el mismo `detail` en los dos casos, para no revelar qué correos están registrados.
7. Dado un cuerpo de inicio de sesión sin correo o sin contraseña, cuando se inicia sesión, entonces responde 422 `VALIDATION_ERROR`.

### Usuario autenticado

8. Dado un token válido, cuando se hace `GET /api/v1/users/me` con `Authorization: Bearer <token>`, entonces responde 200 con el `UserResponse` de ese usuario.
9. Dado un ciudadano con un token válido, cuando crea una incidencia con `POST /api/v1/incidents`, entonces la incidencia queda con `reporterId` igual al id de ese ciudadano.
10. Dada una petición sin cabecera `Authorization`, cuando llega a un endpoint que necesita el usuario actual (`GET /api/v1/users/me` o `POST /api/v1/incidents`), entonces responde 401 `UNAUTHENTICATED` y no se guarda nada.
11. Dado un token caducado, con la firma alterada, firmado con otro secreto, mal formado, o una cabecera que no empieza por `Bearer `, cuando llega a esos mismos endpoints, entonces responde 401 `INVALID_TOKEN`.
12. Dada una llamada a `currentUserId()` fuera de una petición HTTP (por ejemplo, desde un listener de eventos), cuando se ejecuta, entonces lanza la excepción de 401 `UNAUTHENTICATED`. Nunca devuelve un usuario por defecto.

### Configuración y desarrollo

13. Dado que `JWT_SECRET` no está definido, está vacío o tiene menos de 32 bytes, cuando arranca la aplicación, entonces el arranque falla con un mensaje que nombra `JWT_SECRET` y no muestra su valor.
14. Dado el perfil `dev`, cuando arranca la aplicación sobre una base de datos vacía, entonces existen 4 usuarios de ejemplo, uno por rol (`CITIZEN`, `OPERATOR`, `TECHNICIAN` y `ADMIN`), y cada uno puede iniciar sesión con la contraseña documentada en `docs/deployment.md`. Sin el perfil `dev`, la tabla `users` queda vacía.
15. Después del cambio, `DevCurrentUserService` ya no existe, `ModularityTests` pasa y `./mvnw -B verify` pasa entero.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/auth/register` | Público | `RegisterRequest` | 201 `UserResponse` + `Location: /api/v1/users/me` | 409 `EMAIL_ALREADY_REGISTERED`, 422 `VALIDATION_ERROR`, 400 `MALFORMED_REQUEST` |
| POST | `/api/v1/auth/login` | Público | `LoginRequest` | 200 `TokenResponse` | 401 `INVALID_CREDENTIALS`, 422 `VALIDATION_ERROR`, 400 `MALFORMED_REQUEST` |
| GET | `/api/v1/users/me` | Cualquier usuario autenticado | — | 200 `UserResponse` | 401 `UNAUTHENTICATED`, 401 `INVALID_TOKEN` |

```java
record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 8) @MaxBytes(72) String password, // bytes UTF-8, el límite de BCrypt
        @NotBlank @Size(max = 100) String fullName) {}

record LoginRequest(@NotBlank String email, @NotBlank String password) {}

record TokenResponse(String accessToken, String tokenType, long expiresInSeconds) {}

record UserResponse(Long id, String email, String fullName, String role, Instant createdAt) {}
```

- El correo se normaliza (sin espacios alrededor y en minúsculas) antes de guardarlo y antes de buscarlo al iniciar sesión.
- Los errores siguen el formato ProblemDetail de la spec identity/002 (issue #40). `UNAUTHENTICATED`, `INVALID_TOKEN`, `INVALID_CREDENTIALS` y `EMAIL_ALREADY_REGISTERED` son excepciones de `identity` que extienden `shared.DomainException`.
- Cambio en la API pública de `identity` (lo usa P2): `currentUserId()` mantiene su firma, pero ahora puede lanzar la excepción de 401. Hoy siempre devuelve 1.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__identity_create_users.sql`:

| Columna | Tipo | Nulo | Notas |
|---|---|---|---|
| `id` | `bigint` identity | no | Clave primaria |
| `email` | `varchar(254)` | no | Normalizado en minúsculas; índice único |
| `password_hash` | `varchar(60)` | no | Hash BCrypt |
| `full_name` | `varchar(100)` | no | |
| `role` | `varchar(20)` | no | `CHECK` con los valores de `Role`: `CITIZEN`, `OPERATOR`, `TECHNICIAN` y `ADMIN` |
| `created_at` | `timestamptz` | no | |

Datos de ejemplo en `src/main/resources/db/seed/afterMigrate.sql`, un callback de Flyway que solo se ejecuta con el perfil `dev` (al principio fue una migración con versión; se cambió tras la revisión del PR #65 para poder cambiar de perfil sobre la misma base de datos): 4 usuarios con la misma contraseña de desarrollo, guardada como hash BCrypt.

## Impacto en otros módulos

- **incidents (P2, revisa fernando):**
  - Tiene que revisar los 3 tests de integración del alcance, que pasan a simular `CurrentUserService`.
  - Desde este cambio, todos los endpoints de `incidents` piden token, porque todos usan el usuario actual: crear, el detalle, "mis incidencias", los adjuntos y los comentarios. El frontend tiene que enviar `Authorization: Bearer <token>`.
- **lifecycle, search y urbancontext:** ninguno. Si alguno llama a `currentUserId()` fuera de una petición, recibe el 401 del criterio 12.
- **frontend:** puede usar los usuarios de ejemplo del perfil `dev` para probar.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` Las cuentas de personal de la v1 son los usuarios de ejemplo del perfil `dev`. El alta desde la aplicación llega con el issue #43 (decisión de Ignacio, 2026-10-26).
- `[CONFIRMADO]` Sin token, los endpoints que necesitan el usuario actual responden 401 desde este cambio. No se mantiene el usuario 1 por defecto (decisión de Ignacio, 2026-10-26).
- `[CONFIRMADO]` Sin `JWT_SECRET` válido, la aplicación no arranca. Los tests usan un secreto de prueba en `src/test/resources/application.properties`, así que el CI no necesita ningún secreto (decisión de Ignacio, 2026-10-26).
- `[CONFIRMADO]` `CurrentUserService` mantiene su nombre (review del PR #49).
- `[INFERIDO]` Cada usuario tiene **un solo rol**. El claim `roles` es una lista con un elemento, para seguir ADR-0007 y para que `currentUserRoles()` (issue #22) no cambie si algún día hay más de uno.
- `[INFERIDO]` El token se valida al llamar a `currentUserId()`, no en un filtro. Así, los 401 salen por el manejador de la spec identity/002 con el mismo formato ProblemDetail que el resto de errores, y no hace falta un filtro con su propio formato de error. El precio es que un token inválido no se rechaza en los endpoints que no piden usuario; eso se resuelve en el issue #42 con los permisos.
- `[INFERIDO]` El límite de 72 caracteres de la contraseña viene de BCrypt, que ignora lo que pasa de 72 bytes. 32 bytes es el mínimo que JJWT exige para una clave HS256.
- `[INFERIDO]` La contraseña de desarrollo de los usuarios de ejemplo puede ir en el repositorio y en `docs/deployment.md`: solo existe con el perfil `dev`, y no es un secreto de ningún entorno real.
- `[INFERIDO]` Este cambio depende del issue #40: se implementa después de `DomainException` y del manejador de errores.
- `[INFERIDO]` Hasta el issue #42 no hay comprobación de rol: un ciudadano con token puede llamar a cualquier endpoint, igual que hoy sin token.

## Preguntas abiertas

- Ninguna.
