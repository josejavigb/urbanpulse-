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
