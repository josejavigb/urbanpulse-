---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF18]
autor: Ignacio
fecha: 2026-10-28
---

# 008 · Registro de auditoría

Issue: #44

> **Nota (2026-12-15):** la spec [`shared/005`](../../shared/005-auditable-action-ampliada/spec.md) añade a `AuditableAction` y a `audit_logs` la incidencia (`incidentUuid`) y el cambio de estado (`fromStatus`, `toStatus`). Lo demás de esta spec no cambia.

> **Nota (2026-12-27):** la spec [`frontend/021`](../../frontend/021-panel-de-auditoria/spec.md) añade `incidentUuid` a la respuesta de `GET /api/v1/audit-logs`, para abrir la historia de una incidencia desde su número. Es nulo si la entrada no lo tiene. No cambian los filtros ni los permisos.

## Objetivo

RF18 pide registrar "las acciones administrativas, las decisiones asistidas y los cambios relevantes". Hoy cada bloque guarda su propio historial (por ejemplo, los cambios de estado de `lifecycle`), pero no hay un registro común que el `ADMIN` pueda consultar, y los logs de la aplicación no sirven: no se pueden consultar ni son fiables como registro.

Esta spec añade:

- un registro de auditoría en `identity` (`AuditLog`), en el que solo se añaden filas;
- un evento común, `shared.AuditableAction`, que cualquier módulo publica para dejar constancia de una acción (decisión del issue #44, propuesta de José);
- la consulta del registro, solo para `ADMIN`;
- las acciones de administración de los catálogos de `identity`, que ya se registran.

## Alcance

- Incluye:
  - El evento `shared.AuditableAction`, en la API pública de `shared`: quién, qué acción, sobre qué recurso, el detalle y cuándo.
  - La tabla `audit_logs` y el listener de `identity` que guarda cada evento. Es idempotente: si el mismo evento llega dos veces (por ejemplo, al reenviarlo tras reiniciar), se guarda una sola vez.
  - Las filas no se modifican ni se borran, ni desde el código ni desde SQL (un trigger lo impide).
  - `GET /api/v1/audit-logs`, solo `ADMIN`, paginado por cursor (ADR-0008) y con filtros por recurso, por actor y por fechas.
  - La administración de los catálogos (spec `identity/006`) publica `AuditableAction` en cada cambio real: crear, editar, dar de baja y reactivar categorías y departamentos.
  - La guía en la skill `backend-module`: cómo publicar `AuditableAction` desde otro módulo.
  - Las referencias a la deuda D-L3 y a `TransitionForbiddenException` de la spec y el plan `identity/005`, que ya no existen (aviso de José en el PR #96).
- Fuera de alcance:
  - **Publicar `AuditableAction` desde otros bloques.** Cada bloque lo hace en su código y en su spec (AGENTS.md, "Trabaja dentro de tu bloque"). En la v1 se espera de `lifecycle` (cambios de estado, prioridad y asignación). Ver "Impacto en otros módulos".
  - **Las "decisiones asistidas" de RF18:** dependen de modelos, que no entran en la v1.
  - Borrar o archivar entradas antiguas, exportar el registro y la pantalla del frontend.
  - Activar el registro JDBC de eventos (ADR-0004): lo hace P5 en el PR #82. Ver "Supuestos".

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

### Evento y registro

1. Dado un módulo que publica un `AuditableAction` dentro de la transacción de su acción, cuando la transacción se confirma, entonces aparece una fila en `audit_logs` con el `eventId`, el actor, la acción, el tipo y el id del recurso, el detalle y el instante del evento.
2. Dado que la transacción de la acción se deshace, entonces no se guarda nada en `audit_logs`.
3. Dado el mismo `AuditableAction` (mismo `eventId`) entregado dos veces al listener, entonces queda una sola fila.
4. Dado un `AuditableAction` sin acción, sin tipo de recurso o sin instante, con una acción o un tipo que no están en `MAYUSCULAS_SNAKE` o miden más de 64 caracteres, o con un detalle de más de 2000 caracteres, cuando se construye, entonces lanza `IllegalArgumentException`: es un error de programación del módulo que lo publica. El actor y el id del recurso pueden ser `null` (acción del sistema, o un recurso sin id).
5. Dada una fila de `audit_logs`, cuando se intenta un `UPDATE` o un `DELETE` con SQL, entonces la base de datos lo rechaza.

### Catálogos

6. Dado un `ADMIN` que crea, edita, da de baja o reactiva una categoría o un departamento (spec `identity/006`), cuando la acción termina bien, entonces queda una entrada con su id como actor, la acción (`CATEGORY_CREATED`, `CATEGORY_UPDATED`, `CATEGORY_DEACTIVATED`, `CATEGORY_ACTIVATED`, y lo mismo con `DEPARTMENT_`), el recurso (`CATEGORY` o `DEPARTMENT` y su id) y un detalle con lo que cambió. En una edición, el detalle tiene el valor anterior y el nuevo de cada campo.
7. Dada una acción de los catálogos que no cambia nada (dar de baja una categoría ya inactiva, o un `PATCH` con los mismos valores), entonces no se registra nada. Si la acción falla (409, 422, 404, 401 o 403), tampoco.

### Consulta

8. Dado un `ADMIN`, cuando hace `GET /api/v1/audit-logs`, entonces recibe las entradas de la más reciente a la más antigua (por instante y, a igualdad, por id), paginadas por cursor: `pageSize` de 1 a 100 (20 por defecto) y `pageToken`/`nextPageToken`, como `GET /api/v1/incidents`.
9. Dados los filtros `resourceType`, `resourceId`, `actorId`, `from` y `to` (instantes; `from` incluido y `to` excluido), cuando se combinan, entonces solo salen las entradas que cumplen todos.
10. Dado un `resourceId` sin `resourceType`, un `pageSize` fuera de rango o un `from` posterior a `to`, entonces responde 422 `VALIDATION_ERROR`. Con un `pageToken` que no se puede leer, 400 `INVALID_PAGE_TOKEN`.
11. Dado un usuario sin token, responde 401. Con un rol que no es `ADMIN`, 403 `FORBIDDEN`.

### Resto

12. Después del cambio, `ModularityTests` pasa (sin ciclos: `identity` solo depende de `shared` para el evento) y `./mvnw -B verify` pasa entero.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/audit-logs` | `ADMIN` | `resourceType`, `resourceId`, `actorId`, `from`, `to`, `pageSize`, `pageToken` (todos opcionales) | 200 `CursorPage<AuditLogEntryResponse>` | 401, 403, 422 `VALIDATION_ERROR`, 400 `INVALID_PAGE_TOKEN` |

```java
record AuditLogEntryResponse(Long id, Instant occurredAt, Long actorId, String action,
                             String resourceType, Long resourceId, String detail) {}
```

API pública de `shared`, para todos los módulos:

```java
// shared/AuditableAction.java
public record AuditableAction(UUID eventId, Long actorId, String action, String resourceType,
                              Long resourceId, String detail, Instant occurredAt) {

    // eventId nuevo; occurredAt, el instante de la acción
    public static AuditableAction of(Long actorId, String action, String resourceType, Long resourceId,
                                     String detail, Instant occurredAt) { ... }
}
```

Uso desde el servicio de otro módulo, dentro de la transacción de su acción:

```java
events.publishEvent(AuditableAction.of(actorId, "INCIDENT_PRIORITY_CHANGED", "INCIDENT", incidentId,
        "LOW → HIGH. Motivo: " + reason, clock.instant()));
```

- `action` y `resourceType` son textos en `MAYUSCULAS_SNAKE` que define cada módulo (con el prefijo de su recurso), no un enum de `shared`: así `shared` no tiene que conocer las acciones de todos.
- El PR #101 (spec `identity/007`) ya está en `develop`: este PR regenera `docs/api/openapi.json` con el endpoint nuevo.

## Eventos (ADR-0004)

- Publica: `shared.AuditableAction`, desde la administración de los catálogos.
- Consume: `shared.AuditableAction`, con `@ApplicationModuleListener` (asíncrono, después del commit y en su propia transacción).

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__identity_create_audit_logs.sql`:

- **Tabla `audit_logs`:**
  - `id` (`bigint` identity);
  - `event_id` (`uuid not null`, único: la idempotencia del criterio 3);
  - `actor_id` (`bigint`, admite nulos, sin clave ajena: puede venir de una acción del sistema);
  - `action` y `resource_type` (`varchar(64) not null`);
  - `resource_id` (`bigint`, admite nulos);
  - `detail` (`varchar(2000)`, admite nulos);
  - `occurred_at` (`timestamptz not null`).
- **Índices:** `(occurred_at desc, id desc)` para el listado y `(resource_type, resource_id)` y `(actor_id)` para los filtros.
- **Trigger** `audit_logs_append_only`: rechaza `UPDATE` y `DELETE` con un error.

## Impacto en otros módulos

- **`shared`:** gana `AuditableAction` en su API pública. Lo mantiene P1.
- **lifecycle (P3):** puede publicar `AuditableAction` en sus servicios para los cambios de estado, la asignación y la prioridad. Con eso no hacen falta eventos propios solo para la auditoría (el `PriorityChanged` que proponía José en el issue #44).
- **incidents (P2), search (P4) y urbancontext (P5):** pueden publicarlo si tienen "cambios relevantes" que registrar. Esta spec no toca su código.
- **urbancontext (P5):** el registro JDBC del PR #82 hace que un evento pendiente no se pierda si la aplicación se para. Sin él, un `AuditableAction` publicado justo antes de una parada se puede perder (ver "Supuestos").
- **Frontend:** puede mostrar el registro al `ADMIN` con el endpoint nuevo.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` Los módulos registran sus acciones publicando un evento común en `shared`, no llamando a `identity` (decisión de Ignacio, 2026-10-28, a partir de la propuesta de José en el issue #44). `identity` no puede escuchar `IncidentCreated` ni `IncidentStatusChanged`: `incidents` y `lifecycle` ya dependen de `identity`, y se formaría un ciclo.
- `[CONFIRMADO]` En la v1 se auditan la administración de los catálogos (en esta spec) y, desde `lifecycle`, los cambios de estado, de prioridad y la asignación. Las decisiones asistidas quedan fuera (decisión de Ignacio, 2026-10-28).
- `[CONFIRMADO]` La consulta es `GET /api/v1/audit-logs`, solo `ADMIN`, por cursor y con filtros por recurso, actor y fechas (decisión de Ignacio, 2026-10-28). En plural, como pide ADR-0008 para los recursos: la spec aprobada decía `/audit-log`, y se corrigió tras la revisión de `spec-verifier` (decisión de Ignacio, 2026-10-29).
- `[INFERIDO]` Si la auditoría falla, la acción no falla: el listener va después del commit. A cambio, sin el registro JDBC del PR #82 un evento se puede perder si la aplicación se para entre el commit y el listener. Mientras el #82 no esté en `develop`, se apunta como deuda D-I2 en `docs/specs/identity/deuda-tecnica.md`.
- `[INFERIDO]` El instante de la entrada es el de la acción (`occurredAt` del evento), no el de su registro: así el orden refleja lo que pasó aunque el listener tarde.
- `[INFERIDO]` El detalle es texto libre para leerlo una persona (hasta 2000 caracteres, como los motivos de `lifecycle`). No se guarda el estado completo del recurso: eso ya lo tiene cada módulo.
- `[INFERIDO]` Una acción que no cambia nada no se registra (criterio 7): el registro es de "cambios relevantes".
- `[INFERIDO]` El listener de `identity` guarda las entradas de todos los módulos sin validar si el actor o el recurso existen: el evento es de confianza, porque solo lo publica el código de la aplicación.

## Preguntas abiertas

- Ninguna.
