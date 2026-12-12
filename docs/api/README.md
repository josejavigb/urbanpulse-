# Contrato de la API

`openapi.json` es la **instantánea** del contrato que genera springdoc a partir del código (ADR-0008, spec `identity/007`). No se edita a mano.

- La verifica `OpenApiContractTest` en cada `./mvnw -B verify`, también en el CI. Si el contrato cambia sin regenerarla, el test falla y dice qué rutas JSON han cambiado. Si el fichero no existe, también falla.
- **Cambio intencionado:** regenera la instantánea y súbela en el mismo PR. El diff del PR muestra exactamente qué cambió en la API.

  ```bash
  ./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test
  ```

  Necesita Docker en marcha, como el resto de tests de integración: la aplicación arranca con PostgreSQL en Testcontainers.

- **Conflicto en `openapi.json` con otro PR:** no lo resuelvas a mano. Trae `develop` a tu rama, quédate con cualquiera de las dos versiones y regenera con el comando de arriba: el fichero sale del código ya fusionado.
- El fichero se escribe siempre igual (claves ordenadas, sangría de 2 espacios y LF, también en Windows), así que regenerarlo sin cambiar la API no deja diff.
- **Seguridad:** todos los endpoints piden el token (`bearerAuth`, JWT) salvo los que se marcan públicos con `@SecurityRequirements` (skill `backend-module`). En Swagger UI, el botón "Authorize" recibe el token de `POST /api/v1/auth/login`.
- El frontend genera sus tipos TypeScript a partir de este fichero (`openapi-typescript`).

## Paginación de los listados (DD-001, RQ-05; spec `shared/003`)

Toda lectura `GET` que devuelve una lista va **paginada por cursor** (`CursorPage`: `pageSize` de 1 a 100 y `pageToken`, ADR-0008). `PaginationContractTest` lo comprueba sobre este fichero en cada PR: si añades un listado sin paginar, el CI se pone en rojo.

Las únicas excepciones, con su motivo, están en `src/test/java/com/urbanpulse/backend/shared/PaginationRule.java`:

| Ruta | Motivo | Tamaño máximo (`maxItems`) |
|---|---|---|
| `/categories` | catálogo cerrado (DD-001, Q-3) | 100 |
| `/departments` | catálogo cerrado | 50 |
| `/departments/{id}/teams` | equipos de un departamento | 50 |
| `/departments/{id}/technicians` | técnicos de un departamento | 200 |
| `/search/districts` | distritos de Málaga | 20 |
| `/priority-suggestions` | una por categoría como mucho | 100 |
| `/search/map-incidents` | selección acotada con `truncated` (ADR-0016) | `limit` (1–1000) |
| `/search/duplicates/{incidentId}` | **temporal**: pendiente de paginar por su dueño (P4, #344) | — |

Un catálogo cerrado declara su `maxItems` con `@ApiResponse(content = @Content(array = @ArraySchema(maxItems = …)))`: documenta un orden de magnitud, el servidor no lo aplica. Si un catálogo crece por encima, se pagina. Las lecturas internas entre módulos no son rutas REST: la de `AssignmentService.incidentIdsAssignedTo` sigue sin paginar (deuda D-L8, #229) hasta que la medición con k6 diga si hace falta.

Cada listado paginado tiene un test que recorre todas las páginas con filas empatadas en el orden y comprueba que no se repite ni se pierde ninguna y que la última trae `nextPageToken` nulo (la tabla está en el plan de la spec `shared/003`).
