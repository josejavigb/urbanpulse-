# Plan · 004 · Canal común de entrega a los servicios

Spec: [spec.md](spec.md)

## Pasos

### 1. Resilience4j con Spring Boot 4 (H-4)

- Ficheros:
  - `pom.xml`: `io.github.resilience4j:resilience4j-spring-boot4` 2.4.0 (ADR-0025). Se usa su API por código (los registros de *Retry* y *Circuit Breaker*), sin anotaciones ni AOP.
  - nuevo `shared/delivery/Resilience4jStartupTest`.
- Test que lo demuestra (criterio 21, primera parte): la aplicación arranca con la dependencia, y `RetryRegistry` y `CircuitBreakerRegistry` están en el contexto; sus métricas aparecen en el registro de Micrometer.
- Verificar: `./mvnw -Dtest='Resilience4jStartupTest,ModularityTests' test`
- [x] Hecho

### 2. Registro de eventos: reenvío periódico y borrado al completar

- Ficheros:
  - `application.yml`: `spring.modulith.events.completion-mode: delete` y las dos propiedades del reenvío (`urbanpulse.events.resubmit-interval: ${URBANPULSE_EVENTS_RESUBMIT_INTERVAL:15s}`, `urbanpulse.events.resubmit-older-than: ${URBANPULSE_EVENTS_RESUBMIT_OLDER_THAN:30s}`).
  - nuevo `shared/events/IncompletePublicationResubmitter.java`: tarea con `@Scheduled(fixedDelay…)` que llama a `IncompleteEventPublications.resubmitIncompletePublicationsOlderThan`. En `src/test/resources/application.properties`, el intervalo apagado (`-`) salvo en sus tests, como las demás tareas.
  - `shared/observability/OutboxMetrics.java`: el Javadoc deja de decir que las completadas no se borran. El código ya cumple el criterio 4: un listener visto una vez se queda con su gauge a 0.
  - Tests de otros bloques que comprueban publicaciones completadas (criterio 5): `IncidentCreatedLegacyEventIntegrationTest`, `IncidentCreationAuditIntegrationTest`, `IncidentAssignedLegacyEventIntegrationTest`, `PriorityChangedEventIntegrationTest`, `UrbanContextRestartIntegrationTest` y `UrbanContextEventRecoveryTest`. Cada comprobación de "publicación completada" pasa a "ninguna pendiente y la fila borrada", y cada recuento de publicaciones por listener se hace antes de completarse o con el efecto del listener. Sin quitar ninguna aserción.
  - nuevo `shared/events/IncompletePublicationResubmitterIntegrationTest`.
- Test que lo demuestra (criterios 1 a 5):
  - un listener de prueba que falla la primera vez y acierta después recibe el mismo evento del reenvío periódico, sin reiniciar, y su publicación queda borrada;
  - una publicación más reciente que el umbral no se reenvía;
  - `OutboxMetricsIntegrationTest` (adaptado): el gauge de un listener pasa a 0 cuando sus pendientes se completan y se borran;
  - los seis tests adaptados siguen en verde.
- Verificar: `./mvnw -Dtest='IncompletePublicationResubmitterIntegrationTest,OutboxMetricsIntegrationTest,IncidentCreatedLegacyEventIntegrationTest,IncidentCreationAuditIntegrationTest,IncidentAssignedLegacyEventIntegrationTest,PriorityChangedEventIntegrationTest,UrbanContextRestartIntegrationTest,UrbanContextEventRecoveryTest' test`
- [x] Hecho

### 3. Sobre, cliente y clasificación de respuestas

