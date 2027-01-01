---
estado: implementada
modulo: frontend
rf: [RF08]
autor: Javi
fecha: 2026-12-05
---

# 018 · Mapa de incidencias del personal

Issue: #204 · Pendiente V1-01 (pantalla) de `docs/reparto.md` · Usa el endpoint de la spec `search/008` (PR #181)

## Objetivo

Hoy `/map` es una pantalla "En construcción". El endpoint del mapa (`GET /api/v1/search/map-incidents`, spec `search/008`) ya está en `develop`. Esta spec monta la pantalla: el operador ve en un mapa 2D las incidencias de la zona que mira, con los mismos filtros que la bandeja, abre una para ver un resumen y va a su detalle, y puede volver a la lista sin perder nada.

Es la base del mapa del panel de operación (DD-006); los indicadores y la vista combinada `/panel` van en sus propias specs.

## Alcance

- Incluye, en `frontend/src/features/search/map/`:
  - la pantalla `/map`, con base de ortofoto (PNOA del IGN) y callejero (OpenStreetMap) a elegir;
  - la consulta de la zona visible al moverse el mapa, con los filtros de la URL;
  - los puntos con color por prioridad y forma por estado, y su leyenda;
  - la selección de una incidencia, con un resumen y "Ver detalle";
  - una lista de lo que se ve en el mapa, accesible con el teclado y que sirve si el mapa base no carga;
  - el aviso de `truncated` y el de "acerca el mapa" cuando la zona es demasiado grande para el endpoint;
  - enlaces "Ver en el mapa" en la bandeja y "Ver en la lista" en el mapa, que conservan los filtros.
- También:
  - `/map` pasa a estar disponible en la navegación para `OPERATOR` y `ADMIN`;
  - `TECHNICIAN` deja de tener `/map`: el endpoint le responde 403 hasta que exista su ámbito (deuda D-S2 de `search`);
  - la descripción de los filtros activos se saca de `InboxPage` a una función de `inboxQuery.ts` para usarla en las dos pantallas, sin cambiar lo que se ve.
