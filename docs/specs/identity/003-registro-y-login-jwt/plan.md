# Plan · identity/003 · Registro e inicio de sesión con JWT

Spec: [spec.md](spec.md) · Issue: #41 (`Closes #41`) · Rama: `feature/identity-auth-jwt`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

Ficheros nuevos de `identity` (P1), todos en `src/main/java/com/urbanpulse/backend/identity/`:

- **API pública (paquete raíz):**
  - `Role.java`: enum con `CITIZEN`, `OPERATOR`, `TECHNICIAN` y `ADMIN`. Va en la raíz porque `currentUserRoles()` (issue #22) lo devolverá a otros módulos.
  - `CurrentUserService.java`: ya existe y no cambia.
- **`domain/` (interno):** `User.java` y `UserRepository.java`.
- **`auth/` (interno):**
  - `JwtProperties.java` y `JwtTokenService.java`: emiten y validan el token.
  - `AuthService.java`: registro e inicio de sesión.
  - `JwtCurrentUserService.java`: la implementación real de `CurrentUserService`.
  - `PasswordConfig.java`: el bean `BCryptPasswordEncoder`.
  - Las 4 excepciones, que extienden `shared.DomainException`: `UnauthenticatedException`, `InvalidTokenException`, `InvalidCredentialsException` y `EmailAlreadyRegisteredException`.
- **`web/` (interno):**
  - `AuthController.java` y `UserController.java`.
  - Los DTO: `RegisterRequest`, `LoginRequest`, `TokenResponse` y `UserResponse`.

Los tests van en `src/test/java/com/urbanpulse/backend/identity/`, con la misma estructura.

### 0. Línea base, después del issue #40

- Esperar a que estén fusionados en `develop` los PR #50, #52, #53 y #54 de P2 y el PR del issue #40 (`DomainException` y el manejador de errores). Después, traer `develop` a esta rama.
- Comprobar que los 3 tests de P2 de la spec siguen siendo los únicos `@SpringBootTest` que llegan a `currentUserId()` sin simularlo:

  ```bash
  git grep -l "SpringBootTest" -- src/test | xargs grep -L "CurrentUserService"
  ```

  Si la lista ha cambiado, se actualiza la spec antes de seguir.
- Comprobar con un test rápido que `jjwt-jackson` 0.12.6 funciona junto al Jackson 3 de Spring Boot 4: emitir y leer un token. Si no funciona, se para y se pregunta (supuesto 3 de "Riesgos y notas").
- Ejecutar `./mvnw -B verify` para saber de qué estado partimos.
- Verificar: `./mvnw -B verify`.
- [x] Hecho

### 1. Tabla `users`, entidad `User` y `Role`

- Ficheros:
  - `src/main/resources/db/migration/V<yyyyMMddHHmm>__identity_create_users.sql`:
    - La tabla de la sección "Datos" de la spec.
    - `CONSTRAINT users_email_key UNIQUE (email)`.
    - `CONSTRAINT users_role_check CHECK (role IN (...))`.
  - `identity/Role.java`, `identity/domain/User.java` y `identity/domain/UserRepository.java`:
    - `User` tiene `@Enumerated(EnumType.STRING)` y longitudes y nulos iguales a la migración.
    - Se crea con un método de fábrica `User.register(email, passwordHash, fullName, role, createdAt)`.
    - `UserRepository.findByEmail(String)`.
- Test que lo demuestra:
  - `identity/domain/UserRepositoryIntegrationTest` (Testcontainers):
    - guarda un usuario y lo recupera por correo;
    - un segundo usuario con el mismo correo da `DataIntegrityViolationException` con `users_email_key`.
  - En `DatabaseMigrationTest`, `roleCheckConstraint_afterMigrations_allowsEveryRole`: la `CHECK` contiene todos los valores de `Role`, igual que ya se hace con `IncidentStatus`. Como `ddl-auto: validate` no comprueba las `CHECK`, se comprueba aquí.
  - La aplicación arranca con `validate`, así que la entidad coincide con la migración.
- Verificar: `./mvnw -Dtest='UserRepositoryIntegrationTest,DatabaseMigrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 2. Emitir y validar el token, y no arrancar sin `JWT_SECRET`

- Ficheros:
  - `src/main/resources/application.yml`:

    ```yaml
    urbanpulse:
      jwt:
        secret: ${JWT_SECRET:}
        expiration: PT1H
    ```

  - `src/test/resources/application.properties`: `urbanpulse.jwt.secret=` con un valor de prueba de al menos 32 caracteres y un comentario que diga que solo vale para los tests.
  - `identity/auth/JwtProperties.java`: `@ConfigurationProperties("urbanpulse.jwt")`, con `secret` y `expiration` (`Duration`).
  - `identity/auth/JwtTokenService.java`:
    - `issue(User)` devuelve el token: HS256, con `sub`, `roles`, `iat` y `exp`.
    - `parse(String)` devuelve el id y los roles, o lanza `InvalidTokenException`.
    - Recibe un `Clock` para poder probar la caducidad. En producción usa `Clock.systemUTC()`.
    - En el constructor comprueba el secreto: si está vacío o tiene menos de 32 bytes en UTF-8, lanza `IllegalStateException` con un mensaje que nombra `JWT_SECRET` y no muestra el valor.
    - **No se usa Bean Validation para el secreto:** cuando falla, el mensaje de error de Spring incluye el valor rechazado, y el secreto acabaría en el log.
  - `identity/auth/InvalidTokenException.java` (401 `INVALID_TOKEN`).
- Test que lo demuestra:
  - `identity/auth/JwtTokenServiceTest` (unitario):
    - Criterio 5: un token emitido se lee con el mismo `sub` y los mismos `roles`, y `exp - iat` es 1 h.
    - Criterio 11: lanzan `InvalidTokenException`:
      - un token caducado (con el `Clock` adelantado 1 h y 1 s);
      - un token con la firma alterada;
      - un token firmado con otro secreto;
      - un texto que no es un JWT;
      - un token sin firma (`alg: none`).
  - `identity/auth/JwtSecretStartupTest`: con `ApplicationContextRunner`, criterio 13. Se prueba sin secreto, con un secreto vacío y con uno de 31 bytes. En los tres casos el contexto no arranca, y el mensaje contiene `JWT_SECRET` pero no el valor.
- Verificar: `./mvnw -Dtest='JwtTokenServiceTest,JwtSecretStartupTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 3. Registro

- Ficheros:
  - `identity/auth/PasswordConfig.java`: el bean `PasswordEncoder` (`BCryptPasswordEncoder` de `spring-security-crypto`, que ya está en el `pom.xml`).
  - `identity/auth/AuthService.java`, con `register(RegisterRequest)`:
    - crea el usuario siempre con `Role.CITIZEN`;
    - guarda el hash, nunca la contraseña;
    - usa `saveAndFlush` y traduce `DataIntegrityViolationException` a `EmailAlreadyRegisteredException`. Así también se cubren dos registros simultáneos con el mismo correo.
  - `identity/auth/EmailAlreadyRegisteredException.java` (409 `EMAIL_ALREADY_REGISTERED`).
  - `identity/web/RegisterRequest.java`:
    - Lleva las anotaciones de la spec.
    - Su constructor compacto normaliza el correo (`strip()` y `toLowerCase(Locale.ROOT)`). Como la validación se ejecuta después de construir el record, un correo con espacios alrededor se valida ya normalizado (criterio 3).
    - No tiene campo `role`, así que el `role` del JSON se ignora (criterio 2). Spring Boot no falla con propiedades desconocidas.
  - `identity/web/UserResponse.java` y `identity/web/AuthController.java`: `POST /api/v1/auth/register` responde 201 con `Location: /api/v1/users/me`.
- Test que lo demuestra:
  - `identity/web/AuthControllerTest` (`@WebMvcTest` con `AuthService` simulado):
    - Criterio 1: 201, `Location` y cuerpo.
    - Criterio 3: 409 `EMAIL_ALREADY_REGISTERED`.
    - Criterio 4: 422 `VALIDATION_ERROR` con un elemento de `errors[]` por campo, en un test parametrizado con:
      - un correo inválido;
      - una contraseña de 7 caracteres;
      - una contraseña de 73 caracteres;
      - un nombre vacío;
      - un nombre de 101 caracteres.
    - Un JSON roto da 400 `MALFORMED_REQUEST`.
  - `identity/AuthIntegrationTest` (Testcontainers):
    - Criterio 1: en la tabla queda un hash que empieza por `$2` y que `PasswordEncoder.matches` acepta, y no la contraseña.
    - Criterio 2: con `"role": "ADMIN"` en el cuerpo, la fila queda con `CITIZEN`.
    - Criterio 3: `" Ana@Ejemplo.ES "` después de `ana@ejemplo.es` da 409, y sigue habiendo una sola fila.
- Verificar: `./mvnw -Dtest='AuthControllerTest,AuthIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 4. Inicio de sesión

- Ficheros:
  - `identity/auth/AuthService.java`, con `login(LoginRequest)`:
    - Normaliza el correo, busca el usuario y comprueba la contraseña con `PasswordEncoder.matches`.
    - Si el correo no existe, compara igualmente con un hash fijo, para que la respuesta tarde lo mismo y no revele qué correos existen.
    - En los dos casos lanza la misma `InvalidCredentialsException`.
  - `identity/auth/InvalidCredentialsException.java` (401 `INVALID_CREDENTIALS`).
  - `identity/web/LoginRequest.java` (con el mismo constructor compacto) y `identity/web/TokenResponse.java`.
  - `identity/web/AuthController.java`: `POST /api/v1/auth/login` responde 200.
- Test que lo demuestra:
  - `AuthControllerTest`:
    - Criterio 6: 401 `INVALID_CREDENTIALS`.
    - Criterio 7: 422 sin correo y 422 sin contraseña.
  - `AuthIntegrationTest`:
    - Criterio 5: tras registrarse, el inicio de sesión devuelve 200, `tokenType = "Bearer"` y `expiresInSeconds = 3600`. El token se lee con `JwtTokenService`: `sub` es el id de la fila y `roles` es `["CITIZEN"]`.
    - Criterio 6: una contraseña incorrecta y un correo inexistente dan 401 con el mismo `detail`.
- Verificar: `./mvnw -Dtest='AuthControllerTest,AuthIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 5. Usuario actual desde el token, y fuera el usuario provisional

Va en un solo paso porque con las dos implementaciones de `CurrentUserService` la aplicación no arrancaría: habría dos beans.

- Ficheros:
  - `identity/auth/JwtCurrentUserService.java` (`@Service`, package-private). En `currentUserId()`:
    - Obtiene la petición con `RequestContextHolder`. Si no hay petición, lanza `UnauthenticatedException` (criterio 12).
    - Sin cabecera `Authorization`, lanza `UnauthenticatedException`.
    - Si la cabecera no empieza por `Bearer `, lanza `InvalidTokenException`.
    - Si todo está bien, devuelve el `sub` de `JwtTokenService.parse`.
  - `identity/auth/UnauthenticatedException.java` (401 `UNAUTHENTICATED`).
  - `identity/web/UserController.java`: `GET /api/v1/users/me` usa `currentUserId()` y busca el usuario. Si el usuario del token ya no existe, también responde 401 `INVALID_TOKEN`.
  - Se borra `identity/DevCurrentUserService.java`, y con él la propiedad `urbanpulse.dev.current-user-id`.
  - Se actualiza el Javadoc de `identity/CurrentUserService.java`, que ya no es provisional.
  - El comentario de `V202610251137__incidents_add_reporter_and_location.sql` que nombra `DevCurrentUserService` **se deja como está**: la migración ya está integrada y no se edita nunca (ADR-0005).
  - **Tests de P2 (declarado para fernando):** `IncidentApiIntegrationTest`, `IncidentCreatedEventIntegrationTest` e `IncidentStatusChangeIntegrationTest` añaden `@MockitoBean CurrentUserService` con `currentUserId()` devolviendo `1L`, igual que `IncidentListIntegrationTest`. No se toca ninguna aserción.
- Test que lo demuestra:
  - `identity/auth/JwtCurrentUserServiceTest` (unitario, con `MockHttpServletRequest` en `RequestContextHolder`):
    - Criterio 10: sin cabecera, `UnauthenticatedException`.
    - Criterio 11: con `Basic abc`, con `Bearer` sin token y con un token inválido, `InvalidTokenException`.
    - Criterio 12: sin petición, `UnauthenticatedException`.
  - `identity/web/UserControllerTest` (`@WebMvcTest`): criterio 8, 200, y 401 con `UNAUTHENTICATED` y con `INVALID_TOKEN`.
  - `identity/AuthenticatedRequestIntegrationTest` (Testcontainers, la aplicación entera):
    - Criterio 8: registro, inicio de sesión y `GET /api/v1/users/me` con el token.
    - Criterio 9: con el token del ciudadano, `POST /api/v1/incidents` devuelve un `reporterId` igual a su id.
    - Criterio 10: `POST /api/v1/incidents` sin token da 401 `UNAUTHENTICATED`, y la tabla `incidents` no gana filas.
    - Criterio 11: con un token caducado (emitido por un `JwtTokenService` con el reloj atrasado) da 401 `INVALID_TOKEN`.
  - Criterio 15: `git grep -n "DevCurrentUserService\|current-user-id" -- src` solo encuentra el comentario de la migración, y `ModularityTests` pasa.
- Verificar: `./mvnw -Dtest='JwtCurrentUserServiceTest,UserControllerTest,AuthenticatedRequestIntegrationTest,ModularityTests' test` y después `./mvnw -B verify`.
- [x] Hecho

### 6. Usuarios de ejemplo con el perfil `dev`

- Ficheros:
  - `src/main/resources/application-dev.yml`: `spring.flyway.locations: classpath:db/migration,classpath:db/seed` (ADR-0005).
  - `src/main/resources/db/seed/V<yyyyMMddHHmm>__identity_seed_users.sql`:
    - Crea 4 usuarios: `ciudadano@urbanpulse.dev`, `operador@urbanpulse.dev`, `tecnico@urbanpulse.dev` y `admin@urbanpulse.dev`.
    - Todos tienen la contraseña de desarrollo `urbanpulse-dev`, guardada como hash BCrypt calculado una vez con `BCryptPasswordEncoder`.
    - El ciudadano se inserta primero. Así, en una base de datos nueva tiene el id 1, el mismo al que se atribuyen las incidencias antiguas (deuda D-09).
    - Lleva un comentario que avisa de que solo es para desarrollo.
- Test que lo demuestra:
  - `identity/DevSeedIntegrationTest` (`@ActiveProfiles("dev")`, Testcontainers): criterio 14. Los 4 usuarios existen con su rol, y cada uno inicia sesión con `urbanpulse-dev`.
  - Un test sin perfil, en `AuthIntegrationTest`, comprueba que ninguno de los 4 correos existe.
- Comprobación manual: arrancar con `dev` sobre la base de datos local, y después sin `dev`. Flyway puede rechazar el arranque sin `dev` porque ve aplicada una migración que ya no encuentra ("applied migration not resolved locally"). Si pasa:
  - Se documenta en `docs/deployment.md`: una base de datos que ha arrancado con `dev` se sigue usando con `dev`, o se recrea con `docker compose down -v`.
  - No se relaja la validación de Flyway sin preguntar.
- Verificar: `./mvnw -Dtest=DevSeedIntegrationTest,AuthIntegrationTest test`, `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` con `JWT_SECRET` exportado, y después `./mvnw -B verify`.
- [x] Hecho

### 7. Documentación

- Ficheros:
  - `docs/deployment.md`:
    - `JWT_SECRET` en la tabla de variables: sin valor por defecto, al menos 32 bytes, y cómo generarlo con `openssl rand -base64 48`.
    - Cómo arrancar con el perfil `dev`, los 4 usuarios y su contraseña.
    - Cómo llamar a la API con `Authorization: Bearer <token>` desde Swagger o con `curl`.
    - Lo que haya salido de la comprobación manual del paso 6.
  - `AGENTS.md`, en "Estado de implantación":
    - Ya hay autenticación: `CurrentUserService.currentUserId()` lee el JWT y lanza 401 sin token.
    - Los roles (403) llegan con el issue #42.
  - `.agents/skills/testing/reference.md`: se resuelve la parte de 401 del `[PENDIENTE]` de P1:
    - en los tests web, `@MockitoBean CurrentUserService` o una cabecera con un token emitido por `JwtTokenService`;
    - el 403 sigue pendiente del issue #42.

    Después se ejecuta `bash .agents/scripts/sync-claude.sh`.
  - `docs/specs/incidents/deuda-tecnica.md` (de P2, declarado para fernando): D-06 y D-08 pasan a "Cerrada (spec identity/003)".
  - `CHANGELOG.md`, en `[Unreleased]`:
    - Registro, inicio de sesión y `GET /api/v1/users/me`.
    - Contrato: los endpoints que usan el usuario actual piden token.
    - `JWT_SECRET` obligatorio.
  - La spec pasa a `estado: implementada`.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --porcelain .claude` sin cambios, y después `./mvnw -B verify`.
- [x] Hecho

### 8. Revisión y PR

- Lanzar el subagente `spec-verifier` con `docs/specs/identity/003-registro-y-login-jwt/spec.md`, y después `/code-review` sobre el diff.
- Preparar el texto del PR con la plantilla del repositorio, `Closes #41` y una nota para fernando con los ficheros de P2 que tiene que revisar. Ignacio lo revisa y abre el PR desde la web.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 464, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-27)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterio 1 → `AuthControllerTest` (201 y `Location`) y `AuthIntegrationTest` (hash en la tabla)
  - Criterio 2 → `AuthIntegrationTest` (`role` ignorado)
  - Criterio 3 → `AuthControllerTest` (409) y `AuthIntegrationTest` (correo normalizado)
  - Criterio 4 → `AuthControllerTest` (422 parametrizado)
  - Criterio 5 → `JwtTokenServiceTest` y `AuthIntegrationTest` (inicio de sesión)
  - Criterio 6 → `AuthControllerTest` y `AuthIntegrationTest` (mismo `detail`)
  - Criterio 7 → `AuthControllerTest` (422 sin correo o sin contraseña)
  - Criterio 8 → `UserControllerTest` y `AuthenticatedRequestIntegrationTest`
  - Criterio 9 → `AuthenticatedRequestIntegrationTest` (`reporterId`)
  - Criterio 10 → `JwtCurrentUserServiceTest` y `AuthenticatedRequestIntegrationTest` (401 sin filas nuevas)
  - Criterio 11 → `JwtTokenServiceTest`, `JwtCurrentUserServiceTest` y `AuthenticatedRequestIntegrationTest`
  - Criterio 12 → `JwtCurrentUserServiceTest` (sin petición)
  - Criterio 13 → `JwtSecretStartupTest`
  - Criterio 14 → `DevSeedIntegrationTest` y `AuthIntegrationTest` (sin perfil)
  - Criterio 15 → `ModularityTests`, `git grep` y `./mvnw -B verify`
- [x] `docs/api/openapi.json`: todavía no existe (issue #39). No aplica.
- [x] `workspace.dsl` y ADR: no cambian. El contenedor del backend y la decisión de seguridad (ADR-0001) son los mismos.

## ¿Qué haría fallar esto?

- **Un endpoint de otro bloque que use `currentUserId()` y no tenga test con token o con el usuario simulado:** daría 401 en local. Se detecta con el `git grep` del paso 0 y con la suite completa.
- **El secreto acaba en el log por un mensaje de error de Spring:** `JwtSecretStartupTest` comprueba que el mensaje no contiene el valor.
- **Un token sin firma (`alg: none`) o firmado con otro secreto se acepta:** `JwtTokenServiceTest` prueba los dos casos.
- **La normalización del correo no se aplica al iniciar sesión**, y una persona registrada no puede entrar escribiendo mayúsculas: `AuthIntegrationTest` inicia sesión con otras mayúsculas.
- **Alguien sube un `JWT_SECRET` real:** el de los tests es un valor de prueba, y en `docs/deployment.md` se explica que el real va en el entorno.

## Riesgos y notas

- **Supuesto 1:** el código depende de `shared.DomainException` y del manejador de la spec identity/002. Si el issue #40 no está fusionado, este plan no empieza.
- **Supuesto 2:** el frontend de P2 (PR #50 y siguientes) tiene que enviar el token en cuanto esto se fusione. Se avisa a fernando en el PR.
- **Supuesto 3:** `jjwt-jackson` 0.12.6 trae Jackson 2 (`com.fasterxml`), y Spring Boot 4 usa Jackson 3 (`tools.jackson`). Los dos pueden convivir, porque tienen paquetes distintos, pero se comprueba en el paso 0. Si falla, la alternativa es `jjwt-gson` o `jjwt-orgjson`. Cambiar de librería es una dependencia nueva y se preguntaría antes.
- **Sin `WWW-Authenticate`:** la spec lo deja fuera de alcance. Ningún cliente de la v1 lo necesita.
- **Swagger:** para probar los endpoints protegidos desde Swagger UI hace falta declarar el esquema `bearerAuth` en springdoc. Si no sale gratis con la versión actual, queda para el issue #39 (OpenAPI), y mientras tanto se documenta `curl`.
- Cambios del build respecto al plan:
  - Sin `JwtProperties`: el secreto se lee con `@Value` en `JwtTokenService`, y la duración es la constante `JwtTokenService.EXPIRATION` (1 h).
  - La normalización del correo vive en `User.normalizeEmail`, que usan `User.register`, `AuthService.login` y los dos DTO. Así cualquier forma de crear o buscar usuarios (también el alta de personal del issue #43) normaliza igual.
  - `UnauthenticatedException` e `InvalidTokenException` están en el paquete raíz de `identity`, porque forman parte del contrato de `CurrentUserService`.
  - `AuthService` no usa `@Transactional`, para que BCrypt (~100 ms) no ocupe una conexión de la base de datos. Solo traduce a 409 la violación de `users_email_key`.
  - La contraseña se limita a 72 bytes UTF-8 con `@MaxBytes(72)`, no a 72 caracteres. Con caracteres multibyte, BCrypt lanzaría un error y el registro daría 500.
  - El esquema `bearer` también se acepta en minúsculas (RFC 7235).
- Comprobación manual del paso 6, con la aplicación real y un PostgreSQL desechable:
  - con `dev` se aplican los usuarios de ejemplo;
  - sin `dev` arranca, salvo cuando ya existe una migración posterior a la de los usuarios de ejemplo: entonces Flyway falla con `Detected applied migration not resolved locally`. Se documentó en `docs/deployment.md`, sin relajar la validación. **Resuelto después:** tras la revisión del PR #65, los usuarios de ejemplo pasan a ser el callback `db/seed/afterMigrate.sql`, que no queda en el historial de Flyway;
  - sin `JWT_SECRET` no arranca;
  - el inicio de sesión del operador de ejemplo y `/users/me` funcionan con `curl`.
- Fuera de alcance, anotado para el issue #42: el token se valida al llamar a `currentUserId()`, así que una petición sin token con un cuerpo no válido recibe 422 antes que 401, y un usuario borrado conserva el acceso hasta que caduca su token.
