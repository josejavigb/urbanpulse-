---
estado: implementada    # borrador | aprobada | implementada
modulo: shared          # transversal: el evento común de auditoría (ADR-0004, ADR-0023)
rf: [RF18]
autor: Ignacio
fecha: 2026-12-15
---

# 005 · `AuditableAction` con la incidencia, los estados y el nombre del actor

Issue: #241 (segunda parte) · ADR: [0023](../../../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md) (sobre común) · Diseño: [DD-001](../../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (7.2) y [DD-003](../../../design-docs/DD-003-servicio-auditoria.md) (5, 7.2 y 7.3) · Desbloquea: #287 (José) · Amplía la spec [`identity/008`](../../identity/008-registro-de-auditoria/spec.md)

## Objetivo

El servicio de auditoría (DD-003) identifica cada incidencia por su UUID, guarda el estado de origen y el de destino como datos propios y muestra el nombre de quien actuó. Hoy `AuditableAction` solo lleva el id numérico del recurso y los estados van como texto dentro de `detail`. Esta spec añade esos datos al evento común y a la auditoría local, para que cada módulo los pueda rellenar y el envío al servicio (spec `shared/004`, por escribir) los tenga.

## Alcance

- **Incluye:**
  - Tres campos nuevos y opcionales en `shared.AuditableAction`: `incidentUuid`, `fromStatus` y `toStatus`.
  - Que `identity` los guarde en `audit_logs` (migración nueva) para que el traspaso al servicio (DD-003, 7.3) no los pierda.
  - `UserDirectory.nameOf(userId)`: el nombre de un usuario, igual que `emailOf` da su correo (DD-003, 5).
  - Que las publicaciones antiguas, guardadas sin estos campos en el registro de eventos, se sigan procesando.
- **Fuera de alcance:**
  - **Rellenar los campos en cada módulo:** lo hace su dueño, porque cada uno publica sus propios eventos. `lifecycle` (cambios de estado, asignación y prioridad) en la #287 de José; el alta (`INCIDENT_CREATED`) en `incidents`, de Fernando; la selección de activo (`URBAN_CONTEXT_ASSET_SELECTED`) en `urbancontext`, de Juanjo. Los eventos de `identity` (catálogo, equipos y cuentas) no son de una incidencia: no cambian.
  - El rol y el nombre del actor en el envío: los añade el emisor al construir el sobre (spec `shared/004`, por escribir), a partir de `actorId`.
  - Mostrar los campos nuevos en `GET /api/v1/audit-logs`: la API no cambia.
  - Los datos de unir y separar reportes (`absorbedUuid`, `newUuid`): llegan con el DD-004.
    > **Nota (2027-01-01):** ya están, en un solo campo `relatedIncidentUuid` que enseña también `GET /api/v1/audit-logs` (spec [`lifecycle/030`](../../lifecycle/030-uniones-y-separaciones-en-auditoria/spec.md)).

## Criterios de aceptación

### Evento

1. Dado `AuditableAction.of(...)` como hoy, cuando se crea, entonces `incidentUuid`, `fromStatus` y `toStatus` quedan vacíos y todo lo demás funciona igual. Ningún módulo tiene que cambiar su código.
2. Dado un evento, cuando se le añade la incidencia (`withIncident(uuid)`) o un cambio de estado (`withStatusChange(from, to)`), entonces devuelve una copia con esos datos y el mismo `eventId`.
3. Dado `withStatusChange` con solo uno de los dos estados, o con un estado que no está en MAYUSCULAS_SNAKE o que pasa de 32 caracteres, entonces lanza `IllegalArgumentException`, como hoy con `action` y `resourceType`.
4. Dado `withIncident(null)`, entonces lanza `IllegalArgumentException`: una acción sin incidencia simplemente no lo llama.

### Auditoría local

