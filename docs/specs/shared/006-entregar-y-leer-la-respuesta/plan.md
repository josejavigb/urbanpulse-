# Plan · 006 · Entregar un evento y leer la respuesta del servicio

Spec: [spec.md](spec.md) · Issue: #412

Todo el cambio vive en `shared.delivery`. `deliver` no cambia de comportamiento: los pasos 1 a 4 añaden el camino nuevo al lado del que ya existe, y el paso 5 demuestra con los tests de siempre que el viejo sigue igual.

## Pasos

### 1. Contrato y receptor de pruebas

- Ficheros:
  - `shared/delivery/ServiceDeliveryClient.java`: `<T> DeliveryReply<T> deliverAndRead(String destination, EventEnvelope envelope, Class<T> responseType)`, con su Javadoc (qué devuelve y qué lanza, como `deliver`).
  - `shared/delivery/DeliveryReply.java`: `record DeliveryReply<T>(boolean delivered, int statusCode, T body)`.
  - `src/test/.../shared/delivery/internal/FakeReceiver.java`: que pueda responder con un cuerpo, un `Content-Type` y, para el paso 4, enviar las cabeceras y quedarse callado.
- Test que lo demuestra: compila, y `FakeReceiver` sigue sirviendo a los tests que ya lo usan.
- Verificar: `./mvnw -Dtest='HttpServiceDeliveryClientTest,DeliveryRecoveryIntegrationTest' test`
- [x] Hecho

### 2. Leer un 2xx legible (criterios 1, 2 y 8)

- Ficheros: `shared/delivery/internal/HttpServiceDeliveryClient.java`.
  - El intento recibe cómo leer el cuerpo: `deliver` sigue con `BodyHandlers.discarding()`; `deliverAndRead` lee como mucho `max-response-bytes + 1` bytes, dentro del tiempo que le queda al intento (`sendAsync` y espera con el plazo), para que una respuesta lenta no se escape del plazo.
  - La clasificación de la respuesta (2xx, 401/403, redirección, transitorio, definitivo) sale a un método que usan los dos, sin cambiar su lógica.
  - Lectura con el `JsonMapper` del proyecto y `FAIL_ON_UNKNOWN_PROPERTIES` desactivado de forma explícita (lector tolerante), sin depender del valor por defecto de Jackson 3.
  - El log del 2xx escribe código, tamaño, `eventId` y `type`; nunca el cuerpo.
- Test que lo demuestra, en `HttpServiceDeliveryClientTest`:
  - `deliverAndRead_withReadableJson_returnsTheBody` (201 y 200).
  - `deliverAndRead_ignoresUnknownFields`.
  - `deliverAndRead_neverLogsTheBody` (con un `ListAppender` de Logback, el cuerpo de prueba no aparece en ninguna línea).
- Verificar: `./mvnw -Dtest=HttpServiceDeliveryClientTest test`
- [x] Hecho

### 3. Un 2xx ilegible es un fallo definitivo (criterio 3)

- Ficheros:
  - `HttpServiceDeliveryClient.java`: cuerpo vacío, `Content-Type` que no es JSON (`application/json` o `*+json`), JSON mal formado, JSON que no encaja con el tipo, o más de `max-response-bytes` → `failedEvents.record(destino, sobre, código 2xx)`, `sli_failed_events` y `DeliveryReply(false, código, null)`. El circuito cuenta el 2xx como éxito: el servicio funciona, lo raro es la respuesta.
  - `shared/delivery/internal/DeliveryProperties.java`: `maxResponseBytes`, con validación (mayor que 0).
  - `application.yml`: `urbanpulse.delivery.max-response-bytes: ${URBANPULSE_DELIVERY_MAX_RESPONSE_BYTES:262144}`.
- Test que lo demuestra, en `HttpServiceDeliveryClientTest`, uno por caso y comprobando que `FakeReceiver` recibió una sola petición (no se reintenta):
  - `deliverAndRead_withEmptyBody_recordsAFailedEvent`
  - `deliverAndRead_withNonJsonContentType_recordsAFailedEvent`
  - `deliverAndRead_withMalformedJson_recordsAFailedEvent`
  - `deliverAndRead_withJsonOfAnotherShape_recordsAFailedEvent`
  - `deliverAndRead_aboveMaxResponseBytes_recordsAFailedEvent` (y uno justo en el límite, que sí se lee)
- Verificar: `./mvnw -Dtest=HttpServiceDeliveryClientTest test`
- [x] Hecho

### 4. Las mismas reglas que `deliver` (criterios 4, 5, 6 y 9)

- Ficheros: `HttpServiceDeliveryClient.java`, si los tests destapan algo que el paso 2 no dejó compartido.
- Test que lo demuestra, en `HttpServiceDeliveryClientTest`:
  - `deliverAndRead_retriesTransientFailures_thenThrows` (503 y error de red).
  - `deliverAndRead_withSlowBody_countsAgainstTheAttemptTimeout` (cabeceras a tiempo y cuerpo que no llega: fallo transitorio, no se queda colgado).
  - `deliverAndRead_withAuthError_throwsAndCounts` (401 y `sli_outbox_auth_errors`).
  - `deliverAndRead_withPermanentRejection_recordsAFailedEvent` (422).
  - `deliverAndRead_withoutConfiguredDestination_throws`.
  - `deliverAndRead_andDeliver_shareTheCircuit` (abre el circuito con uno y el otro lo encuentra abierto).
