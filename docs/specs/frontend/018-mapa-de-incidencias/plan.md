# Plan · 018 · Mapa de incidencias del personal

Spec: [spec.md](spec.md) · Issue: #204

## Pasos

### 1. Consulta del mapa y estado en la URL

- Ficheros: `frontend/src/features/search/map/mapApi.ts` (consulta con filtros y bordes, sin distrito ni departamento) y `mapQuery.ts` (zona y selección en la URL, comprobación de 0,5 grados).
- Test: `mapQuery.test.ts` (lectura y escritura de `lat`, `lng`, `zoom` y `selected`; zonas válidas, demasiado grandes y sin tamaño).
- Verificar: `cd frontend && npx vitest run src/features/search/map`.

### 2. Pantalla del mapa

- Ficheros: `MapPage.tsx`, `IncidentMap.tsx` (Leaflet: capas, eventos, puntos), `map.css`.
- `inboxQuery.ts`: `describeFilters`, que saca de `InboxPage` la descripción de los filtros activos; `InboxPage` la usa sin cambiar lo que se ve.
- Test: `MapPage.test.tsx` con `react-leaflet` simulado y la API con MSW (criterios 1 a 11 y 13).
- Verificar: `npx vitest run src/features/search`.

### 3. Navegación y enlaces entre lista y mapa

- Ficheros: `app/access.ts` (`/map` disponible, solo `OPERATOR` y `ADMIN`), `app/routes.tsx` (la pantalla en vez del hueco), `app/TopNav.tsx` (el técnico sin "Mapa"), `InboxPage.tsx` ("Ver en el mapa").
- Tests: `navigation.test.tsx` (pestañas por rol y técnico que abre `/map`; se quita el test de "En construcción", porque ya no queda ninguna pantalla así), `InboxPage.test.tsx` (enlace con filtros, criterio 12).
- Verificar: `npx vitest run src/app src/features/search`.

### 4. Documentación

- `docs/specs/frontend/deuda-tecnica.md` (D-F3), `CHANGELOG.md`.

## Verificación final

- [ ] `cd frontend && npm ci && npm run lint && npm run build && npm test` en verde (lo ejecuta el CI)
- [ ] Cada criterio de aceptación tiene su test:
  - Criterios 1 y 2 → "consulta la zona visible con los filtros de la URL"
  - Criterio 3 → "consulta la zona nueva al moverse y descarta la respuesta atrasada"
  - Criterio 4 → "no consulta una zona demasiado grande y pide acercar el mapa"
  - Criterio 5 → "avisa cuando hay más incidencias de las que se muestran"
  - Criterios 6 y 7 → "selecciona un punto, muestra su resumen y guarda la selección en la URL" y "recupera zona y selección de la URL"
  - Criterio 8 → "explica colores y formas en la leyenda"
  - Criterio 9 → "no envía distrito ni departamento y avisa"
  - Criterio 10 → "muestra el error con Reintentar" y "avisa si no carga el mapa base"
  - Criterio 11 → "dice que no hay incidencias en la zona"
  - Criterio 12 → "Ver en el mapa conserva los filtros" (bandeja) y "Ver en la lista conserva los filtros" (mapa)
  - Criterio 13 → "quita un filtro activo y mantiene los demás"
  - Criterio 14 → pestañas por rol en `navigation.test.tsx`
- [ ] Sin cambios en el contrato de la API

## ¿Qué haría fallar esto?

- Consultar con el mapa sin tamaño (jsdom o pantalla oculta) → 422; lo evita la comprobación de bordes iguales.
- Una respuesta lenta que pisa a la nueva → la evita abortar la consulta anterior.
- Variables CSS en `canvas` → los puntos van en SVG con clases.

## Riesgos y notas

- La ortofoto depende del servicio del IGN; si no carga, el callejero y la lista siguen disponibles.
- `TECHNICIAN` vuelve al mapa con D-S2, en la spec de `search` que limita la bandeja y el mapa a sus departamentos.
