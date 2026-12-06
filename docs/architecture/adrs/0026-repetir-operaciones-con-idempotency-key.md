---
status: proposed
date: 2026-12-06
---

# Repetir sin duplicar las operaciones del usuario con la cabecera `Idempotency-Key`

Derivado del [DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (7.2 y sección 8). Complementa [0008](0008-convenciones-api-rest-y-contrato-openapi.md), que sigue vigente: añade una convención que todos los servicios aplican igual.

## Contexto

- Algunas operaciones del usuario se pueden repetir sin querer: un móvil que pierde la respuesta y vuelve a subir la misma foto (DD-005, #199), o unir y separar reportes (DD-004). Si el servidor las ejecuta dos veces, duplica datos.
- Varios DD ya cuentan con una cabecera común para esto: el DD-004 (unir y separar, con 409 si se reutiliza la clave con otro cuerpo) y el DD-005 (un UUID por fichero, que se conserva al reenviarlo).
- Las llamadas entre servicios no la necesitan: usan el `eventId` del sobre común ([ADR-0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md)), como recuerda el DD-002.
- Criterio medible: la misma petición enviada dos veces con la misma clave produce un solo efecto, y la segunda respuesta es igual a la primera.

## Opciones consideradas

1. **Una cabecera común, `Idempotency-Key`**, con un UUID que genera el cliente, en las operaciones que la declaren.
2. Que cada DD resuelva los duplicados a su manera (un campo en el cuerpo, una comprobación propia). Cada pantalla y cada servicio lo haría distinto.
3. No hacer nada y aceptar los duplicados. No cumple el DD-004 ni el DD-005.

## Decisión

Opción 1.

- **Qué operaciones:** las que crean o cambian datos y el usuario puede repetir sin querer. Cada spec dice si su operación la usa. Las primeras son la subida de adjuntos (DD-005) y unir y separar reportes (DD-004).
- **El cliente:** genera un UUID por operación y lo conserva si la repite, aunque cambie de pantalla.
- **El servidor:** guarda la clave junto con el usuario, la operación y una huella del cuerpo, y la respuesta que dio. Con la misma clave:
  - si el cuerpo es el mismo, devuelve la misma respuesta sin volver a ejecutar nada;
  - si el cuerpo es otro, responde `409` con el código `IDEMPOTENCY_KEY_REUSED`;
  - si la primera petición sigue en curso, responde `409` con `IDEMPOTENCY_KEY_IN_PROGRESS`.
- **En una operación que la exige,** si falta la cabecera o no es un UUID, responde `400`. Las operaciones que ya existen no cambian hasta que su spec la adopte.
- **Alcance de la clave:** el usuario que la envía. La misma clave de dos usuarios distintos son dos operaciones.
- **Cuánto se guarda:** 24 horas, como propuesta. Lo ajusta la primera spec que la implante.
- **Dónde se guarda:** cada servicio, en su propia base de datos. La primera spec que la implante fija la tabla y su limpieza.
- **En el contrato OpenAPI:** cada operación que la usa declara la cabecera y sus `409`.

## Consecuencias

- (+) Una sola forma de reintentar sin duplicar, igual en todos los servicios y pantallas.
- (+) El frontend puede reintentar una subida o una unión sin miedo.
- (−) El servidor guarda claves y respuestas durante un tiempo, y hay que limpiarlas.
- (−) Cada operación que la adopta tiene que probar los tres casos (misma clave, otro cuerpo y en curso).
- Criterio para revisar la decisión: si 24 horas no cubren los reintentos reales (por ejemplo, un móvil sin conexión durante días), se amplía en la spec que lo detecte.

## Verificación

En cada operación que la adopte:

- un test de integración con la misma petición dos veces y la misma clave da un solo efecto y la misma respuesta;
- con la misma clave y otro cuerpo, `409 IDEMPOTENCY_KEY_REUSED`;
- sin la cabecera, `400`;
- el contrato OpenAPI declara la cabecera.