- Verificar: `./mvnw -Dtest=HttpServiceDeliveryClientTest test`
- [x] Hecho

### 5. `deliver` sigue igual (criterio 7)

- Ficheros: ninguno nuevo. Si alguno de estos tests necesita cambiar una aserción, se para y se revisa el paso 2.
- Test que lo demuestra: los que ya existen, sin tocar sus aserciones: `HttpServiceDeliveryClientTest` (los de `deliver`), `DeliveryRecoveryIntegrationTest`, `FailedEventsIntegrationTest`, `FailedEventAdminIntegrationTest` y los de la auditoría (`AuditDeliveryIntegrationTest`, `AuditDeliveryLocalModeTest`).
- Verificar: `./mvnw -Dtest='HttpServiceDeliveryClientTest,DeliveryRecoveryIntegrationTest,FailedEventsIntegrationTest,FailedEventAdminIntegrationTest,AuditDelivery*' test`
- [x] Hecho

### 6. Documentación

- Ficheros:
  - `docs/deployment.md`: `URBANPULSE_DELIVERY_MAX_RESPONSE_BYTES` en la tabla de "Entrega a los servicios".
  - `AGENTS.md`: en "Canal de entrega a los servicios", una frase sobre `deliverAndRead`.
  - `.agents/skills/backend-module/references/examples.md`: el ejemplo de entrega con lectura, y `.claude/` regenerado con `sync-claude`.
  - `CHANGELOG.md`, en `[Unreleased]`.
  - La spec pasa a `implementada`.
- Test que lo demuestra: el job `build` comprueba que `.claude/` coincide con `sync-claude`.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --short`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: 3019 tests, 0 fallos, 0 errores, 0 saltados
- [x] Cada criterio de aceptación tiene su test (en `HttpServiceDeliveryClientReadTest`, una clase aparte para no tocar los tests de `deliver`):
  - Criterio 1 → `HttpServiceDeliveryClientTest.deliverAndRead_withReadableJson_returnsTheBody`
  - Criterio 2 → `deliverAndRead_ignoresUnknownFields`
  - Criterio 3 → `deliverAndRead_withUnreadableBody_recordsAFailedEventWithoutRetrying` (siete casos) y `deliverAndRead_aboveMaxResponseBytes_recordsAFailedEvent_andAtTheLimitReadsIt`
  - Criterio 4 → `deliverAndRead_retriesTransientFailures_thenThrows` y `deliverAndRead_withSlowBody_countsAgainstTheAttemptTimeout`
  - Criterio 5 → `deliverAndRead_withAuthError_throwsAndCounts`, `deliverAndRead_withoutConfiguredDestination_throws` y `deliverAndRead_findsTheCircuitOpenedByDeliver`
  - Criterio 6 → `deliverAndRead_withPermanentRejection_recordsAFailedEvent`
  - Criterio 7 → los tests del paso 5, sin cambios en sus aserciones
  - Criterio 8 → `deliverAndRead_neverLogsTheBody`
  - Criterio 9 → `deliverAndRead_andDeliver_shareTheCircuit` y `deliverAndRead_findsTheCircuitOpenedByDeliver`
- [x] `docs/api/openapi.json` no cambia (no hay rutas nuevas)
- [x] `ModularityTests` en verde (`DeliveryReply` en el paquete público de `shared.delivery`)
- [x] Subagente `spec-verifier`: listo, sin bloqueantes; sus menores, corregidos
- [x] `/code-review` sobre el diff: encontró que un 4xx con el cuerpo lento se reintentaba como transitorio; arreglado (solo se lee el cuerpo de los 2xx) con su regresión, `deliverAndRead_withASlowErrorBody_classifiesByTheStatusLikeDeliver`

## ¿Qué haría fallar esto?

- Que al sacar la clasificación a un método común cambie algo de `deliver` → lo detectan los tests del paso 5, que no se tocan.
- Que el tiempo de espera de la petición no cubra el cuerpo y una respuesta lenta se quede colgada → `deliverAndRead_withSlowBody_countsAgainstTheAttemptTimeout`.
- Que Jackson 3 falle con campos desconocidos por su valor por defecto → se desactiva de forma explícita y lo prueba `deliverAndRead_ignoresUnknownFields`.
- Que una respuesta enorme llene la memoria antes de comprobar el tamaño → se lee como mucho `max-response-bytes + 1`; lo prueba el caso del límite.

## Riesgos y notas

- `responseType` es una `Class<T>`: vale para un record, no para tipos genéricos como `List<X>`. Si P5 necesitara una lista, la envuelve en un record.
- Las dos preguntas abiertas de la spec (256 KiB y el reenvío manual) no bloquean el plan: el tamaño es configurable y el reenvío manual sigue como `deliver`.