- Ficheros (en `shared/delivery/`; lo público en el paquete raíz de `shared.delivery`, lo demás en subpaquetes internos):
  - `EventEnvelope` (con `Actor`), `ServiceDeliveryClient`, `DeliveryResult` y `DeliveryUnavailableException` (transitorio, clave, circuito abierto o destino sin configurar).
  - `DeliveryProperties`: los destinos (`audit`, `external-data`) con su URL y su clave (`URBANPULSE_DELIVERY_<DESTINO>_URL`, `<DESTINO>_SERVICE_KEY`), los tiempos (2 s, 5 s, 15 s), los reintentos (3; 0,5 s y 1 s; ±25 %) y los umbrales del circuito (10, 5, 50 %, 10 s, 2). Sin destinos configurados, arranca igual.
  - `HttpServiceDeliveryClient`: el `HttpClient` del JDK con sus tiempos; `X-Service-Key`, `X-Request-ID` nuevo y JSON; *Retry* y *Circuit Breaker* por destino de los registros de Resilience4j; la clasificación de la tabla del criterio 7; el plazo total de 15 s y `Retry-After`; el log sin `incidentUuid`.
  - tests: `HttpServiceDeliveryClientTest`, sin contexto de Spring y con un receptor simulado del JDK (`FakeReceiver`, sobre `com.sun.net.httpserver.HttpServer`) en un puerto libre; cada código de la tabla es un caso de un test parametrizado.
- Test que lo demuestra (criterios 6 a 10 y 21):
  - cabeceras y cuerpo que llegan al receptor; 200 y 201 entregados;
  - 400, 409 y 422 van a eventos fallidos (con un almacén simulado en este paso); 401 y 403 lanzan y suman la métrica;
  - un receptor que tarda 10 s: tres intentos de 5 s como mucho y menos de 15 s en total; un 503 seguido de un 201 se entrega en el segundo intento; un 429 con `Retry-After: 1` espera un segundo;
  - cinco fallos transitorios abren el circuito y la siguiente llamada no llega al receptor; cinco 422 no lo abren; el circuito de un destino no afecta al otro;
  - sin URL o sin clave, la excepción nombra la variable y ningún valor;
  - el log capturado no contiene el `incidentUuid` ni la clave.
- Verificar: `./mvnw -Dtest=HttpServiceDeliveryClientTest test`
- [x] Hecho

### 4. Tabla de eventos fallidos

- Ficheros:
  - nueva migración `V202612151300__shared_create_failed_events.sql` (tabla, clave primaria e índice de la spec).
  - `shared/delivery/`: la entidad y el repositorio (internos), y `FailedEvents` (API pública de `shared.delivery`): guardar de forma idempotente en su propia transacción (`REQUIRES_NEW`; si ya estaba, actualiza el código y la fecha, que es lo que pide el criterio 14), listar con cursor, buscar, borrar y actualizar el código. La limpieza diaria de los de más de 30 días, como tarea con su cron apagable en los tests.
  - `HttpServiceDeliveryClient` usa `FailedEvents` en lugar del almacén simulado, y suma `sli_failed_events_total`.
  - tests: `FailedEventsIntegrationTest`.
- Test que lo demuestra (criterios 12, 17 y 19, y la parte de guardar del 7):
  - el mismo evento y destino dos veces dejan una fila; el mismo evento a dos destinos, dos;
  - si guardar falla, el cliente lanza y la publicación queda pendiente;
  - la limpieza borra solo los de más de 30 días;
  - la métrica sube con cada fallido nuevo y no lleva ids.
- Verificar: `./mvnw -Dtest='FailedEventsIntegrationTest,HttpServiceDeliveryClientTest,DatabaseMigrationTest' test`
- [x] Hecho

### 5. Ensayo H-1 de punta a punta

- Ficheros: nuevo `shared/delivery/DeliveryRecoveryIntegrationTest`, con un listener de prueba (solo en los tests) que entrega `AuditableAction` a un destino `test` con el cliente, y un receptor simulado idempotente que guarda el `eventId`.
- Test que lo demuestra (criterios 2 y 11):
  - con el receptor caído, la publicación queda pendiente; al levantarlo, el reenvío periódico la entrega con el mismo `eventId`;
  - el receptor guarda y corta la conexión antes de responder: el reenvío vuelve a enviar el mismo `eventId` y el receptor acaba con una sola acción.
