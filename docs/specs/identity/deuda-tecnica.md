# Deuda técnica y decisiones a revisar · módulo `identity` (P1)

Decisiones tomadas a conciencia para avanzar en la v1 que pueden dar problemas más adelante. Cada PR que añade o resuelve una entrada actualiza esta tabla. Mismo formato que `docs/specs/incidents/deuda-tecnica.md`.

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen | Estado |
|---|---|---|---|---|---|---|---|
| D-I1 | En `CatalogService`, `departmentOf(categoryId)` y `departmentExists(departmentId)` existen solo como firma: `departmentOf` devuelve vacío y `departmentExists`, `false`, porque todavía no hay departamentos. Las categorías ya son reales (spec identity/004) | P3 necesita programar contra estas firmas antes de que exista `Department` | Quien la use fuera de los tests cree que no hay departamentos: la asignación de `lifecycle` no tendría a quién asignar | Exista `Department` con `Category.departmentId` (#43) | #43: implementación real de los dos métodos en `DatabaseCatalogService` | Firmas de la fachada (PR #66); spec identity/004 | Cerrada (spec identity/006) |
