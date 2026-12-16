# Plan · 015 · Tokens firmados con RS256

Spec: [spec.md](spec.md)

## Pasos

### 1. Leer y comprobar las claves

- Ficheros:
  - nuevo `identity/auth/JwtKeys.java`: lee las dos claves (PEM o Base64 en una línea: quita las líneas `-----BEGIN/END …-----` y los espacios, y decodifica), comprueba que son RSA de 2048 bits o más y que son pareja (firma y verifica una prueba). Los mensajes nombran la variable (`JWT_PRIVATE_KEY` o `JWT_PUBLIC_KEY`), nunca el valor.
  - nuevo `JwtKeysTest`.
- Test que lo demuestra (criterios 6, 9, 10 y 11): `JwtKeysTest`, con pares generados en memoria:
  - acepta PEM y Base64 en una línea, para las dos claves;
  - rechaza una clave que no se puede leer, una EC y una RSA de 1024 bits, nombrando la variable;
  - rechaza una privada y una pública de pares distintos;
  - ningún mensaje contiene el valor de la clave.
- Verificar: `./mvnw -Dtest=JwtKeysTest test`
- [x] Hecho

### 2. Firmar con RS256

- Ficheros:
  - `identity/auth/JwtTokenService.java`: recibe la privada y la pública (`urbanpulse.jwt.private-key` y `urbanpulse.jwt.public-key`), firma con `Jwts.SIG.RS256` y verifica con la pública. Mismos datos y misma duración. Actualizar su Javadoc.
  - `JwtTokenServiceTest`: el mismo conjunto de casos con un par en memoria.
- Test que lo demuestra (criterios 1, 3, 4 y 5):
  - la cabecera dice `RS256` y los datos son los de siempre;
  - un token firmado con otra clave RSA, uno HS256 y uno sin firma dan `InvalidTokenException`;
  - el caducado también, y el de 1 s antes de caducar se acepta (los casos de hoy).
- Verificar: `./mvnw -Dtest='JwtKeysTest,JwtTokenServiceTest' test`
- [x] Hecho

### 3. Variables y arranque

- Ficheros:
  - `application.yml`: `urbanpulse.jwt.private-key: ${JWT_PRIVATE_KEY:}` y `urbanpulse.jwt.public-key: ${JWT_PUBLIC_KEY:}`, en lugar de `secret`.
  - `JwtTokenService`: si faltan las claves y la variable `JWT_SECRET` está definida en el entorno, el mensaje dice que ya no se usa y cómo generar el par (`node scripts/jwt-keys.mjs`).
  - `JwtSecretStartupTest` pasa a `JwtKeysStartupTest`, con `ApplicationContextRunner`.
- Test que lo demuestra (criterios 7 a 11): `JwtKeysStartupTest`:
  - sin una de las dos variables, no arranca y el mensaje la nombra;
  - con solo `JWT_SECRET`, no arranca y lo explica;
  - con una clave inválida, corta o de otro par, no arranca;
  - con un par válido, arranca;
  - en ningún caso aparece el valor de una clave en el mensaje.
- Verificar: `./mvnw -Dtest='JwtKeysStartupTest' test`
- [x] Hecho

### 4. Par de prueba en memoria

- Ficheros:
  - nuevo `src/test/java/com/urbanpulse/backend/TestJwtKeys.java`: genera **una vez por JVM** un par de 2048 bits y lo expone (para que los tests puedan firmar tokens a mano), con un `EnvironmentPostProcessor` (`org.springframework.boot.EnvironmentPostProcessor` en Spring Boot 4) que pone las dos propiedades si no están.
  - nuevo `src/test/resources/META-INF/spring.factories` que lo registra, solo en los tests.
  - `src/test/resources/application.properties`: fuera `urbanpulse.jwt.secret` y su comentario.
  - `AuthenticatedRequestIntegrationTest`, `CategoryApiIntegrationTest` e `IncidentMapAuthenticatedHttpTest`: firman con la privada de `TestJwtKeys` en vez del secreto, con las mismas aserciones.
  - `JwtCurrentUserServiceTest`: `JwtTokenService` con el par de prueba.
- Test que lo demuestra (criterios 2, 14 y 15):
  - los tests anteriores siguen pasando con las mismas aserciones;
  - `git grep -n "jwt.secret\|JWT_SECRET" src/` no devuelve nada salvo el mensaje de `JwtTokenService` (criterio 8) y su test.
- Verificar: `./mvnw -Dtest='AuthenticatedRequestIntegrationTest,CategoryApiIntegrationTest,IncidentMapAuthenticatedHttpTest,JwtCurrentUserServiceTest,AuthControllerTest' test`
- [x] Hecho

### 5. Generador del par

- Ficheros:
  - nuevo `scripts/jwt-keys.mjs`: `crypto.generateKeyPairSync('rsa', { modulusLength: 2048 })`, exporta la privada en PKCS#8 DER y la pública en SPKI DER, en Base64, y escribe `JWT_PRIVATE_KEY=…` y `JWT_PUBLIC_KEY=…`. No escribe ningún fichero.
  - nuevo `scripts/jwt-keys.test.mjs`.