- Verificar: `./mvnw -Dtest=DeliveryRecoveryIntegrationTest test`
- [x] Hecho

### 6. Rol en el directorio y endpoints del `ADMIN`

- Ficheros:
  - `identity/UserDirectory.java` y `DatabaseUserDirectory.java`: `roleOf(userId)`, como `nameOf`.
  - nuevos `identity/FailedEventAdminService` (exige `ADMIN`, lista, reenvía con el cliente, publica `FAILED_EVENT_RESENT` si algo cambia) y `identity/web/FailedEventController`, con sus DTO y el error `FAILED_EVENT_NOT_FOUND`. `DELIVERY_UNAVAILABLE` (503) es una `DomainException` de `shared.delivery`.
  - `docs/api/openapi.json` regenerado.
  - frontend: el texto de la acción `FAILED_EVENT_RESENT` en la lista de acciones de la auditoría (`frontend/src/features/identity/admin/adminMessages.ts`), con su test.
  - tests: `FailedEventControllerTest` (web) y `FailedEventAdminIntegrationTest`, y los de `roleOf` en `DatabaseUserDirectoryTest` y `DatabaseUserDirectoryIntegrationTest`.
- Test que lo demuestra (criterios 13 a 16 y 18):
  - el `ADMIN` lista con cursor, del más reciente al más antiguo, sin el sobre;
  - reenviar con 201 borra la fila (200, `delivered: true`); con 422 la actualiza (200, `delivered: false`); con 503 o el circuito abierto, 503 `DELIVERY_UNAVAILABLE` y la fila igual;
  - se audita solo si la fila cambia, sin el sobre;
  - 404 si no existe; sin token, 401; `OPERATOR`, `AUDITOR` y el resto, 403;
  - `roleOf` con usuario, inexistente, `null` y fallo de la consulta.
- Verificar: `./mvnw -Dtest='FailedEventControllerTest,FailedEventAdminIntegrationTest,DatabaseUserDirectoryTest,DatabaseUserDirectoryIntegrationTest,OpenApiContractTest' test` y `cd frontend && npm run lint && npm run build && npm test`
- [x] Hecho

### 7. Alertas y tablero

- Ficheros:
  - `observability/prometheus/rules.yml`: `FailedEventsAppeared` (crítica, cualquier aumento de `sli_failed_events_total`), `OutboxAuthErrors` (crítica) y `DeliveryCircuitOpen` (advertencia a 1 min y crítica a 10 min, con la métrica de estado de Resilience4j). Fuera el comentario de cabecera que las dejaba para la #241.
  - `observability/prometheus/rules.test.yml`: un caso que salta y otro que no para cada una.
  - `observability/grafana/dashboards/resilience.json`: paneles de fallidos, errores de clave y estado del circuito por destino, sin `vector(0)`; la descripción al día.
- Test que lo demuestra (criterio 20): el job `observability` del CI (`promtool test rules` y la comprobación de `vector(0)`), que se ejecuta también en local.
- Verificar: `docker run --rm -v "$PWD/observability/prometheus:/p" --entrypoint promtool prom/prometheus:v3.5.0 test rules /p/rules.test.yml`
- [x] Hecho

### 8. Documentación

- Ficheros:
  - `docs/deployment.md`: las variables nuevas (URL y clave por destino, tiempos, reintentos, circuito, reenvío) con sus valores por defecto, y que la clave es un secreto.
  - `docs/architecture.md`: `failed_events` en las tablas y el canal de entrega en `shared`.
  - `AGENTS.md` ("Estado de implantación"): el canal de entrega, cómo usarlo desde un listener y `roleOf`.
  - la skill `backend-module` (`.agents/`, después `sync-claude`): un ejemplo corto de listener que entrega con `ServiceDeliveryClient`.
  - `CHANGELOG.md` (Added) y la spec en `implementada`.
