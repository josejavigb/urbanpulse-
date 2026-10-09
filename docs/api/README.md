# Contrato de la API

`openapi.json` es la **instantánea** del contrato que genera springdoc a partir del código (ADR-0008). No se edita a mano.

- La crea y la verifica `OpenApiContractTest`. Si el contrato cambia sin regenerarla, el test falla.
- Cambio intencionado: `mvn -Dtest=OpenApiContractTest -DupdateSnapshot=true test`. Sube el fichero; el diff del PR muestra exactamente qué cambió en la API.
- El frontend genera sus tipos TypeScript a partir de este fichero (`openapi-typescript`).

Aparecerá aquí con el primer endpoint y su test de contrato.
