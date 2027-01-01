---
estado: implementada
modulo: incidents
rf: [RF07, RF08]
autor: Fernando Pinilla Molina
fecha: 2026-12-30
---

# 020 · Número de reportes en la bandeja y en el mapa

Issues: #197 y #390 · Lo pide Javi en la #427 · Amplía las specs [`incidents/018`](../018-reportes-e-incidencia-operativa/spec.md), [`search/007`](../../search/007-bandeja-personal/spec.md) y [`search/008`](../../search/008-mapa-incidencias/spec.md)

## Objetivo

Desde que se unen incidencias (#407), una puede tener reportes de varios ciudadanos. El personal solo lo ve en el detalle. Con `reportCount` en la bandeja y en el mapa, sabe qué averías ha comunicado más gente sin abrirlas una a una.

## Alcance

- **Incluye:**
  - en `incidents`, el recuento de reportes vigentes de un grupo de incidencias y `reportCount` en los puntos del mapa;
  - en `search`, el campo `reportCount` en `StaffIncidentSummary` y en `IncidentMapPoint`.
- **Fuera de alcance:**
  - pintarlo en la web (Q-1);
  - ordenar o filtrar por número de reportes;
  - el `report_count` del panel, que lo lleva la spec `search/016` (#427).

## Criterios de aceptación

1. Dada una incidencia con un solo reporte, cuando el personal consulta la bandeja o el mapa, entonces su `reportCount` es 1.
2. Dada B unida en A, cuando se consultan la bandeja y el mapa, entonces A sale con `reportCount` 2, igual que en su detalle, y B no sale.
3. Dado que después se separa un reporte de A, entonces A y la incidencia nueva salen con `reportCount` 1.
4. Dada una página de la bandeja con varias incidencias, cuando se consulta, entonces los reportes se cuentan con una sola consulta agrupada, y solo los de las incidencias devueltas. También cuando los filtros de distrito o departamento obligan a leer varios lotes (spec `search/011`).
5. Dado el mapa, cuando se consulta, entonces los reportes se cuentan con una sola consulta agrupada, y solo los de los puntos devueltos: ni el que sobra para calcular `truncated` ni los que quedan fuera del ámbito del técnico.
6. Dada una consulta sin resultados, entonces no se cuentan reportes.
7. Dado el relleno del panel (`IncidentFactsBackfill`), cuando recorre las incidencias con `searchForStaff`, entonces no hace ninguna consulta nueva.
8. Dado el contrato, entonces solo se añade `reportCount` a los dos esquemas. Roles, filtros, orden, límites, cursores y errores no cambian.

## Contrato (ADR-0008)

| Método | Ruta | Cambio |
|---|---|---|
| GET | `/api/v1/search/incidents` | `StaffIncidentSummary` gana `reportCount` |
| GET | `/api/v1/search/map-incidents` | `IncidentMapPoint` gana `reportCount`, obligatorio en el esquema como sus demás campos |

`reportCount` es un entero (`int32`), nunca nulo. Se regenera `docs/api/openapi.json`.

Fachada de `incidents`:

    /** Reportes vigentes de cada incidencia. Una sola consulta; un id sin reportes no aparece. */
    Map<Long, Integer> reportCountsOf(Collection<Long> incidentIds);

    record IncidentMapCandidate(/* los nueve campos de hoy */, int reportCount) {}

`reportCountsOf` no mira el rol, igual que `searchForStaff`: `search` ya lo ha exigido y solo pide el recuento de las incidencias que va a devolver.

## Decisiones de diseño

1. **En la bandeja, un método aparte y no un campo en `IncidentSearchCandidate`** (Fernando, 2026-12-30). La bandeja llama a `searchForStaff` hasta 5 veces por página cuando filtra por distrito o departamento, y descarta filas de cada lote. Con el campo en el candidato habría hasta 5 consultas de recuento por página. Con la #429 les pasaría siempre a los técnicos. Con el método, `search` cuenta una vez, con la página ya elegida.
2. **En el mapa, el campo va en `IncidentMapCandidate`.** `findForMap` ya devuelve la selección final, así que cuenta una vez, después de aplicar el ámbito y el límite.
3. **Una consulta agrupada y no una subconsulta en las que ya hay.** El SQL de la bandeja y del mapa no cambia, ni los ficheros de `scripts/volume-data/sql/explain` que lo comprueban.
4. **Sin reportes, 0.** Toda incidencia vigente tiene al menos uno. Solo puede salir 0 si otra persona une la incidencia entre la lectura de la lista y el recuento; al recargar ya no aparece.

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Sin migraciones: la consulta usa el índice `reports_incident_id_idx`, que ya existe.

## Impacto en otros módulos

- **`search` (Javi, lo revisa él):** los dos DTO de respuesta y los dos servicios que los construyen. Los ficheros, en el [plan](plan.md).
- **Relleno del panel (`search`):** no cambia. Usa `searchForStaff`, que sigue igual, y no escribe `report_count`: ese dato lo mantienen los eventos de unir y separar de la #427. Sumarlo también desde el relleno podría contarlo dos veces.
- **`frontend`:** ningún cambio visible. Los tipos se generan del contrato, y los datos de prueba tipados de la bandeja y del mapa necesitan el campo para que compile el build.

## Supuestos

- `[CONFIRMADO]` `incidents` expone el dato y Fernando cambia también las dos respuestas de `search` (revisión de la #427).
- `[CONFIRMADO]` El técnico puede ver el número: ya lo ve en el detalle de las incidencias de su ámbito (spec `incidents/018`, criterio 14).
- `[INFERIDO]` Una consulta más por petición, por índice y con 1.000 ids como mucho, no cambia de forma apreciable el tiempo del mapa. No está medido.

## Preguntas abiertas

- **Q-1 (Fernando y Javi):** ¿se pinta en la web en esta misma PR o con la pantalla de unir (#390)? Propuesta: con la pantalla de unir, que ya cambia la bandeja. No bloquea esta spec.
