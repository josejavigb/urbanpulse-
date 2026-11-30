# Plan · 011 · Filtros de la bandeja en la URL

Spec: [spec.md](spec.md)

## Pasos

### 1. Filtros de la URL

- Ficheros: `frontend/src/features/search/inbox/inboxQuery.ts` (leer y escribir los filtros con los nombres de la API, ignorar los valores no válidos y contar los activos).
- Test que lo demuestra: `InboxPage.test.tsx`, criterios 1 y 3.
- Verificar: `cd frontend && npm test -- src/features/search/inbox/InboxPage.test.tsx`
- [x] Hecho

### 2. La bandeja lee y escribe la URL

- Ficheros: `frontend/src/features/search/inbox/InboxPage.tsx`. Los filtros aplicados salen de `useSearchParams`; cada cambio válido reemplaza la URL y relanza la consulta; sin botón "Aplicar filtros"; "Limpiar filtros" deja la URL vacía; error junto a las fechas si el inicio es posterior al fin.
- Test que lo demuestra: `InboxPage.test.tsx`, criterios 2, 4, 6 y 7.
- Verificar: el mismo comando.
- [x] Hecho

### 3. Filtros activos y panel plegable

- Ficheros: `InboxPage.tsx` (lista de filtros activos con "Quitar", `<details>` que empieza plegado por debajo de 720 px) e `inbox.css`.
- Test que lo demuestra: `InboxPage.test.tsx`, criterios 5 y 8.
- Verificar: el mismo comando.
- [x] Hecho

## Verificación final

- [ ] `cd frontend && npm ci && npm run lint && npm run build && npm test` en verde (lo ejecuta el CI)
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → "carga los filtros de la URL en la consulta y en el formulario"
  - Criterio 2 → "aplica cada filtro al cambiarlo, sin botón, y lo guarda en la URL"
  - Criterio 3 → "ignora los valores de la URL que no son válidos"
  - Criterio 4 → "no consulta con la fecha de inicio posterior a la de fin y avisa junto al campo"
  - Criterio 5 → "quita un filtro activo y mantiene los demás"
  - Criterio 6 → "conserva los filtros al abrir una incidencia y volver atrás"
  - Criterio 7 → "limpiar filtros vuelve a los valores iniciales del rol"
  - Criterio 8 → "pliega los filtros en pantallas estrechas y cuenta los activos"
  - Criterio 9 → "sincroniza el formulario cuando la URL cambia con la bandeja abierta"
- [x] Sin cambios en el contrato de la API

## ¿Qué haría fallar esto?

- Añadir una entrada al historial por cada filtro → "Volver" recorrería los filtros; lo evita `replace`.
- Volver del detalle con la URL sin filtros → lo detecta el test del criterio 6.
- Una URL con valores raros que rompe la consulta → lo detecta el test del criterio 3.

## Riesgos y notas

- PR con `Refs #204`: la búsqueda por texto y el mapa de la #204 van en otras specs.
