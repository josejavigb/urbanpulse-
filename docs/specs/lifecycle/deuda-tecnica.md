# Deuda técnica y decisiones a revisar · módulo `lifecycle` (P3)

Decisiones tomadas a conciencia para avanzar en la v1 que pueden dar problemas más adelante. Cada spec de P3 que añada o resuelva una entrada actualiza esta tabla en su mismo PR. Mismo formato que `docs/specs/incidents/deuda-tecnica.md`.

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen | Estado |
|---|---|---|---|---|---|---|---|
| D-L1 | `actorId` en `StatusChange` sin FK a `User`, igual que `reporterId` de `incidents` (D-06) | P1 no tiene usuarios ni JWT todavía | Todos los cambios de estado quedan a nombre de un actor sin verificar | P1 implemente el usuario autenticado (#22, #41) | #22 y #41 | spec 001 | Abierta |
| D-L2 | Hasta #43, toda incidencia se asigna a un departamento fijo provisional | `Department` y la relación `Category → Department` todavía no existen (P1, #43), y la categoría de la incidencia sigue en texto libre (D-04 de `incidents`) | Todas las incidencias caen en el mismo departamento: la asignación no sirve para repartir el trabajo | Exista `Department` con `Category.departmentId` (#43) y la incidencia tenga `categoryId` | #43, #22 y el paso a `categoryId` en `incidents` (lo hace P3, lo revisa P2) | #30 (spec 002) | Abierta |
