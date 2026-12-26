---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF18]
autor: Jose Javier
fecha: 2026-12-18
---

# 020 · Servicio de auditoría mínimo

Issue: #244 · Diseño: [DD-003](../../../design-docs/DD-003-servicio-auditoria.md), paso 2 de la sección 9 · ADR-0020, ADR-0022, ADR-0023

## Objetivo

Antes de que el monolito envíe eventos al servicio de auditoría (DD-003), el servicio tiene que existir. Esta spec crea su versión mínima: un proyecto aparte con su base de datos y una ruta interna que guarda cada evento una sola vez. Al terminar se puede enseñar que un evento enviado dos veces queda guardado una vez.

## Alcance

- Incluye:
  - Proyecto independiente en `services/audit/`: Java 17, Spring Boot 4, con su `pom.xml`, `mvnw` y `Dockerfile` (ADR-0022).
  - Base `audit` con su Flyway: el registro `audit_events`, que no se modifica, y la tabla de textos libres `audit_event_texts`, que sí se puede borrar (DD-003, 7.3).
  - Ruta interna `POST /internal/v1/audit-events`, con el sobre y la clave de servicio del canal de entrega del monolito, que deduplica por `eventId` (DD-003, 7.2 y 7.4).
  - `audit-db` y `audit-service` en Docker Compose, con el perfil `app`.
  - Un job de CI que prueba el servicio solo si cambian sus ficheros.