5. Dado un evento con `incidentUuid`, `fromStatus` y `toStatus`, cuando `identity` lo guarda, entonces `audit_logs` tiene los tres en sus columnas nuevas. Sin ellos, las columnas quedan vacías.
6. Dado un evento que llega dos veces, entonces se guarda una sola vez, como hoy (spec `identity/008`).
7. Dado una publicación pendiente en el registro de eventos serializada antes de este cambio (sin los campos nuevos), cuando se vuelve a procesar al arrancar, entonces se guarda con los campos nuevos vacíos, sin error.
8. Dado `GET /api/v1/audit-logs`, entonces responde exactamente como hoy: el contrato no cambia y `docs/api/openapi.json` tampoco.

### Directorio de usuarios

9. Dado `UserDirectory.nameOf(userId)` con el id de un usuario, entonces devuelve su nombre completo. Con un id que no existe o `null`, vacío. Si la consulta falla, lanza la excepción, como los demás métodos de `UserDirectory`.
10. Dado `nameOf`, entonces no lee el usuario actual ni exige rol, igual que `emailOf`, para poder usarse desde un listener.

## Contrato (ADR-0008)

No cambia ninguna ruta ni ningún cuerpo de la API.

```java
// shared: los campos nuevos al final; el constructor completo y los "with" sustituyen a crear el evento a mano
public record AuditableAction(UUID eventId, Long actorId, String action, String resourceType, Long resourceId,
                              String detail, Instant occurredAt,
                              UUID incidentUuid, String fromStatus, String toStatus) {
    public static AuditableAction of(Long actorId, String action, String resourceType, Long resourceId,
                                     String detail, Instant occurredAt) { … }   // sin cambios
    public AuditableAction withIncident(UUID incidentUuid) { … }
    public AuditableAction withStatusChange(String fromStatus, String toStatus) { … }
}

// identity: API pública del directorio
Optional<String> nameOf(Long userId);
```

## Eventos (ADR-0004)

- Publica: ninguno nuevo. `AuditableAction` gana tres campos opcionales.
- Consume: `AuditableAction` (`identity`, como hoy).
- Compatibilidad: el registro de eventos guarda los eventos en JSON; uno antiguo, sin los campos nuevos, se lee con ellos vacíos (criterio 7). La entrega sigue siendo al menos una vez.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__identity_add_incident_fields_to_audit_logs.sql`:

| Tabla | Columna | Tipo | Nulo |
|---|---|---|---|
| `audit_logs` | `incident_uuid` | `uuid` | sí |
| `audit_logs` | `from_status` | `varchar(32)` | sí |
| `audit_logs` | `to_status` | `varchar(32)` | sí |

Las filas que ya existen quedan con las columnas vacías. `audit_logs` es de solo añadir (trigger de la spec `identity/008`): añadir columnas no cambia esa regla. Sin índices nuevos: la búsqueda por incidencia la hará el servicio de auditoría, no esta tabla.

## Impacto en otros módulos

- **`lifecycle` (José, #287):** con esto ya puede añadir `withIncident` y `withStatusChange` a sus eventos de auditoría. La #287 deja de estar bloqueada.
- **`incidents` (Fernando):** el alta (`INCIDENT_CREATED`) puede añadir `withIncident` con el UUID que ya tiene (ADR-0018).
- **`urbancontext` (Juanjo):** la selección de activo puede añadir `withIncident`.
- Ninguno tiene que cambiar nada para seguir compilando ni funcionando: `of(...)` no cambia (criterio 1).

## Supuestos

- `[CONFIRMADO]` El rol y el nombre del actor no van en `AuditableAction`: los pone el emisor al construir el sobre (spec `shared/004`, por escribir), con `actorId`. Así ningún módulo tiene que buscarlos al publicar. El nombre sale de `UserDirectory.nameOf` y el rol de `identity`.
- `[CONFIRMADO]` Los estados son texto en MAYUSCULAS_SNAKE (por ejemplo `REPORTED`), no el enum de `incidents`: `shared` no puede depender de otro módulo. 32 caracteres cubren de sobra los estados actuales.
- `[INFERIDO]` "Con" en lugar de un constructor nuevo con diez parámetros: evita tocar los 13 sitios que publican hoy y deja claro qué se añade. Se concreta en el plan.

## Preguntas abiertas

Ninguna.