- Fuera de alcance:
  - La vista combinada `/panel` con indicadores (DD-006, #245).
  - Filtrar el mapa por distrito y por departamento: el endpoint no lo admite (spec `search/008`). Se avisa (criterio 9) y queda como deuda D-F3.
  - El mapa del técnico: llega con D-S2, cuando `search` pueda acotarlo a sus departamentos (#286).
  - Agrupar puntos cercanos (clusters): con un máximo de 500 puntos no hace falta.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un `OPERATOR` en `/map`, cuando el mapa está listo, entonces se consulta `GET /api/v1/search/map-incidents` con los cuatro bordes de la zona visible y `limit=500`, y cada incidencia de la respuesta aparece como un punto.
2. Dada una URL de `/map` con filtros (`statuses`, `categoryId`, `priority`, `createdFrom`, `createdTo`), cuando se consulta, entonces la petición lleva esos filtros con los mismos nombres que la bandeja (spec `frontend/011`). Los valores no válidos se ignoran, igual que en la bandeja.
3. Dado que el usuario mueve o acerca el mapa, cuando termina, entonces se consulta la zona nueva y la respuesta de una consulta anterior que llegue tarde no se pinta.
4. Dada una zona visible de más de 0,5 grados en latitud o en longitud, cuando el mapa termina de moverse, entonces no se consulta y se muestra "Acerca el mapa para ver las incidencias de la zona".
5. Dada una respuesta con `truncated: true`, entonces se avisa de que hay más incidencias de las que se muestran y de que hay que acercar el mapa o filtrar.
6. Dado un punto, cuando se pulsa (o se elige en la lista), entonces queda marcado en el mapa y en la lista y se muestra su resumen: título, estado, prioridad, dirección si la tiene, cuándo se creó y un enlace "Ver detalle" a `/incidents/{id}`.
7. Dada una incidencia seleccionada, cuando se abre su detalle y se vuelve atrás, entonces el mapa conserva los filtros, la zona y la selección (van en la URL).
8. Dada la respuesta, cuando se muestra, entonces la leyenda explica los colores de prioridad (incluida "Sin prioridad") y las formas de estado, siempre con texto.
9. Dada una URL con `districtId` o `departmentId`, entonces el mapa no los envía (el endpoint no los admite) y avisa de que distrito y departamento solo filtran la lista.
10. Dados los errores del endpoint (422 `VALIDATION_ERROR`, 403 `FORBIDDEN` u otro), entonces se muestra el mensaje correspondiente con "Reintentar" y la pantalla no se rompe. Si el mapa base no carga, se avisa y la lista sigue disponible.
11. Dados una zona sin incidencias y la carga en curso, entonces se dice "No hay incidencias en esta zona con estos filtros" y "Cargando incidencias…".
12. Dada la bandeja con filtros, cuando se pulsa "Ver en el mapa", entonces `/map` abre con los mismos filtros; y "Ver en la lista" lleva de vuelta a `/inbox` con ellos.
13. Dados los filtros activos en el mapa, entonces se muestran como en la bandeja y cada uno se puede quitar sin perder los demás.
14. Dada la navegación, entonces `OPERATOR` y `ADMIN` ven "Mapa" como enlace; `TECHNICIAN` no lo ve, y si abre `/map` vuelve a su inicio. Desde la spec `frontend/019`, ve el aviso "Acceso denegado" y vuelve a su inicio con "Ir a mi área". Desde la spec `frontend/021`, con D-S2 cerrada, el `TECHNICIAN` también ve "Mapa" y abre `/map`.

## Contrato (ADR-0008)

Sin cambios. Usa `GET /api/v1/search/map-incidents` tal como está en `docs/api/openapi.json` (spec `search/008`), con los tipos generados `IncidentMapResponse` e `IncidentMapPoint`.

## Decisiones de diseño

1. **La URL guarda los filtros, la zona y la selección.** Los filtros con los nombres de la bandeja (spec `frontend/011`), y además `lat`, `lng`, `zoom` y `selected`. Al moverse o seleccionar se reemplaza la entrada del historial, para que "Volver" no recorra cada movimiento.
2. **Sin consultas imposibles.** Si la zona supera 0,5 grados, o el mapa aún no tiene tamaño (bordes iguales), no se consulta: el endpoint lo rechazaría con 422.
3. **Puntos en SVG con clases CSS.** Color por prioridad y forma por estado con las variables de `tokens.css`, así que siguen el tema claro u oscuro. Con un máximo de 500 puntos no hace falta el `canvas` que proponía el DD-006 (7.6), y el `canvas` no admite variables CSS.
4. **Formas por estado:** relleno para las pendientes de atender (`REPORTED`, `VALIDATED`, `REOPENED`), anillo para las que están en resolución (`ASSIGNED`, `IN_PROGRESS`) y punto pequeño y tenue para las terminadas (`RESOLVED`, `CLOSED`, `REJECTED`).
5. **La lista de lo que se ve** va debajo del mapa, plegable, con un botón por incidencia. Es la vía de teclado y lector de pantalla, y la alternativa si el mapa base falla.
6. **Base de ortofoto por defecto** (guía de vistas aprobadas, #232), con el callejero como alternativa. Las dos con su atribución.
7. **Catálogos solo si hacen falta.** El mapa pide categorías, distritos o departamentos solo para nombrar un filtro activo de ese tipo.
8. **El técnico no ve el mapa** mientras el endpoint le responda 403 (D-S2). Se le quita de la navegación y de las rutas permitidas, en vez de enseñarle un error. Sustituida por la spec `frontend/021`: `search` ya acota el mapa al ámbito del técnico.

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **`search` (backend):** ninguno; usa el endpoint de la spec `search/008`.
- **Navegación (spec `frontend/001` y `012`):** `/map` sale de "En preparación" y deja de estar en las rutas del técnico. Ya no queda ninguna pantalla "En construcción", así que se quitan el hueco de `routes.tsx` y su test.

## Supuestos

- `[CONFIRMADO]` El endpoint admite `statuses`, `categoryId`, `priority`, `createdFrom`, `createdTo` y `limit` (máximo 1000), y rechaza una zona de más de 0,5 grados (spec `search/008`).
- `[CONFIRMADO]` El endpoint excluye los duplicados confirmados (spec `search/008`, criterio 14).
- `[INFERIDO]` La ortofoto del PNOA se sirve por WMTS en `www.ign.es` con la matriz `GoogleMapsCompatible`, sin clave.

## Deuda técnica

- **D-F3 (nueva):** el mapa no filtra por distrito ni por departamento porque el endpoint no lo admite. Se resuelve añadiendo esos filtros al endpoint (con el mismo cuidado de "antes del límite" que los demás).

## Preguntas abiertas

Ninguna.
