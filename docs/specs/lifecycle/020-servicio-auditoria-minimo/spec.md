---
estado: borrador        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF18]
autor: Jose Javier
fecha: 2026-12-18
---

# 020 · Servicio de auditoría mínimo

Issue: #244 · Diseño: [DD-003](../../../design-docs/DD-003-servicio-auditoria.md), paso 2 de la sección 9 · ADR-0020, ADR-0022, ADR-0023

## Objetivo

El servicio de auditoría (DD-003) necesita existir como proceso propio antes de que el monolito le envíe nada. Esta spec crea el servicio mínimo: un proyecto Spring Boot aparte en `services/audit/`, con su base de datos y una ruta interna que guarda cada evento una sola vez aunque llegue repetido. Al terminar se puede enseñar que un evento enviado dos veces queda guardado una vez.

## Alcance

- Incluye:
  - Proyecto independiente en `services/audit/` (Java 17, Spring Boot 4, su `pom.xml`, `mvnw` y `Dockerfile`; ADR-0022).
  - Base de datos `audit` con su Flyway: el registro `audit_events`, que la base de datos no deja modificar ni borrar, y la tabla de textos libres `audit_event_texts`, que sí se puede borrar (DD-003, 7.3).
  - Ruta interna `POST /internal/v1/audit-events` que recibe el sobre común del canal de entrega (ADR-0023, `shared.delivery.EventEnvelope`) con la clave de servicio y deduplica por `eventId` (DD-003, 7.2 y 7.4).
  - `audit-db` y `audit-service` en Docker Compose, con el perfil `app`.
  - Un job de CI que construye y prueba el servicio solo si cambian sus ficheros.
