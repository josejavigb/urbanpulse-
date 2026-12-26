---
estado: implementada
modulo: search
rf: [RF16]
autor: Javi
fecha: 2026-10-26
---

# 005 · Gestión de candidatos a incidencias duplicadas

## Objetivo

Corregir la persistencia y gestión de los candidatos a duplicado para que sus referencias usen el identificador real de `incidents`, se puedan listar y decidir sin exponer entidades JPA, y el esquema se cree con Flyway.

## Alcance

- Incluye: entidad y migración propias de `search`; listado por incidencia; acciones para confirmar o rechazar un candidato pendiente; DTOs y errores de estos endpoints; control de acceso para `OPERATOR` con `CurrentUserService`.
- Fuera de alcance: generación automática de candidatos por proximidad, tiempo o semántica (requiere reglas que aún no están definidas); cambios en `incidents`, `shared`, autenticación, otros endpoints de búsqueda, estadísticas y cambios ajenos a `search`.
- El acceso se protege mediante `CurrentUserService.requireAnyRole(Role.OPERATOR)`, sin añadir Spring Security.

## Criterios de aceptación

1. Dado un candidato guardado con IDs de incidencia `Long`, cuando se lista por su incidencia original, entonces se devuelve el candidato con esos IDs y el estado correspondiente.
2. Dado un candidato pendiente, cuando se confirma o rechaza mediante su acción, entonces se persiste el nuevo estado y la razón opcional, y la respuesta contiene un DTO, no una entidad JPA.
3. Dado un candidato inexistente, cuando se intenta confirmar o rechazar, entonces se devuelve 404.
4. Dado un candidato que ya no está pendiente, cuando se intenta decidir de nuevo, entonces se devuelve 409 y no se modifica.
5. Dado un cuerpo con una razón de más de 500 caracteres, cuando se invoca una acción, entonces se devuelve 422.
6. Dado el esquema vacío, cuando Flyway aplica las migraciones y Hibernate valida las entidades, entonces existe `duplicate_candidates` con columnas compatibles con la entidad.
7. Dado un usuario no autenticado o sin rol `OPERATOR`, cuando intenta consultar o decidir candidatos, entonces recibe 401 o 403 `FORBIDDEN`.

## Contrato (ADR-0008)

Los endpoints exigen el rol `OPERATOR` mediante `CurrentUserService.requireAnyRole(Role.OPERATOR)`. Las respuestas usan DTOs `record`.

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/search/duplicates/{incidentId}` | `OPERATOR` | `incidentId: Long` | `List<DuplicateCandidateResponse>` | 400 ID inválido, 401, 403 |
| POST | `/api/v1/search/duplicates/{id}:confirm` | `OPERATOR` | `DuplicateDecisionRequest` | 200 `DuplicateCandidateResponse` | 401, 403, 404, 409, 422 |
| POST | `/api/v1/search/duplicates/{id}:reject` | `OPERATOR` | `DuplicateDecisionRequest` | 200 `DuplicateCandidateResponse` | 401, 403, 404, 409, 422 |

> **Nota (2026-12-12):** el `GET` de esta tabla se retiró en la spec [`search/013`](../013-retirar-listado-duplicados-sin-paginar/spec.md) (#344): no paginaba y no lo usaba nadie. Los candidatos pendientes de una incidencia se listan paginados con `GET /api/v1/search/duplicate-candidates/{incidentId}` (spec `search/006`). Lo de aquí es la decisión original.

```java
record DuplicateDecisionRequest(@Size(max = 500) String reason) {}
record DuplicateCandidateResponse(
    UUID id,
    Long originalIncidentId,
    Long duplicateIncidentId,
    double similarityScore,
    CandidateStatus status,
    Instant createdAt,
    String decisionReason
) {}
```

`CandidateStatus` contiene `PENDING`, `CONFIRMED` y `REJECTED`. Solo se permite decidir candidatos `PENDING`. La razón es opcional y se almacena para ambas acciones. Las excepciones locales de candidato inexistente y decisión no permitida se traducen a 404 y 409 (`DUPLICATE_CANDIDATE_NOT_FOUND` y `DUPLICATE_CANDIDATE_ALREADY_DECIDED`), extendiendo `DomainException`, sin modificar `shared`.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Crear `duplicate_candidates` en una nueva migración de `search`, con `id UUID` como clave primaria, `original_incident_id BIGINT`, `duplicate_incident_id BIGINT`, `similarity_score DOUBLE PRECISION`, `status VARCHAR`, `created_at TIMESTAMPTZ` y `decision_reason VARCHAR(500)` nullable. No se crean claves foráneas entre módulos.

## Impacto en otros módulos

Ninguno. `search` guarda los IDs de `incidents` como valores escalares `Long`, sin usar sus entidades ni repositorios.

## Supuestos

- `[CONFIRMADO]` Los IDs de incidencia son `Long`, según la entidad actual de `incidents`; el ID del candidato permanece como `UUID`.
- `[CONFIRMADO]` Se sigue ADR-0008 con acciones `POST ...:confirm` y `POST ...:reject`.
- `[CONFIRMADO]` La generación automática de candidatos queda fuera de este cambio.
- `[CONFIRMADO]` La razón de decisión es opcional y se almacena; el límite es 500 caracteres.
- `[CONFIRMADO]` Se exige el rol `OPERATOR` mediante `CurrentUserService.requireAnyRole(Role.OPERATOR)` y no se añade Spring Security.
- `[INFERIDO]` Un candidato confirmado o rechazado no puede volver a decidirse; una segunda acción devuelve 409.
