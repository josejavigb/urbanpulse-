---
estado: aprobada        # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: []                  # no implementa un RF: verifica el contrato de la API de todos (ADR-0008)
autor: Ignacio
fecha: 2026-10-28
---

# 007 · Test de contrato OpenAPI

Issue: #39

## Objetivo

ADR-0008 pide una instantánea versionada del contrato de la API, `docs/api/openapi.json`, que el CI compara en cada PR:

- un cambio de contrato que nadie ha querido rompe el CI;
- un cambio intencionado se ve en el diff del PR;
- el frontend generará sus tipos a partir de ese fichero.

Hoy no existe. springdoc ya está en la 3.x (PR #88), así que falta el test y la primera instantánea.

Además, casi todos los endpoints piden token y Swagger UI no tiene forma de enviarlo. El contrato declara el esquema Bearer (JWT) para que Swagger muestre el botón "Authorize" y se puedan probar los endpoints protegidos.

## Alcance

- Incluye:
  - `OpenApiContractTest`: compara `/v3/api-docs` con `docs/api/openapi.json` y la regenera con `-DupdateSnapshot=true`.
  - La primera instantánea, escrita con las claves ordenadas y formateada, para que los diffs se lean bien y dos PR choquen lo menos posible.
  - La descripción de la API en el contrato: título `UrbanPulse API`, versión `v1` y el esquema de seguridad `bearerAuth` (HTTP Bearer, formato JWT), exigido por defecto en todos los endpoints.
  - Los endpoints públicos de `identity` se declaran sin seguridad: `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, y los `GET` de categorías y departamentos (listado y uno por id; spec `identity/006`, PR #94).
  - La guía:
    - `docs/api/README.md`: cómo regenerar y cómo resolver un conflicto en la instantánea;
    - skill `testing`: el test real, que sustituye al esqueleto;
    - skill `backend-module`: cómo declarar un endpoint público.
- Fuera de alcance:
  - Generar los tipos del frontend con `openapi-typescript` (lo hará el frontend).
  - Documentar en el contrato las respuestas de error (401, 403, 404, 422…) de cada endpoint. Hoy springdoc solo describe la respuesta correcta; los errores siguen el formato común de la spec `identity/002`.
  - Declarar públicos los endpoints de otros bloques: hoy no hay ninguno. Cada bloque lo hará en su código con la guía.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado que `docs/api/openapi.json` coincide con el contrato que genera la aplicación, cuando se ejecuta `./mvnw -B verify`, entonces `OpenApiContractTest` pasa.
2. Dado un cambio en la API sin regenerar la instantánea (un endpoint, un campo o un parámetro nuevo, o uno que desaparece), cuando se ejecuta el test, entonces falla, muestra las diferencias y dice cómo regenerarla.
3. Dado `-DupdateSnapshot=true`, cuando se ejecuta el test, entonces reescribe `docs/api/openapi.json` con el contrato actual y pasa. Si se regenera dos veces sin cambiar el código, el fichero es idéntico byte a byte: claves ordenadas, sangría de 2 espacios, finales de línea LF y salto de línea final.
4. Dado que `docs/api/openapi.json` no existe, cuando se ejecuta el test sin `-DupdateSnapshot=true`, entonces falla y dice cómo generarla. No la crea por su cuenta: si alguien la borra, el CI no puede quedar en verde sin comprobar nada.
5. Dado el contrato generado, entonces tiene:
   - el título `UrbanPulse API` y la versión `v1`;
   - el esquema `bearerAuth` (`type: http`, `scheme: bearer`, `bearerFormat: JWT`), exigido por defecto;
   - `POST /api/v1/auth/register`, `POST /api/v1/auth/login` y los `GET` de `/api/v1/categories` y `/api/v1/departments` (listado y por id) sin seguridad (`security: []`);
   - `GET /api/v1/users/me`, `/api/v1/incidents` y la administración de los catálogos (`POST`, `PATCH`, `:deactivate` y `:activate`), con `bearerAuth`.
6. Dada la aplicación arrancada, `/v3/api-docs` responde 200 y Swagger UI carga (`/swagger-ui/index.html`). Con el esquema del criterio 5, Swagger muestra el botón "Authorize".
7. Después del cambio, `ModularityTests` pasa y `./mvnw -B verify` pasa entero, también en el CI.

## Contrato (ADR-0008)

No hay endpoints nuevos. Cambia la descripción de la API en `/v3/api-docs`:

```json
{
  "info": { "title": "UrbanPulse API", "version": "v1" },
  "components": { "securitySchemes": {
    "bearerAuth": { "type": "http", "scheme": "bearer", "bearerFormat": "JWT" } } },
  "security": [ { "bearerAuth": [] } ],
  "paths": { "/api/v1/auth/login": { "post": { "security": [], ... } }, ... }
}
```

Un endpoint público se declara así en su controlador:

```java
@SecurityRequirements   // sin seguridad en el contrato: no pide token
@PostMapping("/login")
TokenResponse login(...) { ... }
```

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios de esquema.

## Impacto en otros módulos

- **Todos:** cada PR que cambie la API tiene que regenerar `docs/api/openapi.json` (`./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`) y subirla, o el CI falla. Si el fichero choca con otro PR, se trae `develop` y se regenera: no se resuelve a mano.
- **Endpoints públicos de otros bloques:** se anotan con `@SecurityRequirements`. Hoy no hay ninguno.
- **Frontend:** ya puede generar sus tipos desde `docs/api/openapi.json`.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` Sin instantánea, el test falla en lugar de crearla (decisión de Ignacio, 2026-10-28). La guía de la skill `testing` decía lo contrario y se corrige.
- `[CONFIRMADO]` El contrato declara el esquema Bearer, exigido por defecto, y el título y la versión de la API (decisión de Ignacio, 2026-10-28).
- `[CONFIRMADO]` La instantánea se escribe con las claves ordenadas y formateada, y un conflicto se resuelve regenerándola (decisión de Ignacio, 2026-10-28).
- `[INFERIDO]` El test compara el JSON por su contenido, no como texto: un cambio de formato no lo rompe, pero cualquier cambio de contrato sí.
- `[INFERIDO]` El test vive en el paquete raíz de los tests (`com.urbanpulse.backend`), como `ModularityTests`, porque cubre la API de todos los bloques. Usa `TestcontainersConfiguration`, como los demás tests de integración, para compartir el contexto y no arrancar otro PostgreSQL.
- `[INFERIDO]` La configuración del contrato (título, versión y esquema) va en `shared.web`, junto al manejador de errores, porque es de toda la API y la mantiene P1.
- `[INFERIDO]` La seguridad se exige por defecto y los públicos se marcan uno a uno: así un endpoint nuevo aparece protegido aunque su autor no haga nada, que es lo habitual.
- `[INFERIDO]` Los listados de categorías y departamentos son públicos en el contrato, aunque con `includeInactive=true` piden un token de `ADMIN`. OpenAPI permite declarar la seguridad como opcional, pero las anotaciones de springdoc no, y hacerlo a mano no compensa para dos endpoints: el parámetro lo explica, y ese caso se prueba con `curl` o desde el frontend, no desde Swagger.
- `[INFERIDO]` `OpenApiDocsIntegrationTest` (regresión del PR #88) se mantiene: comprueba que la definición y Swagger UI cargan, y el test nuevo comprueba el contenido.

## Preguntas abiertas

- Ninguna.
