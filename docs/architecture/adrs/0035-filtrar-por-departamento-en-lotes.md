---
status: proposed
date: 2027-01-01
---

# Filtrar por departamento en lotes con `lifecycle`

Amplía [0019](0019-ampliar-lo-que-search-puede-usar-de-lifecycle.md), que deja este filtro para otro ADR si la medición lo pide.

## Contexto

- **Rendimiento:** con 1.000.000 de incidencias, la bandeja por departamento (RF07) tiene un p50 de 694,7 ms y un p95 de 798,6 ms. El SLO de lectura es 200 y 500 ms ([experimento 4](../../informe-calidad/exp4-volumen.md#bandeja-por-departamento)).
- Cada petición carga todos los ids del departamento para filtrar 500 incidencias como mucho.

## Opciones consideradas

1. **Filtrar por lotes en `lifecycle`:** `search` le pasa los ids que acaba de leer y recibe los del departamento. Es lo que ya hace con el distrito ([0015](0015-permitir-que-search-consulte-el-contexto-urbano.md)).
2. **Usar la tabla del panel (`incident_facts`).** Va por detrás de la asignación real, y 0019 no deja sacar de ahí el permiso del técnico.
3. **Paginar `incidentIdsAssignedTo`.** Para filtrar harían falta todas las páginas.
4. **Unir las tablas de los dos módulos en una consulta.** Rompe 0003.

## Decisión

Opción 1. `search` puede usar además, de `lifecycle.AssignmentService`:

- `assignedAmong(incidentIds, departmentIds)`: qué incidencias del lote están asignadas ahora a esos departamentos. El lote es de 100 ids como mucho.
- `hasAssigned(departmentIds)`: si tienen algo asignado. Sirve para responder vacío y sin más páginas.

La bandeja deja de usar `incidentIdsAssignedTo`, que queda solo para el panel. El resto de 0019 no cambia.

## Consecuencias

- (+) **Rendimiento:** el coste depende de la página y no del tamaño del departamento. Con 1.000.000, el p50 baja de 1.704,9 a 24,3 ms y el p95, de 2.371,8 a 74,0 ([medición](../../specs/search/019-departamento-por-lotes/medicion.md)).
- (+) **Seguridad:** el ámbito del técnico sale siempre de la asignación vigente.
- (−) **Rendimiento:** hasta 6 consultas cortas a `lifecycle` por petición, en lugar de una larga por departamento.
- (−) **Mantenibilidad:** dos métodos más entre los dos módulos.
- **Se revisa si** la bandeja por departamento vuelve a incumplir el SLO de lectura.

## Verificación

- `ModularityTests`: sin ciclos ni uso de clases internas.
- Tests de la [spec `search/019`](../../specs/search/019-departamento-por-lotes/spec.md): mismo resultado que antes.
- [Medición](../../specs/search/019-departamento-por-lotes/medicion.md) antes y después con 100.000 y 1.000.000, con su `EXPLAIN`.
