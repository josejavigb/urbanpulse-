# Módulo de Búsqueda y Detección de Incidencias Duplicadas (`search`)

## Contexto y Visión General
El módulo `search` de UrbanPulse proporciona capacidades de consulta avanzada, filtrado territorial, estadísticas zonales y gestión de incidencias duplicadas.

### Requisitos Funcionales Asignados al Módulo:
- **RF07 (Búsqueda y Filtros):** Bandeja del personal y búsqueda por estado, categoría, fecha, prioridad, distrito y departamento ([spec 007](007-bandeja-personal/spec.md)).
- **RF08 (Filtro Territorial):** Búsqueda y filtrado basado en criterios geográficos *(se abordará en un issue/spec independiente)*.
- **RF15 (Estadísticas):** Indicadores agregados por categoría, distrito y estado *(se abordará en un issue/spec independiente)*.
- **RF16 (Gestión de Duplicados):** Gestión manual (confirmar/rechazar) y sugerencia de incidencias candidatas a duplicadas.
- **RF17 (Análisis Zonal):** Consulta y análisis agregados por zona geográfica y período temporal *(se abordará en un issue/spec independiente)*.

---

## Especificaciones por Funcionalidad
Las especificaciones detalladas, contratos API y planes de implementación de cada entrega se dividen en subcarpetas dedicadas:

- **005 · Gestión de candidatos a duplicados:** [`005-gestion-candidatos-duplicados/spec.md`](005-gestion-candidatos-duplicados/spec.md) (implementada en #55, RF16 base).
- **006 · Generación automática de duplicados:** [`006-deteccion-automatica-duplicados/spec.md`](006-deteccion-automatica-duplicados/spec.md) (implementado; Issue #56).
- **007 · Bandeja de incidencias del personal (RF07):** [`007-bandeja-personal/spec.md`](007-bandeja-personal/spec.md) (implementada en la PR #152, issue #148).
- **015 · Caché de los indicadores del panel (RF15 y RF17):** [`015-cache-de-indicadores/spec.md`](015-cache-de-indicadores/spec.md) (implementada, issue #388, ADR-0033).
- **RF08 / RF15 / RF17:** *(Se crearán sus specs individuales a medida que se inicien sus respectivas tareas)*.
