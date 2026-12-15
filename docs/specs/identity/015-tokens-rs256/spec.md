---
estado: borrador        # borrador | aprobada | implementada
modulo: identity
rf: [RF01]
autor: Ignacio
fecha: 2026-12-15
---

# 015 · Tokens firmados con RS256

Issue: #241 (primera parte) · ADR: [0024](../../../architecture/adrs/0024-firmar-los-tokens-con-rs256.md) · Diseño: [DD-001](../../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (6.3, 7.5 y paso 1 de la sección 9) · Sustituye la firma de la spec [`identity/003`](../003-registro-y-login-jwt/spec.md)

## Objetivo

Hoy el token se firma con HS256 y el secreto `JWT_SECRET`: quien lo tenga puede fabricar un token de `ADMIN`. Con los servicios de auditoría y datos externos (ADR-0022), cada uno tendrá que verificar tokens por su cuenta. Esta spec cambia la firma a RS256: `identity` firma con la clave privada y cualquiera puede verificar con la pública, sin poder emitir tokens.

## Alcance

- **Incluye:**
  - `JwtTokenService` firma con RS256 y verifica con la clave pública. El token tiene los mismos datos (`sub`, `roles`, `iat` y `exp` a 1 h).
  - Las variables `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` sustituyen a `JWT_SECRET`, con sus comprobaciones al arrancar.
  - Un generador del par de claves que funcione igual en Linux, macOS y Windows.
  - Los tests generan el par en memoria: se quita el secreto de prueba del repositorio.
  - La configuración que hoy usa `JWT_SECRET`: `.env.example`, `docker-compose.yml`, el job `performance-smoke` del CI, `scripts/performance/run.sh` y `scripts/volume-data`.
  - La documentación de arranque: README, AGENTS.md, `docs/development.md`, `docs/deployment.md` y los README de `scripts/performance` y `scripts/volume-data`.
- **Fuera de alcance:**
  - La verificación en los servicios nuevos: la copia cada dueño en su servicio (ADR-0022), con este mismo formato de clave.
  - La clave de servicio entre servicios (ADR-0023): spec `shared/004`.
  - El identificador de clave (`kid`), JWKS y la rotación sin cortes: ADR-0024 los deja para un ADR nuevo si hicieran falta en AWS.
  - La API: no cambia ninguna ruta ni ningún cuerpo, solo cómo se firma el token.

## Criterios de aceptación

### Token

1. Dado un usuario que inicia sesión, cuando recibe su token, entonces la cabecera del JWT dice `"alg": "RS256"` y lleva los mismos datos que hoy: `sub` con el id, `roles` con su rol, `iat` y `exp` una hora después.
2. Dado un token emitido por la aplicación, cuando se usa en una petición protegida, entonces se acepta como hoy: 200 con el rol permitido y 403 `FORBIDDEN` sin él (spec `identity/005`).
3. Dado un token firmado con **otra** clave RSA, cuando se usa, entonces responde 401 `INVALID_TOKEN`.
4. Dado un token firmado con HS256 (como los de antes del cambio), cuando se usa, entonces responde 401 `INVALID_TOKEN`.
5. Dado un token sin firma (`alg: none`) o caducado, cuando se usa, entonces responde 401 `INVALID_TOKEN`, como hoy.

### Claves y arranque

6. Dado `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` con un par RSA válido, cuando arranca, entonces funciona. Cada variable admite el PEM tal cual (con sus líneas `-----BEGIN …-----`) o su contenido en Base64 en una sola línea, que es como va en `.env`.
7. Dado que falta una de las dos variables, cuando arranca, entonces no arranca, y el mensaje nombra la variable que falta, nunca un valor.
8. Dado solo `JWT_SECRET`, sin las variables nuevas, cuando arranca, entonces no arranca, y el mensaje dice que `JWT_SECRET` ya no se usa y cómo generar el par.
9. Dado una clave que no se puede leer, que no es RSA o que tiene menos de 2048 bits, cuando arranca, entonces no arranca y el mensaje nombra la variable.
10. Dado una privada y una pública que no son pareja, cuando arranca, entonces no arranca: firma y verifica una prueba al arrancar, y el mensaje lo dice.
11. Dado cualquier fallo de arranque de los criterios 7 a 10, entonces ningún valor de clave aparece en el mensaje ni en el log.

### Generador

