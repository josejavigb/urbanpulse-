# Deuda técnica y decisiones a revisar · módulo `lifecycle` (P3)

Decisiones tomadas a conciencia para avanzar en la v1 que pueden dar problemas más adelante. Cada spec de P3 que añada o resuelva una entrada actualiza esta tabla en su mismo PR. Mismo formato que `docs/specs/incidents/deuda-tecnica.md`.

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen | Estado |
|---|---|---|---|---|---|---|---|
| D-L1 | `actorId` en `StatusChange` sin FK a `User`, igual que `reporterId` de `incidents` (D-06) | P1 no tiene usuarios ni JWT todavía | Todos los cambios de estado quedan a nombre de un actor sin verificar | P1 implemente el usuario autenticado (#22, #41) | #22 y #41 | spec 001 | Abierta |
| D-L2 | `Assignment` bloqueada: no se puede construir hasta que exista `Department` | P1 no ha implementado el catálogo de departamentos todavía, aunque ya tiene Issue | Sin esto, `VALIDATED → ASSIGNED` no tiene a dónde asignar | P1 cierre #43 | #43 | spec 001 | Abierta |
