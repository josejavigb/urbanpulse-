---
estado: implementada
modulo: search
rf: [RF07]
autor: José
fecha: 2027-01-01
---

# 019 · La bandeja por departamento, por lotes

Issue: #229 · Deuda: [D-L8](../../lifecycle/deuda-tecnica.md) · Decisión: [ADR-0035](../../../architecture/adrs/0035-filtrar-por-departamento-en-lotes.md)

## Objetivo

La bandeja filtrada por departamento es lenta con muchas incidencias. Para devolver una página de 20, cada petición carga los ids de **todas** las incidencias asignadas al departamento.

Con 1.000.000 de incidencias no cumple el SLO de lectura ([experimento 4](../../../informe-calidad/exp4-volumen.md#bandeja-por-departamento)):

| | p50 | p95 | p99 |
|---|---:|---:|---:|
| SLO | 200 ms | 500 ms | 1.000 ms |
| Medido | **694,7 ms** | **798,6 ms** | 872,0 ms |

El cambio: `search` pregunta a `lifecycle`, de cada lote que lee, cuáles son del departamento. Ya lo hace así con el distrito.

## Alcance

- **Incluye:** `GET /api/v1/search/incidents` cuando hay límite de departamento. Es decir, el operador y el administrador que filtran por uno, y el técnico siempre.
- **Fuera de alcance:**
  - El panel de indicadores, que sigue cargando la lista entera (deuda D-S6 de `search`).
  - Qué estados se piden cuando no se marca ninguno.
  - El tope de 5 lotes por petición (spec [`search/011`](../011-orden-y-paginas-llenas-en-la-bandeja/spec.md)).

## Criterios de aceptación

**Mismo resultado**

1. Dado un `OPERATOR` o un `ADMIN` con `departmentId`, cuando consulta, entonces recibe solo lo asignado ahora a ese departamento. Lo que se reasignó a otro no sale.
2. Dado un `TECHNICIAN` de varios departamentos, cuando consulta sin `departmentId`, entonces recibe lo de todos ellos y nada más. Con uno suyo, solo lo de ese; con uno ajeno, 403 `FORBIDDEN`.
3. Dado cualquiera de los tres órdenes (`PRIORITY`, `NEWEST`, `OLDEST`), cuando se recorren todas las páginas con `nextPageToken`, entonces cada incidencia sale una sola vez, en orden y sin que falte ninguna.
4. Dados `departmentId` y `districtId` a la vez, entonces solo salen las incidencias que cumplen los dos.

**Página vacía**

5. Dado un departamento sin nada asignado, o un técnico sin departamentos, entonces responde 200 con la página vacía y sin `nextPageToken`, aunque haya más incidencias por leer.

**Coste**

6. Dada una petición con límite de departamento, entonces a `lifecycle` solo se le pregunta por los ids del lote leído (100 como mucho) y 5 veces como mucho. La bandeja ya no pide la lista completa.
7. Dada una petición sin límite de departamento, entonces no se pregunta nada a `lifecycle`.
8. Dadas 1.000.000 de incidencias, entonces los cuatro casos de la [medición](plan.md#la-medición) cumplen el SLO. Con 100.000, también, y ninguno empeora respecto a antes.

## Contrato

Sin cambios en la API. Entre módulos, `lifecycle.AssignmentService` gana dos métodos, sin endpoint ni rol:

```java
/** De ese lote, las incidencias cuya asignación activa es de alguno de esos departamentos. */
Set<Long> assignedAmong(Collection<Long> incidentIds, Set<Long> departmentIds);

/** Si alguno de esos departamentos tiene algo asignado ahora. */
boolean hasAssigned(Set<Long> departmentIds);
```

Con una lista vacía responden vacío y `false`, sin consultar. Si la consulta falla, lanzan la excepción: un fallo nunca se confunde con "no hay nada".

## Decisiones de diseño

1. **Se reutiliza `AssignmentRepository.findActiveIncidentIdsIn`**, que ya usa el mapa del técnico. Aplica la misma regla de asignación activa, y admite varios departamentos en una sola consulta.
2. **`hasAssigned` mantiene el criterio 5.** Por lotes no se sabe si el departamento está vacío o si lo suyo está más adelante. Sin esta consulta, un departamento vacío enseñaría "Cargar más". Se hace una vez, antes de leer lotes, donde hoy se comprueba si la lista está vacía.
3. **Primero el departamento y después el distrito**, como ahora.
4. **`incidentIdsAssignedTo` se queda** porque lo usa el panel.

## Eventos

Ninguno.

## Datos

Sin migración. Las dos consultas tienen índice: `assignments_incident_active_idx` y `assignments_department_active_idx`. Cuándo los usa PostgreSQL está en el [`EXPLAIN` de la medición](medicion.md#explain).

## Impacto en otros módulos

- **`lifecycle` (José):** los dos métodos y una consulta de existencia.
- **`search` (Javi):** el cambio en `StaffIncidentInboxService`. Lo revisa Javi.

## Supuestos

- `[CONFIRMADO]` Una incidencia tiene como mucho una asignación activa: lo garantiza un índice único.
- `[CONFIRMADO]` El lote nunca pasa de `pageSize`, que es 100 como máximo.
- `[CONFIRMADO]` Lo lento es cargar la lista: lo demuestra la [medición](medicion.md#era-cargar-la-lista).
- `[INFERIDO]` Si alguien reasigna una incidencia durante la petición, un lote puede ver el cambio y el anterior no. Hoy se ve una sola foto de las asignaciones, pero las incidencias ya se leen por lotes.

## Deuda técnica

| Parte de D-L8 | Queda |
|---|---|
| La bandeja carga todos los ids del departamento | **Cerrada**: se cumple el [criterio 8](medicion.md) |
| El panel carga todos los ids (`IndicatorsService`) | **Abierta**, junto a D-S6 |

Ninguna deuda nueva.

## Preguntas abiertas

Ninguna.