12. Dado `node scripts/jwt-keys.mjs`, cuando se ejecuta, entonces escribe en la salida dos líneas, `JWT_PRIVATE_KEY=…` y `JWT_PUBLIC_KEY=…`, con un par RSA nuevo de 2048 bits en Base64, listas para añadir a `.env`. No escribe ningún fichero.
13. Dado el par que genera, cuando arranca la aplicación con él, entonces funciona (test de Node que comprueba que firma y verifica, y test de arranque en Java).

### Tests y configuración

14. Dado el repositorio, entonces no hay ninguna clave ni secreto del token: se quita `urbanpulse.jwt.secret` de `src/test/resources/application.properties`, y los tests que arrancan la aplicación reciben un par generado en memoria al empezar.
15. Dado los tests que hoy firman tokens a mano con el secreto (`AuthenticatedRequestIntegrationTest`, `CategoryApiIntegrationTest`, `IncidentMapAuthenticatedHttpTest`, `JwtTokenServiceTest`, `JwtCurrentUserServiceTest` y `JwtSecretStartupTest`), entonces comprueban lo mismo con el par de prueba, sin debilitar ninguna aserción.
16. Dado `docker compose --profile app up`, el job `performance-smoke`, `scripts/performance/run.sh` y `scripts/volume-data`, entonces usan las variables nuevas, y ninguno usa ya `JWT_SECRET`. `scripts/volume-data`, que arranca un backend de un solo uso para crear el esquema, genera un par de un solo uso si no se le dan las variables.
17. Dado la documentación de arranque (README, AGENTS.md, `docs/development.md`, `docs/deployment.md` y los README de los scripts), entonces explica cómo generar el par con `scripts/jwt-keys.mjs`, también en Windows, y ya no menciona `JWT_SECRET`.

## Contrato (ADR-0008)

No cambia ninguna ruta, petición ni respuesta. Solo cambia la firma del token que devuelven `POST /api/v1/auth/register` y `POST /api/v1/auth/login`. El frontend no lee el contenido del token, así que no le afecta. `docs/api/openapi.json` no cambia.

Configuración:

| Variable | Quién la tiene | Formato |
|---|---|---|
| `JWT_PRIVATE_KEY` | Solo el monolito | Clave privada RSA de 2048 bits o más, PKCS#8: PEM, o su contenido en Base64 en una línea |
| `JWT_PUBLIC_KEY` | El monolito y cada servicio que verifique tokens | Clave pública X.509 (`SubjectPublicKeyInfo`): PEM, o su contenido en Base64 en una línea |

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **`scripts/volume-data` (José, carga de datos por SQL):** el backend de un solo uso con el que crea el esquema pasa de un secreto aleatorio a un par de claves aleatorio (criterio 16). Lo revisa José.
- **Servicios nuevos (José y Juanjo):** cuando copien la verificación del token (ADR-0022), usarán `JWT_PUBLIC_KEY` con este formato.
- **Todo el equipo:** al integrar esta spec, cada uno tiene que generar su par una vez con `node scripts/jwt-keys.mjs` y añadirlo a su `.env` (o a su entorno). Los tokens emitidos antes dejan de valer: como mucho, una hora de sesión (ADR-0024).

## Supuestos

- `[CONFIRMADO]` RS256 con un par de 2048 bits, sin `kid` ni JWKS, una sola clave activa y rotación reiniciando (ADR-0024).
- `[CONFIRMADO]` La clave se pasa por variable de entorno en Base64 en una línea, como dice ADR-0024 que fije esta spec. Se admite también el PEM tal cual porque es lo que da `openssl` y cuesta lo mismo leer los dos (el cuerpo del PEM ya es ese Base64).
- `[CONFIRMADO]` El generador es un script de Node (`crypto.generateKeyPairSync`). Node ya hace falta para el frontend, y así funciona igual en Windows, donde `openssl` no viene instalado. Quien prefiera `openssl`, puede usarlo: la documentación da también el comando.
- `[INFERIDO]` Los tests reciben el par en memoria con un `EnvironmentPostProcessor` registrado solo en `src/test/resources`, que genera una vez por JVM un par de 2048 bits si no hay variables. No se añade ninguna dependencia. Se concreta en el plan.
- `[CONFIRMADO]` `scripts/performance/run.sh` solo pide `JWT_SECRET` porque arranca el backend con Compose en cada repetición (`run.sh:70` y `:102`): pasa a pedir las dos variables nuevas.

## Preguntas abiertas

Ninguna.
