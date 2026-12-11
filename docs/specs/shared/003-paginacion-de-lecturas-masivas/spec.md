---
estado: borrador        # borrador | aprobada | implementada
modulo: shared          # transversal: regla de paginación (R1, DD-001)
rf: []                  # no implementa RF: verifica RQ-05 del DD-001 en todos los listados
autor: Nacho
fecha: 2026-12-11
---

# 003 · Paginación de las lecturas masivas

Issue: #242 · Diseño: [DD-001](../../../design-docs/DD-001-arquitectura-segunda-iteracion.md) ("Regla de paginación (RQ-05)" y Q-3) · ADR: [0008](../../../architecture/adrs/0008-convenciones-api-rest-y-contrato-openapi.md) (cursor) y [0016](../../../architecture/adrs/0016-permitir-respuesta-acotada-sin-cursor-para-el-mapa.md) (excepción del mapa) · Reparto: R1

## Objetivo

Comprobar que se cumple la regla de paginación del DD-001 en todos los listados de la API y que no se rompe más adelante:
- toda lectura masiva va paginada por cursor;
- los catálogos cerrados no se paginan, pero llevan su tamaño máximo en el contrato;
- cualquier otra excepción tiene que estar aprobada y escrita.

Hoy la regla está en el DD-001, pero nada la comprueba. Además, uno de los listados que el DD-001 manda paginar (`GET /search/duplicates/{incidentId}`) sigue sin paginar.

## Inventario (`docs/api/openapi.json`, `develop` del 2026-12-11)

Las 23 lecturas `GET` que devuelven una lista:

| Ruta | Forma | Dueño | Según la regla |
|---|---|---|---|
| `/audit-logs`, `/incidents`, `/incidents/{id}/assignments`, `/incidents/{id}/attachments`, `/incidents/{id}/comments`, `/incidents/{id}/priority-changes`, `/incidents/{id}/status-changes`, `/notifications`, `/search/duplicate-candidates/{incidentId}`, `/search/incidents`, `/users` | `CursorPage` (`pageSize` y `pageToken`) | varios | Cumplen. Falta acreditar en cada una el orden estable, la última página y el ámbito de permisos (criterio 2) |
| `/search/map-incidents` | `items` + `truncated`, con `limit` | P4 | Excepción aprobada (ADR-0016) |
| `/categories`, `/departments` | lista | P1 | Catálogo cerrado: sin paginar, pero sin el tamaño máximo en el contrato |
| `/search/districts` | lista | P4 | Catálogo cerrado (distritos de Málaga): falta el tamaño máximo |
| `/priority-suggestions` | lista | P3 | Una fila por categoría como mucho: catálogo cerrado; falta el tamaño máximo |
| `/departments/{id}/teams`, `/departments/{id}/technicians` | lista | P1 | Del departamento: catálogo cerrado (pocos equipos y técnicos, spec `identity/014`); falta el tamaño máximo |
| `/search/duplicates/{incidentId}` | lista | P4 | **No cumple:** el DD-001 manda paginarla |

Las respuestas de un solo recurso que llevan una lista dentro (`/users/me`, `/users/{id}`, `/users/{id}/departments`, `/teams/{id}`) no son listados: sus listas están acotadas por el propio recurso.

## Alcance

- Incluye:
  - Un test de contrato, `PaginationContractTest` (P1, en `shared`), que recorre `/v3/api-docs` y falla si un `GET` devuelve una lista y no es `CursorPage`, ni está en la lista de excepciones con su motivo, ni declara su tamaño máximo. Así, un listado nuevo sin paginar se ve en el CI de la PR que lo añade.
  - El tamaño máximo de los catálogos cerrados en el contrato (`maxItems` del esquema), en los de P1 (`categories`, `departments`, `teams` y `technicians` de un departamento). En los de otros bloques (`search/districts` y `priority-suggestions`), una línea cada uno, con el visto bueno de su dueño.
  - Por cada listado paginado, que su test web o de integración acredite el orden estable, la continuidad entre páginas (ni se repite ni se pierde ninguna fila, también con empates en el orden), la última página con `nextPageToken` nulo y el ámbito de permisos. Donde falte, se añade el test en el módulo del dueño, declarado en el plan para que lo revise.
  - Paginar `GET /search/duplicates/{incidentId}`: lo hace su dueño (P4) en su propia issue. Esta spec solo la abre y deja la ruta en la lista de excepciones *temporales* del test, con el enlace a esa issue, hasta que entre.
  - El caso de #229 (`AssignmentService.incidentIdsAssignedTo`, deuda D-L8): no es una ruta REST, sino una lectura interna sin paginar. Se anota en el inventario con la decisión de José (medir con k6 y paginar por lotes si pasa del umbral), sin cambiarla.
