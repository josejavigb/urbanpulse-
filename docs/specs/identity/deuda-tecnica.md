# Deuda técnica y decisiones a revisar · módulo `identity` (P1)

Decisiones tomadas a conciencia para avanzar en la v1 que pueden dar problemas más adelante. Cada PR que añade o resuelve una entrada actualiza esta tabla. Mismo formato que `docs/specs/incidents/deuda-tecnica.md`.

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen | Estado |
|---|---|---|---|---|---|---|---|
| D-I1 | `CatalogService` (`departmentOf(categoryId)`, `departmentExists(departmentId)`) existe solo como firma, con una implementación provisional (`ProvisionalCatalogService`) que no conoce ningún departamento: `departmentOf` devuelve vacío y `departmentExists`, `false` | P3 necesita programar contra estas firmas antes de que existan `Category` y `Department` | Quien la use fuera de los tests cree que no hay departamentos: la asignación de `lifecycle` no tendría a quién asignar | Existan `Category` (#22) y `Department` con `Category.departmentId` (#43) | #22 y #43: implementación real y se borra la provisional | Firmas de la fachada (Refs #22, #43) | Abierta |
