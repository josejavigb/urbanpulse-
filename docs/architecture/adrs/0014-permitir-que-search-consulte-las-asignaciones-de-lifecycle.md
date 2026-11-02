---
status: accepted
date: 2026-10-31
---

# Permitir que `search` consulte las asignaciones de `lifecycle` para filtrar por departamento

## Contexto

- RF07 pide que el personal pueda buscar y filtrar incidencias. Uno de los filtros es el departamento.
- El departamento de una incidencia no está en `incidents`: lo guarda `lifecycle` (P3) en su entidad `Assignment`, con una sola asignación activa por incidencia (spec `lifecycle/002`).
- La tabla de dependencias de ADR-0003 solo permite `search` → `incidents`. `AGENTS.md` y la spec `lifecycle/002` (decisión 12) ya declaran una excepción, P4 → P3 para un único método, pero ningún ADR la recoge.
- El enunciado pide que cada cambio relevante actualice el modelo C4, un ADR y las pruebas asociadas, y AGENTS.md exige la solución más sencilla que cumpla los atributos de calidad.
- No hay un atributo de calidad medido para este filtro. El volumen de la v1 es pequeño: la deuda D-L8 ya recoge el límite de devolver la lista entera.
- Hoy `search` todavía no usa el método: el filtro por departamento está pendiente en P4.

## Opciones consideradas

1. `search` usa un único método público de `lifecycle` que devuelve los ids de las incidencias asignadas a un departamento.
2. Duplicar el departamento en `search` o en `incidents`. Rompe la regla de que cada bloque es dueño de sus entidades (ADR-0003) y obliga a mantener dos copias coherentes.
3. Proyectar las asignaciones en `search` escuchando eventos de `lifecycle` (ADR-0004). Es más complejo, la consistencia es eventual y añade una tabla, un listener y sus tests para un solo filtro.
4. Mover el filtro por departamento a un endpoint de `lifecycle`. Rompe la búsqueda única de RF07: el cliente tendría que cruzar dos listados.

## Decisión

Opción 1.

- `search` (P4) puede usar **solo** `lifecycle.AssignmentService.incidentIdsAssignedTo(Long departmentId)`, del paquete raíz de `lifecycle`. Ninguna otra clase de `lifecycle`.
- Contrato del método, tal como está implementado:
  - devuelve una `List<Long>` con los ids de las incidencias cuya asignación activa (sin `endedAt`) es de ese departamento;
  - los ids van en orden ascendente;
  - no pagina (deuda D-L8);
  - con `departmentId` nulo devuelve una lista vacía;
  - "activa" significa "no sustituida": incluye incidencias ya cerradas o rechazadas;
  - no tiene endpoint ni exige rol: el control de permisos lo hace `search` en su propio servicio.
- No hay ciclo, porque `lifecycle` no depende de `search`.
- Se actualizan `workspace.dsl` (relación `search` → `lifecycle`), el índice de ADR y `AGENTS.md` (la línea de P4 → P3 cita este ADR).

## Consecuencias

- (+) Simple y sin duplicar datos: el departamento sigue teniendo un solo dueño.
- (+) El filtro ve siempre la asignación vigente, sin consistencia eventual.
- (−) Acopla P4 a P3: si cambia el contrato del método, hay que revisar el filtro de `search`.
- (−) Devuelve la lista entera de ids. Con muchas incidencias por departamento, la lista en memoria y la consulta `in (...)` de `search` pueden ser lentas (deuda D-L8).
- Criterio para revisar la decisión: si el filtro por departamento tarda o el volumen crece, se pagina el método o se filtra con una consulta que no cargue la lista (D-L8). Si `search` necesita más datos de `lifecycle`, se escribe un ADR nuevo antes de ampliar la dependencia.

## Verificación

- `ModularityTests` (Spring Modulith) falla en el CI si hay un ciclo entre `search` y `lifecycle` o si `search` usa un subpaquete de `lifecycle`.
- Que `search` use solo `incidentIdsAssignedTo` y ninguna otra clase pública de `lifecycle` no lo comprueba ningún test: se revisa en cada PR de P4, con este ADR como referencia.
- El comportamiento del método lo prueban `AssignmentServiceTest` y `AssignmentIntegrationTest`.
- En el C4, la vista de componentes del backend muestra la relación `search` → `lifecycle` con el tag `Futuro` (línea discontinua) mientras P4 no use el método. Cuando P4 lo use, se quita el tag.

## Aceptación

Aceptado el 2026-11-02. La relación `search` → `lifecycle` de `workspace.dsl` sigue con el tag `Futuro` hasta que P4 use el método.