- Fuera de alcance:
  - Los servicios de auditoría y de datos externos, que aún no existen. Cuando existan, su contrato pasa el mismo test (lo dirá su spec).
  - Cambiar el tamaño de página por defecto o el máximo (de 1 a 100, ADR-0008).

## Criterios de aceptación

1. Dado `/v3/api-docs`, cuando un `GET` devuelve una lista que no es `CursorPage`, entonces `PaginationContractTest` falla, salvo que la ruta esté en la lista de excepciones del test con su motivo (catálogo cerrado, ADR-0016 o una issue abierta) y, si es un catálogo, declare `maxItems` en su esquema. *Test de contrato, con un caso que demuestra que una ruta nueva sin paginar lo pone en rojo.*
2. Dado cada listado paginado del inventario, entonces existe un test que pide dos páginas con datos de empate en el campo de orden y comprueba que no se repite ni se pierde ninguna fila, que la última página trae `nextPageToken` nulo y que un usuario sin permiso no ve filas ajenas. Una tabla en el plan dice qué test lo acredita en cada ruta.
3. Dado `/categories`, `/departments`, `/departments/{id}/teams` y `/departments/{id}/technicians`, entonces su esquema en `docs/api/openapi.json` declara `maxItems`, con su motivo en la descripción, y `OpenApiContractTest` pasa con la instantánea regenerada.
4. Dado `/search/duplicates/{incidentId}`, entonces hay una issue de P4 para paginarla y el test la tiene como excepción temporal enlazada a esa issue. Cuando la issue se cierre, la excepción se quita.
5. Dado el inventario, entonces queda en esta spec (sección "Inventario") y en `docs/api/README.md`, con la regla para quien añada un listado.

## Contrato

No cambia ninguna ruta. Solo se añade `maxItems` (y su descripción) en el esquema de los catálogos de P1 y, con su dueño, en los otros dos. Se regenera `docs/api/openapi.json`.

## Impacto en otros módulos

- **P4 (search, Javi):** issue para paginar `/search/duplicates/{incidentId}`, y `maxItems` en `/search/districts`. Los tests de continuidad que falten en sus listados.
- **P3 (lifecycle, José):** `maxItems` en `/priority-suggestions`, los tests de continuidad que falten en sus cinco listados y el apunte de D-L8.
- **P2 (incidents, Fernando):** los tests que falten en `/incidents`, `/attachments` y `/comments`.

## Supuestos

- `[CONFIRMADO]` La regla y las excepciones de catálogos son del DD-001 (Q-3, decidida por el equipo); el mapa, del ADR-0016.
- `[INFERIDO]` Un test sobre `/v3/api-docs` basta para que la regla no se rompa: todos los listados están en el contrato, porque lo exige `OpenApiContractTest`.
- `[INFERIDO]` `maxItems` es un tamaño documentado, no una limitación que el servidor aplique.

## Preguntas abiertas

1. **¿Quién hace los tests de continuidad que falten en los listados de otros bloques?** Propuesta: yo hago el inventario de qué test acredita cada ruta y los que falten, en el módulo de su dueño y con su revisión. Así no pido trabajo a quienes están cerrando la etapa 2. Si prefieres que cada dueño haga los suyos, abro una issue por bloque.
2. **¿Qué `maxItems` ponemos?** Propuesta: categorías 100, departamentos 50, distritos 20 (Málaga tiene 11), sugerencias de prioridad las mismas 100 que categorías, equipos de un departamento 50 y técnicos de un departamento 200. Son holgados y solo documentan un orden de magnitud.