- Test que lo demuestra (criterios 12 y 13):
  - `jwt-keys.test.mjs` ejecuta el script, comprueba las dos líneas, que las claves son RSA de 2048 bits y que firman y verifican;
  - en Java, `JwtKeysTest` ya acepta ese mismo formato (Base64 de PKCS#8 y SPKI).
- Verificar: `node --test scripts/jwt-keys.test.mjs`
- [x] Hecho

### 6. Configuración y scripts

- Ficheros:
  - `.env.example`: el bloque "Seguridad" con `JWT_PRIVATE_KEY=` y `JWT_PUBLIC_KEY=`, que explica que se generan con `node scripts/jwt-keys.mjs >> .env` y que la privada nunca sale del monolito.
  - `docker-compose.yml`: el backend recibe `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` en lugar de `JWT_SECRET`, con el comentario al día.
  - `.github/workflows/ci.yml`, job `performance-smoke`: genera un par de usar y tirar con `node scripts/jwt-keys.mjs` en vez del `openssl rand`. Los jobs `build` y `frontend` no necesitan nada: los tests usan el par en memoria (paso 4).
  - `scripts/performance/run.sh`: la comprobación previa pide las dos variables; su README, al día.
  - `scripts/volume-data/lib/template.mjs` y `args.mjs` (José): el backend de un solo uso recibe un par generado en el momento si no se le dan las variables; sus tests y su README, al día.
- Test que lo demuestra (criterio 16):
  - `node --test 'scripts/volume-data/**/*.test.mjs'`;
  - `bash -n scripts/performance/run.sh`;
  - `docker compose config` con un `.env` de prueba;
  - el job `performance-smoke` en verde en el CI de la PR.
- Verificar: los tres comandos anteriores.
- [x] Hecho

### 7. Documentación

- Ficheros: `README.md` ("Arrancar en local"), `AGENTS.md` ("Arranque local"), `docs/development.md`, `docs/deployment.md`, `scripts/performance/README.md`, `scripts/volume-data/README.md`, una nota en la spec `identity/003` (la firma la sustituye esta spec), `CHANGELOG.md` (Changed, con el aviso de que cada uno genere su par) y la spec en `implementada`.
- Test que lo demuestra (criterio 17): `git grep -n "JWT_SECRET"` fuera de `CHANGELOG.md`, los ADR, los DD y las specs y planes antiguos solo devuelve lo del criterio 8. Las instrucciones dan el comando de Node y el de `openssl`, también para Windows.
- Verificar: el `git grep` anterior y la revisión de enlaces.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 2536, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- [x] `node --test scripts/jwt-keys.test.mjs` (3 de 3) y `node --test 'scripts/volume-data/**/*.test.mjs'` (95 de 95) en verde
- [x] Arranque manual con un par recién generado: el token de login es RS256; `/users/me` y `/users` con el `ADMIN`, 200; un token HS256 antiguo, 401 `INVALID_TOKEN`; con solo `JWT_SECRET`, no arranca y lo explica
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1, 3, 4 y 5 → `JwtTokenServiceTest`
  - Criterio 2 → `AuthenticatedRequestIntegrationTest`, `CategoryApiIntegrationTest`, `IncidentMapAuthenticatedHttpTest`
  - Criterios 6, 9, 10 y 11 → `JwtKeysTest`
  - Criterios 7 a 11 (arranque) → `JwtKeysStartupTest`
  - Criterios 12 y 13 → `scripts/jwt-keys.test.mjs` y `JwtKeysTest`
  - Criterios 14 y 15 → paso 4 (`git grep` y los tests adaptados)
  - Criterio 16 → tests de `scripts/volume-data`, `bash -n` y el job `performance-smoke`
  - Criterio 17 → `git grep` del paso 7
- [x] `docs/api/openapi.json`: no cambia (`OpenApiContractTest` en verde)
- [x] `workspace.dsl` y ADR: no cambian

## ¿Qué haría fallar esto?

- Un test que arranca la aplicación sin el par de prueba (por ejemplo, con su propio `@TestPropertySource` o un `ApplicationContextRunner`) → falla al arrancar; se ve en `./mvnw -B verify`.
- Generar un par RSA por cada contexto de Spring hace lenta la suite → el par se genera una sola vez por JVM y se comparte.
- El `EnvironmentPostProcessor` registrado en el sitio equivocado de Spring Boot 4 no se ejecuta → todos los tests de integración fallan al arrancar; el paso 4 lo detecta enseguida.
- Una clave PEM con saltos de línea en `.env` no la lee Compose → por eso el formato por defecto es Base64 en una línea, y el generador da ese.
- El job `performance-smoke` arranca el backend sin las variables → falla en el CI de la PR.

## Riesgos y notas

- **Toca un bloque ajeno:** `scripts/volume-data` es de José (carga de datos por SQL). El cambio se limita a pasar el par en lugar del secreto; se le pide la revisión.
- Al integrarlo, cada persona tiene que generar su par una vez. Va en el CHANGELOG y en la descripción de la PR.
- `docs/architecture/workspace.json` menciona `JWT_SECRET`, pero es una copia generada y antigua del modelo: no se toca aquí.
