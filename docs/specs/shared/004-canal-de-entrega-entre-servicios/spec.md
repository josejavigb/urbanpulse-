---
estado: implementada    # borrador | aprobada | implementada
modulo: shared          # transversal: la base común del emisor (DD-001, paso 1 de la sección 9)
rf: [RF18]
autor: Ignacio
fecha: 2026-12-15
---

# 004 · Canal común de entrega a los servicios

Issue: #241 (última parte) · ADR: [0023](../../../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md), [0025](../../../architecture/adrs/0025-resiliencia-comun-con-resilience4j.md) y [0004](../../../architecture/adrs/0004-eventos-de-dominio-en-proceso.md) · Diseño: [DD-001](../../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (7.2, 7.4, 7.5, 9 y 10), [DD-002](../../../design-docs/DD-002-servicio-datos-externos.md) y [DD-003](../../../design-docs/DD-003-servicio-auditoria.md) (7.2) y [DD-007](../../../design-docs/DD-007-observabilidad-sli-slo.md) (7.2) · Usa: spec [`shared/005`](../005-auditable-action-ampliada/spec.md) y [`identity/015`](../../identity/015-tokens-rs256/spec.md)

## Objetivo

Con la segunda iteración, el monolito avisará a dos servicios nuevos (auditoría y datos externos) por HTTP desde su registro de eventos (ADR-0023), sin que una caída de un servicio pare a los usuarios ni pierda un evento. Esta spec construye la base común del emisor que el DD-001 (paso 1 de la sección 9) asigna a P1: el reenvío periódico, el cliente HTTP con su clave de servicio y su resiliencia, qué hacer con cada respuesta, la tabla de eventos fallidos con su reenvío y las métricas y alertas. Cada dueño de un servicio la usará después en su listener.

## Alcance

- **Incluye:**
  - **Registro de eventos:** reenvío periódico de las publicaciones incompletas y borrado de cada publicación al completarse (ADR-0023), con la métrica de pendientes adaptada.
  - **Sobre común** (`shared.delivery.EventEnvelope`) y **cliente** (`shared.delivery.ServiceDeliveryClient`) con clave de servicio, tiempos de espera, reintentos y *Circuit Breaker* por destino (Resilience4j, ADR-0025).
  - **Clasificación de las respuestas** de un receptor, con una tabla única para los dos servicios.
  - **Tabla de eventos fallidos** (`failed_events`), su limpieza a los 30 días, y su consulta y reenvío para el `ADMIN`.
  - `UserDirectory.roleOf(userId)`, para el `actor.role` del sobre (con `nameOf` de la spec `shared/005`).
  - Las métricas y alertas que el DD-007 deja a la #241, y sus paneles en el tablero *Resiliencia*.
  - Las hipótesis H-1 (reenvío tras un fallo del listener) y H-4 (Resilience4j con Spring Boot 4), probadas con un receptor simulado.
- **Fuera de alcance:**
  - **Los destinos reales y sus listeners:** el envío a la auditoría (DD-003, paso 3.1, José) y la petición de contexto a datos externos (DD-002, Juanjo). Esta spec no envía nada a ningún servicio de verdad: los servicios todavía no existen.
  - Las propiedades `urbanpulse.audit.mode` y `urbanpulse.context.mode` (ADR-0022): van con cada listener.
  - Los receptores (`/internal/v1/...`), su idempotencia y su comprobación de la clave de servicio: de cada dueño.
  - Docker Compose con los servicios nuevos y nginx: cuando existan los servicios.
  - El `eventId` estable de `IncidentCreated`, que necesita datos externos (DD-002): es un evento de `incidents` y se acuerda con Fernando y Juanjo.

## Criterios de aceptación

### Registro de eventos