- Fuera de alcance:
  - El envío real desde el monolito: listener, destino configurado y comparación con `audit_logs` (paso 3).
  - Tablas resumen, consultas `/audit/api/v1/...` y reconstrucción (paso 4).
  - El panel de auditoría (#206, paso 5).
  - Validar el token RS256: el DD solo lo pide para las consultas (DD-003, 7.5), que llegan en el paso 4. La ruta interna se protege con la clave de servicio.
  - El traspaso de `audit_logs` y su retirada (paso 6), y las pruebas con el servicio caído (paso 7).
  - Despliegue en AWS y la ruta de nginx `/audit/api`.

## Criterios de aceptación

**Recepción e idempotencia**

1. Dado un sobre válido con la clave de servicio correcta, cuando se envía a `POST /internal/v1/audit-events`, entonces responde 201 y queda una fila en `audit_events` con `eventId`, `type`, `version`, `occurredAt`, `receivedAt`, `incidentUuid`, el actor y los estados de origen y destino.
2. Dado un sobre ya guardado, cuando se envía otra vez el mismo `eventId`, entonces responde 200 y sigue habiendo una sola fila, con los datos de la primera vez.
3. Dados dos envíos simultáneos del mismo `eventId`, cuando se procesan a la vez, entonces uno responde 201, el otro 200 y queda una sola fila (la unicidad la garantiza la base de datos).
4. Dado un sobre con `actor` nulo (acción del sistema, como el cierre por plazo de lifecycle/006), cuando se envía, entonces responde 201 y la fila guarda el actor vacío.
5. Dado un sobre sin `incidentUuid` (acción que no es sobre una incidencia), cuando se envía, entonces responde 201 y la fila guarda el tipo y el id del recurso de `data`.

**Errores**

6. Dada una petición sin la cabecera `X-Service-Key` o con una clave distinta, cuando se envía, entonces responde 401 ProblemDetail y no guarda nada.
7. Dado un cuerpo que no es JSON, cuando se envía, entonces responde 400 `MALFORMED_REQUEST` y no guarda nada.
8. Dado un sobre sin `eventId`, `type` u `occurredAt`, con `version` < 1, con un `type` que no está en MAYÚSCULAS_SNAKE o con solo uno de los dos estados, cuando se envía, entonces responde con error de validación (ver pregunta abierta 1) y no guarda nada.
9. Cada respuesta lleva `X-Request-ID`: el que trae la petición o uno nuevo.

**Registro que no se modifica (RQ-3)**

10. Dada una fila de `audit_events`, cuando se intenta un `UPDATE` o un `DELETE` desde SQL, entonces la base de datos lo rechaza con un error.

**Textos libres (RQ-6)**

11. Dado un sobre con `data.detail`, cuando se guarda, entonces el texto va a `audit_event_texts` con una sal aleatoria propia y `audit_events` guarda solo la huella SHA-256 de sal + texto y el resto del evento sin el texto.
12. Dado un texto guardado, cuando se borra su fila de `audit_event_texts`, entonces el borrado se permite y la fila de `audit_events` sigue igual.
13. Dado un sobre sin `data.detail`, cuando se guarda, entonces no se crea fila en `audit_event_texts` y la huella queda vacía.

**Arranque y CI**

14. Con `docker compose --profile app up -d`, `audit-db` arranca sana, `audit-service` arranca después y su `/actuator/health` responde `UP`.
15. El contrato del servicio está en su instantánea OpenAPI y una prueba falla si la API cambia sin actualizarla (ADR-0008, ADR-0022).
16. En una PR que toca `services/audit/`, el job del servicio ejecuta `./mvnw -B verify` dentro de `services/audit/`; en una PR que no lo toca, el job se salta.

## Contrato (ADR-0008, ADR-0023)

Ruta solo para otros servicios, en la red interna. No pide token: pide la clave de servicio.

| Método | Ruta | Quién | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/internal/v1/audit-events` | Monolito, con `X-Service-Key` | `AuditEventEnvelope` | 201 nuevo · 200 ya existía, sin cuerpo | 400 `MALFORMED_REQUEST` · 401 `INVALID_SERVICE_KEY` · error de validación (pregunta 1) |

El sobre es el de `shared.delivery.EventEnvelope` del monolito, sin cambios:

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

Claves de `data` que lee el servicio, todas opcionales (pregunta abierta 2):

| Clave | Tipo | Uso |
|---|---|---|
| `fromStatus`, `toStatus` | texto, máx. 32 | Estados del cambio; van juntos |
| `detail` | texto, máx. 2000 | Texto libre: va a `audit_event_texts` |
| `resourceType`, `resourceId` | texto (MAYÚSCULAS_SNAKE, máx. 64) y número | Recurso cuando no hay `incidentUuid` |

Lo que hace el canal de entrega con cada respuesta (ya implantado en el monolito): 2xx, entregado; 401/403, se queda pendiente y avisa por métrica; 408, 429, 5xx o red, se reintenta; otro 4xx, va a `failed_events`.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno en proceso. Recibe por HTTP los eventos que enviará el monolito en el paso 3.

## Datos (ADR-0005)

Base `audit`, propia del servicio, con migraciones en `services/audit/src/main/resources/db/migration/` (`V<yyyyMMddHHmm>__audit_<desc>.sql`).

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
| `actor_id`, `actor_role`, `actor_name` | `bigint`, `varchar(32)`, `varchar(200)` | sí | Vacíos en acciones del sistema |
| `from_status`, `to_status` | `varchar(32)` | sí | Juntos o ninguno (`CHECK`) |
| `detail_hash` | `varchar(64)` | sí | SHA-256 en hexadecimal de sal + texto |
| `payload` | `jsonb` | no | `data` sin `detail` |

Un disparador rechaza `UPDATE` y `DELETE`, igual que `audit_logs_append_only` en el monolito (spec `identity/008`).

**`audit_event_texts`** (se puede borrar)

| Columna | Tipo | Nulo | Nota |
|---|---|---|---|
| `event_id` | `uuid` | no | Clave; referencia a `audit_events.event_id` |
| `detail` | `varchar(2000)` | no | |
| `salt` | `bytea` | no | 16 bytes aleatorios. Al borrar la fila, la huella ya no se puede comprobar |

El evento y su texto se guardan en la misma transacción.

## Configuración

| Variable | Para qué |
|---|---|
| `AUDIT_DB_URL`, `AUDIT_DB_USER`, `AUDIT_DB_PASSWORD` | Base `audit` en `audit-db` |
| `AUDIT_SERVICE_KEY` | Clave que se espera en `X-Service-Key`; la misma que ya lee el monolito para el destino `audit` |

El servicio escucha en el 8080 del contenedor y publica en local `127.0.0.1:8082`. Actuator va en el puerto de gestión 8081, sin publicar (ADR-0027).

## Impacto en otros módulos

Ninguno en el monolito: no se toca `src/`. Cambian `docker-compose.yml` (dos servicios nuevos con el perfil `app`) y `.github/workflows/ci.yml` (un job nuevo). Los demás jobs no cambian.

## Supuestos

- [CONFIRMADO] La cabecera es `X-Service-Key` y la variable `AUDIT_SERVICE_KEY`: es lo que ya envía `HttpServiceDeliveryClient` (#363). El DD no las nombra.
- [CONFIRMADO] El canal no envía `Authorization` ni `Idempotency-Key`: la idempotencia va por `eventId` (ADR-0026 no aplica entre servicios).
- [CONFIRMADO] No hace falta Resilience4j en el servicio: solo recibe (ADR-0020).
- [INFERIDO] Un `eventId` repetido responde 200 sin comparar el contenido: se queda el primero. Un 409 mandaría el evento a `failed_events` sin necesidad.
- [INFERIDO] Puertos 8080/8082/8081: ni el DD ni los ADR los fijan.
- [INFERIDO] Las piezas comunes (ProblemDetail, `X-Request-ID`) se copian del monolito, no se comparten como librería (ADR-0022).

## Preguntas abiertas

1. **400 o 422 en un sobre no válido.** DD-003 (7.2) dice 400 para "mal formado". ADR-0008 y el monolito usan 422 `VALIDATION_ERROR` cuando el JSON se lee pero no cumple las reglas, y ADR-0023 acepta los dos. Propuesta: 400 si no se puede leer y 422 si no valida. El canal manda los dos a `failed_events`, así que no cambia nada para el monolito.
2. **Claves de `data` para el recurso.** El DD guarda "tipo + id del recurso" cuando no hay incidencia, pero el sobre no tiene esos campos. Propuesta: `data.resourceType` y `data.resourceId`, que el paso 3 rellenará desde `AuditableAction`. Hay que fijarlo antes del paso 3.
3. **Tipos desconocidos.** ADR-0023 dice que el receptor ignora los tipos que no conoce. Para la auditoría, que debe guardar todas las acciones, eso obligaría a mantener la lista de tipos en dos sitios. Propuesta: guardar cualquier `type` con formato válido. ¿Lo dejamos como excepción en el ADR o en el DD?