- Test que lo demuestra: el job `build` comprueba `.claude/`; revisión de enlaces.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --short .claude`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 2583, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- [x] Frontend: `npm run lint && npm run build && npm test` en verde (66 ficheros, 821 tests)
- [x] `promtool test rules` en verde (15 reglas)
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 a 5 → paso 2
  - Criterios 6 a 10 → `HttpServiceDeliveryClientTest`
  - Criterios 2 y 11 → `DeliveryRecoveryIntegrationTest`
  - Criterios 12, 17 y 19 → `FailedEventsIntegrationTest`
  - Criterios 13 a 16 → `FailedEventControllerTest`, `FailedEventAdminIntegrationTest`
  - Criterio 18 → tests de `roleOf`
  - Criterio 20 → `rules.test.yml`
  - Criterio 21 → `Resilience4jStartupTest` y los tests del circuito de `HttpServiceDeliveryClientTest`
- [x] `docs/api/openapi.json` regenerado
- [x] `workspace.dsl` y ADR: no cambian (el canal ya está en el modelo como `Futuro` con los servicios)

## ¿Qué haría fallar esto?

- El reenvío periódico entrega dos veces un evento cuyo listener todavía está trabajando (una entrega de hasta 15 s con un umbral de 30 s) → los listeners son idempotentes; el umbral es el doble del plazo total, y el test del paso 2 lo comprueba con un listener lento.
- Con el borrado al completar, un test de otro bloque comprueba filas que ya no existen → el paso 2 los adapta todos; la suite completa lo detecta.
- `resilience4j-spring-boot4` registra algo que choca con Spring Boot 4.0.5 → el paso 1 va primero y lo comprueba antes de escribir el cliente.
- El receptor simulado en un puerto fijo choca con otros tests → cada test usa un puerto libre (puerto 0).
- Los tiempos de los tests de reintentos alargan la suite → se configuran más cortos en esos tests (por ejemplo, 50 ms de espera), salvo el del plazo total, que comprueba los valores reales.

## Riesgos y notas

- **Toca tests de otros bloques** (paso 2): `incidents` (Fernando), `lifecycle` (José) y `urbancontext` (Juanjo). Solo se adapta cómo comprueban que el evento se procesó; se les pide la revisión.
- **Toca el frontend** (paso 6): una línea con el texto de la acción nueva en la auditoría.
- No envía nada a ningún servicio real: el primer uso llega con los listeners de José y Juanjo.
- **Durante el build:** Modulith, al reenviar, solo mira la fecha de publicación, y repetía en cada pasada una entrega reenviada que seguía en marcha. El reenvío cuenta ahora el umbral desde la publicación o desde el último reenvío (criterio 1 de la spec, ampliado), con su test.
- **En la verificación:** el plazo total de la primera llamada se quedaba guardado en la configuración de reintentos del registro de Resilience4j, y a partir de ahí no se reintentaba nada. Arreglado (el plazo viaja con cada fallo) con su test de regresión, y la alerta de circuito abierto cuenta también `half_open`, con su test.
- **En el `/code-review`:** un sobre con un valor `null` en `data` no se podía crear; un 1xx o 3xx (una redirección) se trataba como rechazo definitivo; una URL o una clave mal escritas daban 500 y dejaban un permiso del circuito sin devolver. Arreglados con sus tests de regresión (`EventEnvelopeTest` y `HttpServiceDeliveryClientTest`): las redirecciones y lo mal configurado lanzan `DeliveryUnavailableException` nombrando la variable. Además, el índice de `failed_events` sigue el orden de la lista y el reenvío del `ADMIN` ya no tiene una transacción abierta durante la llamada HTTP.
- **Durante el build:** los tests de publicaciones en formato antiguo leen la publicación antes del commit y después meten una copia pendiente (`EventPublicationTestSupport`), porque al completarse se borra.