1. Dado una publicación incompleta con más de 30 s desde que se publicó o desde su último reenvío, cuando pasa el reenvío periódico (cada 15 s), entonces se vuelve a entregar a su listener. Contar desde el último reenvío evita repetir en cada pasada una entrega reenviada que todavía está en marcha (Modulith, por sí solo, solo mira la fecha de publicación). Los dos valores se configuran con `URBANPULSE_EVENTS_RESUBMIT_INTERVAL` y `URBANPULSE_EVENTS_RESUBMIT_OLDER_THAN`. Sigue el reenvío al arrancar.
2. Dado un listener que falla (por ejemplo, el receptor está caído), cuando vuelve a funcionar, entonces el reenvío periódico entrega el mismo evento con el mismo `eventId`, sin reiniciar la aplicación (H-1).
3. Dado una publicación que se completa, entonces se borra del registro (`spring.modulith.events.completion-mode=delete`).
4. Dado un listener con publicaciones pendientes que después se completan, entonces `sli_outbox_pending` y `sli_outbox_oldest_age_seconds` de ese listener pasan a 0, no desaparecen. Los tableros y alertas de la spec `shared/001` siguen funcionando.
5. Dado los tests de otros módulos que hoy comprueban publicaciones completadas, entonces se adaptan a que se borren, comprobando lo mismo de otra forma (ninguna publicación pendiente y el efecto del listener), sin debilitar ninguna aserción.

### Cliente y clasificación de respuestas

6. Dado un envío, entonces va por `POST` con el sobre en JSON, la clave de servicio del destino en la cabecera `X-Service-Key` y un `X-Request-ID` nuevo. El log del envío lleva el `eventId`, el `type`, el destino, el código y el `requestId`, y nunca el `incidentUuid`, la ubicación ni textos de personas (DD-001, 7.5).
7. Dado una respuesta del receptor, el cliente actúa según esta tabla:

   | Respuesta | Qué es | Qué hace el cliente | ¿Cuenta para el *Circuit Breaker*? |
   |---|---|---|---|
   | Cualquier 2xx (201 nuevo, 200 repetido) | Entregado | Termina bien: la publicación se completa | No (éxito) |
   | 400, 409, 422 y cualquier otro 4xx no listado | Fallo definitivo | Guarda el evento en `failed_events` en su propia transacción y **después** termina bien. Si no puede guardarlo, lanza una excepción y la publicación queda pendiente | No |
   | 401 o 403 | Clave de servicio mal configurada | Suma `sli_outbox_auth_errors_total`, log `ERROR` y lanza una excepción: la publicación queda pendiente y nada va a `failed_events` | Sí |
   | Error de red, tiempo agotado, 408, 429 o 5xx | Transitorio | Reintenta (criterio 8) y, si se agotan los intentos, lanza una excepción: la publicación queda pendiente | Sí |