- Fuera de alcance:
  - El envío desde el monolito y la comparación con `audit_logs` (paso 3).
  - Tablas resumen, consultas `/audit/api/v1/...` y reconstrucción (paso 4).
  - El panel de auditoría (#206, paso 5).
  - Validar el token RS256: el DD solo lo pide para las consultas (DD-003, 7.5). La ruta interna se protege con la clave de servicio.
  - El traspaso y la retirada de `audit_logs` (paso 6) y las pruebas con el servicio caído (paso 7).
  - AWS y la ruta de nginx `/audit/api`.

## Criterios de aceptación

**Recepción e idempotencia**

1. Dado un sobre válido con la clave correcta, cuando se envía a la ruta interna, entonces responde 201 y guarda una fila en `audit_events` con las columnas de [Datos](#datos-adr-0005).
2. Dado un sobre ya guardado, cuando llega otra vez el mismo `eventId`, entonces responde 200 y sigue habiendo una sola fila, con los datos de la primera vez.
3. Dados dos envíos simultáneos del mismo `eventId`, cuando se procesan a la vez, entonces uno responde 201, el otro 200 y queda una sola fila.
4. Dado un sobre con `actor` nulo (acción del sistema, como el cierre por plazo de `lifecycle/006`), cuando se envía, entonces responde 201 y guarda el actor vacío.
5. Dado un sobre sin `incidentUuid`, cuando se envía, entonces responde 201 y guarda el recurso de `data.resourceType` y `data.resourceId`.

**Errores**

6. Dada una petición sin `X-Service-Key` o con otra clave, cuando se envía, entonces responde 401 y no guarda nada.
7. Dado un cuerpo que no es JSON, cuando se envía, entonces responde 400 `MALFORMED_REQUEST` y no guarda nada.
8. Dado un sobre sin `eventId`, `type` u `occurredAt`, con `version` < 1, con un `type` que no está en MAYÚSCULAS_SNAKE o con solo uno de los dos estados, cuando se envía, entonces responde 422 `VALIDATION_ERROR` con `errors[]` y no guarda nada.
9. Cada respuesta lleva `X-Request-ID`: el de la petición o uno nuevo.

**Registro que no se modifica (RQ-3 del DD)**

10. Dada una fila de `audit_events`, cuando se intenta un `UPDATE` o un `DELETE` desde SQL, entonces la base de datos lo rechaza.

**Textos libres (RQ-6 del DD)**

11. Dado un sobre con `data.detail`, cuando se guarda, entonces el texto y una sal aleatoria van a `audit_event_texts`, y `audit_events` guarda solo la huella SHA-256 de sal + texto.
12. Dado un texto guardado, cuando se borra su fila de `audit_event_texts`, entonces se permite y el evento no cambia.
13. Dado un sobre sin `data.detail`, cuando se guarda, entonces no hay fila de texto y la huella queda vacía.

**Arranque y CI**

14. Con `docker compose --profile app up -d`, `audit-db` arranca sana, después arranca `audit-service` y su `/actuator/health` responde `UP`.
15. Una prueba falla si la API del servicio cambia sin actualizar su instantánea OpenAPI (ADR-0008, ADR-0022).
16. En una PR que toca `services/audit/`, el job del servicio ejecuta `./mvnw -B verify`; en una que no lo toca, se salta.

## Contrato (ADR-0008, ADR-0023)

La ruta es solo para otros servicios, en la red interna. No pide token, sino la clave de servicio.

| Método | Ruta | Quién | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/internal/v1/audit-events` | Monolito, con `X-Service-Key` | `AuditEventEnvelope` | 201 nuevo · 200 ya existía, sin cuerpo | 400 `MALFORMED_REQUEST` · 401 `INVALID_SERVICE_KEY` · 422 `VALIDATION_ERROR` |

El sobre es el mismo `shared.delivery.EventEnvelope` del monolito:

```java
record AuditEventEnvelope(
        @NotNull UUID eventId,
        @NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]*") @Size(max = 64) String type,
        @Min(1) int version,
        @NotNull Instant occurredAt,
        UUID incidentUuid,          // nulo si la acción no es sobre una incidencia
        @Valid Actor actor,         // nulo en acciones del sistema
        Map<String, Object> data) { // nunca nulo: {} si no trae nada

    record Actor(@NotNull Long id, @NotBlank String role, String name) {}
}
```

Claves de `data` que lee el servicio, todas opcionales:

| Clave | Tipo | Uso |
|---|---|---|
| `fromStatus`, `toStatus` | texto, máx. 32 | Estados del cambio; van juntos |
| `detail` | texto, máx. 2000 | Texto libre, que va a `audit_event_texts` |
| `resourceType`, `resourceId` | texto (MAYÚSCULAS_SNAKE, máx. 64) y número | Recurso, cuando no hay `incidentUuid` |

El canal de entrega del monolito ya trata así las respuestas: 2xx, entregado; 401 o 403, pendiente y con aviso por métrica; 408, 429, 5xx o error de red, reintento; cualquier otro 4xx, a `failed_events`.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno en proceso. Recibe por HTTP lo que enviará el monolito en el paso 3.

## Datos (ADR-0005)

Base `audit`, propia del servicio. Migraciones en `services/audit/src/main/resources/db/migration/`, con el nombre `V<yyyyMMddHHmm>__audit_<desc>.sql`.

**`audit_events`** (solo añadir)

| Columna | Tipo | Nulo | Nota |
|---|---|---|---|
| `id` | `bigint` identity | no | Clave |
| `event_id` | `uuid` | no | Único: clave de idempotencia |
| `type` | `varchar(64)` | no | |
| `version` | `int` | no | |
| `occurred_at` | `timestamptz` | no | Cuándo pasó |
| `received_at` | `timestamptz` | no | Cuándo llegó |
| `incident_uuid` | `uuid` | sí | |
| `resource_type`, `resource_id` | `varchar(64)`, `bigint` | sí | Si no hay incidencia |
| `actor_id`, `actor_role`, `actor_name` | `bigint`, `varchar(32)`, `varchar(200)` | sí | Vacíos en acciones del sistema; con rol `CITIZEN` el nombre no se guarda (RQ-6 del DD) |
| `from_status`, `to_status` | `varchar(32)` | sí | Los dos o ninguno (`CHECK`) |
| `detail_hash` | `varchar(64)` | sí | SHA-256 de sal + texto, en hexadecimal |
| `payload` | `jsonb` | no | `data` sin `detail` |

Un disparador rechaza `UPDATE` y `DELETE`, igual que `audit_logs_append_only` en el monolito (spec `identity/008`).

**`audit_event_texts`** (se puede borrar)

| Columna | Tipo | Nulo | Nota |
|---|---|---|---|
| `event_id` | `uuid` | no | Clave; referencia a `audit_events.event_id` |
| `detail` | `varchar(2000)` | no | |
| `salt` | `bytea` | no | 16 bytes aleatorios. Sin esta fila, la huella ya no se puede comprobar |

El evento y su texto se guardan en la misma transacción.

## Configuración

| Variable | Para qué |
|---|---|
| `AUDIT_DB_URL`, `AUDIT_DB_USER`, `AUDIT_DB_PASSWORD` | Conexión a `audit` en `audit-db` |
| `AUDIT_SERVICE_KEY` | Clave esperada en `X-Service-Key`. El monolito ya la usa para el destino `audit` |

El servicio escucha en el puerto 8080 del contenedor, publicado en local como `127.0.0.1:8082`. Actuator va en el puerto de gestión 8081, sin publicar (ADR-0027).

## Impacto en otros módulos

Ninguno en el monolito: no cambia `src/`. Cambian `docker-compose.yml` (dos servicios con el perfil `app`) y `.github/workflows/ci.yml` (un job nuevo).

## Supuestos

- [DECIDIDO] Un sobre que no se puede leer da 400 `MALFORMED_REQUEST`, y uno que se lee pero no cumple las reglas da 422 `VALIDATION_ERROR`, como en el monolito (ADR-0008). El canal manda los dos a `failed_events`.
- [DECIDIDO] El recurso de una acción sin incidencia llega en `data.resourceType` y `data.resourceId`. El paso 3 los rellenará desde `AuditableAction`.
- [DECIDIDO] El servicio guarda cualquier `type` con formato válido, aunque no lo conozca. Es una excepción a ADR-0023: la auditoría debe registrar todas las acciones, y una lista de tipos conocidos habría que mantenerla en dos sitios.
- [CONFIRMADO] La cabecera es `X-Service-Key` y la variable `AUDIT_SERVICE_KEY`, porque es lo que ya envía el canal del monolito. El DD no las nombra.
- [CONFIRMADO] El canal no envía `Authorization` ni `Idempotency-Key`: la idempotencia va por `eventId` (ADR-0026 no aplica entre servicios).
- [CONFIRMADO] El servicio no necesita Resilience4j, porque solo recibe (ADR-0020).
- [INFERIDO] Un `eventId` repetido responde 200 sin comparar el contenido y se queda el primero. Un 409 mandaría el evento a `failed_events` sin necesidad.
- [INFERIDO] Los puertos de [Configuración](#configuración): ni el DD ni los ADR los fijan.
- [INFERIDO] ProblemDetail y `X-Request-ID` se copian del monolito, sin librería compartida (ADR-0022).