8. Dado un fallo transitorio, entonces reintenta como mucho 3 veces en total, esperando 0,5 s y 1 s con un ±25 % al azar. Con 429, respeta `Retry-After` si cabe en el plazo. Cada intento espera 2 s para conectar y 5 s para leer, y la llamada entera no pasa de 15 s. Todos los valores se configuran por variable de entorno (ADR-0025).
9. Dado un destino que falla, entonces su *Circuit Breaker* se abre con un 50 % de fallos entre sus últimas 10 llamadas, a partir de 5; abierto, no llama durante 10 s y la publicación queda pendiente; después prueba con 2 llamadas. Cinco respuestas 422 seguidas no lo abren; cinco fallos transitorios seguidos, sí. Cada destino tiene el suyo.
10. Dado un destino sin URL o sin clave de servicio configuradas, cuando se intenta enviar, entonces lanza una excepción que nombra la variable, nunca un valor: la publicación queda pendiente. La aplicación arranca igual, porque hoy no hay destinos.
11. Dado un receptor que guarda el evento y se cae antes de responder, cuando el reenvío lo vuelve a enviar, entonces lleva el mismo `eventId`, y un receptor idempotente acaba con una sola acción (H-1, ensayo de Fernando en #189).

### Eventos fallidos

12. Dado un evento que va a `failed_events` dos veces (por el mismo destino), entonces queda una sola fila: el `eventId` y el destino son su clave.
13. Dado `GET /api/v1/failed-events` con el rol `ADMIN`, entonces lista los eventos fallidos, del más reciente al más antiguo, paginados por cursor (`pageSize` de 1 a 100, `pageToken`), con el `eventId`, el destino, el `type`, la `version`, el código de la respuesta y la fecha. No devuelve el cuerpo del sobre, que puede llevar datos personales.
14. Dado `POST /api/v1/failed-events/{destination}/{eventId}:resend` con el rol `ADMIN`, cuando el receptor lo acepta, entonces borra la fila y responde 200 con `delivered: true`. Si vuelve a dar un fallo definitivo, la fila se queda con el código y la fecha nuevos y responde 200 con `delivered: false`. Si falla de forma transitoria, la clave está mal o el circuito está abierto, responde 503 `DELIVERY_UNAVAILABLE` y la fila no cambia.
15. Dado un reenvío que cambia algo (borra o actualiza la fila), entonces se audita con `FAILED_EVENT_RESENT`, sin el contenido del sobre.
16. Dado un `eventId` o un destino que no están en `failed_events`, entonces 404 `FAILED_EVENT_NOT_FOUND`. Sin token, 401; con otro rol, incluido el `AUDITOR`, 403 `FORBIDDEN`.
17. Dado un evento fallido con más de 30 días, cuando pasa la limpieza diaria, entonces se borra.

### Actor, métricas y resiliencia

18. Dado `UserDirectory.roleOf(userId)`, entonces devuelve el rol del usuario; vacío si no existe o el id es `null`; si la consulta falla, lanza la excepción. No lee el usuario actual ni exige rol.
19. Dado un evento que va a `failed_events`, entonces suma `sli_failed_events_total{destination,type}`; un 401 o 403, `sli_outbox_auth_errors_total{destination}`. Ninguna métrica lleva ids ni datos personales (spec `shared/001`). Las métricas de Resilience4j (estado del circuito, reintentos y llamadas) salen por Actuator.
20. Dado las alertas de Prometheus, entonces hay una crítica ante cualquier evento fallido nuevo, otra ante cualquier error de clave de servicio, y una de advertencia con el circuito abierto más de 1 min y una crítica con más de 10 min (DD-007 y DD-003, 7.6). Cada una con su test de `promtool`, y el tablero *Resiliencia* con sus paneles, sin convertir la ausencia de datos en 0.
21. Dado `resilience4j-spring-boot4`, entonces arranca y funciona con Spring Boot 4 (H-4): lo demuestran los tests de los criterios 8 y 9 con la aplicación real.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/failed-events` | ADMIN | `pageSize`, `pageToken` | 200 `CursorPage<FailedEventResponse>` | 401, 403, 400 `INVALID_PAGE_TOKEN`, 422 `VALIDATION_ERROR` |
| POST | `/api/v1/failed-events/{destination}/{eventId}:resend` | ADMIN | — | 200 `ResendResponse` | 401, 403, 404 `FAILED_EVENT_NOT_FOUND`, 503 `DELIVERY_UNAVAILABLE` |

```java
record FailedEventResponse(UUID eventId, String destination, String type, int version, int statusCode, Instant failedAt) {}
record ResendResponse(boolean delivered, Integer statusCode) {}

// shared.delivery: el sobre común (ADR-0023); los campos y nombres del JSON son los de ADR-0023
record EventEnvelope(UUID eventId, String type, int version, Instant occurredAt, UUID incidentUuid,
                     Actor actor, Map<String, Object> data) {
    record Actor(Long id, String role, String name) {}
}

// shared.delivery: lo que usa el listener de cada dueño
public interface ServiceDeliveryClient {
    DeliveryResult deliver(String destination, EventEnvelope envelope);   // entregado o rechazado; si no, lanza (criterio 7)
}
record DeliveryResult(boolean delivered, int statusCode) {}

// identity: API pública del directorio
Optional<Role> roleOf(Long userId);
```

Configuración de cada destino (`<DESTINO>` es `AUDIT` o `EXTERNAL_DATA`):

| Variable | Qué es |
|---|---|
| `URBANPULSE_DELIVERY_<DESTINO>_URL` | URL del receptor (`/internal/v1/...`) |
| `<DESTINO>_SERVICE_KEY` | Clave de servicio del destino. Secreto: nunca en el repositorio ni en los logs |

Más los tiempos, reintentos y umbrales del *Circuit Breaker* de los criterios 8 y 9, con sus valores por defecto, y los del reenvío del criterio 1. `docs/deployment.md` los lista todos.

## Eventos (ADR-0004)

- Publica: `AuditableAction` `FAILED_EVENT_RESENT` (criterio 15).
- Consume: ninguno nuevo. El reenvío periódico afecta a todos los listeners: ya son idempotentes (entrega al menos una vez, AGENTS.md).

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__shared_create_failed_events.sql`:

| Columna | Tipo | Nulo |
|---|---|---|
| `event_id` | `uuid` | no |
| `destination` | `varchar(32)` | no |
| `type` | `varchar(64)` | no |
| `version` | `integer` | no |
| `status_code` | `integer` | no |
| `envelope` | `jsonb` | no |
| `failed_at` | `timestamptz` | no |

Clave primaria (`event_id`, `destination`) e índice por `failed_at` para la lista y la limpieza. El `envelope` guarda el sobre tal cual para poder reenviarlo; nunca sale por la API (criterio 13).

## Impacto en otros módulos

- **`identity` (P1):** el controlador de `failed-events` (exige el rol `ADMIN` con `CurrentUserService`, que `shared` no puede usar) y `UserDirectory.roleOf`.
- **Tests de otros bloques (criterio 5):** con el borrado al completar, se adaptan los tests que comprueban publicaciones completadas: `IncidentCreatedLegacyEventIntegrationTest` e `IncidentCreationAuditIntegrationTest` (Fernando), `IncidentAssignedLegacyEventIntegrationTest` y `PriorityChangedEventIntegrationTest` (José), `UrbanContextRestartIntegrationTest` y `UrbanContextEventRecoveryTest` (Juanjo). Cada uno revisa los suyos.
- **José y Juanjo:** en sus listeners usarán `ServiceDeliveryClient.deliver` con su destino, y construirán el sobre con `UserDirectory.nameOf` y `roleOf`. Datos externos guarda la foto del contexto antes de completar: eso va en su listener, no en el cliente común.

## Supuestos

- `[CONFIRMADO]` Solo la base común: ningún envío a un servicio real (decisión de Nacho, 2026-12-15).
- `[CONFIRMADO]` Reenvío de `failed_events` con un endpoint del `ADMIN` (decisión de Nacho, 2026-12-15).
- `[CONFIRMADO]` Borrado de cada publicación al completarse, como dice ADR-0023, adaptando los tests de otros módulos: las completadas no sirven para el reenvío ni para la deduplicación, y el rastro de las acciones ya está en `audit_logs` (decisión de Nacho, 2026-12-15).
- `[CONFIRMADO]` H-4: existe `resilience4j-spring-boot4` 2.4.0, construido contra Spring Boot 4.0.0. No hace falta la alternativa de ADR-0025 (`@Retryable` de Spring Framework 7).
- `[CONFIRMADO]` Cualquier 2xx es "entregado": DD-002 responde 200 a un evento nuevo y DD-003, 201. La clasificación de 409 (fallo definitivo) y 503 (transitorio) completa la de ADR-0023.
- `[CONFIRMADO]` Una clave de servicio por destino, en la cabecera `X-Service-Key` (ADR-0023 deja el nombre a la implantación). La comparación en tiempo constante es del receptor.
- `[CONFIRMADO]` El receptor simulado de los tests es el servidor HTTP del JDK (`com.sun.net.httpserver`): sin dependencias nuevas. El cliente usa el `HttpClient` del JDK, que permite fijar el tiempo de cada intento para no pasar del plazo total: sin dependencias nuevas.
- `[INFERIDO]` Las tablas de `shared` (hoy ninguna) siguen la convención de migraciones con el prefijo `shared`.

## Preguntas abiertas

Ninguna.
