# Plan · 021 · Panel de operación

Spec: [spec.md](spec.md) · Issue: #245

## Pasos

### 1. Periodo, filtros y petición

- Ficheros: `frontend/src/features/search/panel/panelQuery.ts` (periodo por días en Europe/Madrid, filtros de la URL, validación de 366 días, enlaces con estados explícitos) y `panelApi.ts` (petición con `series=WEEK`).
- Test: `panelQuery.test.ts` (periodos rápidos, periodo por defecto, URL no válida, enlaces).
- Verificar: `cd frontend && npx vitest run src/features/search/panel`.

### 2. Pantalla

- Ficheros: `PanelPage.tsx`, `IndicatorBars.tsx`, `WeeklySeries.tsx`, `panel.css`.
- Test: `PanelPage.test.tsx` con MSW (criterios 1 a 16).
- Verificar: `npx vitest run src/features/search`.

### 3. Navegación

- Ficheros: `app/access.ts` (`/panel`; `/map` con `TECHNICIAN`), `app/routes.tsx`, `app/TopNav.tsx` ("Panel" y el mapa del técnico), `ui/icons.tsx` (icono de gráfica en trazo de 2 px).
- Tests: `navigation.test.tsx` (pestañas por rol, técnico en `/map`, ciudadano y auditor en `/panel`), `InboxPage.test.tsx` (el técnico ve "Ver en el mapa").
- Verificar: `npx vitest run src/app src/features/search`.

### 4. Documentación

- `docs/specs/frontend/001-*/spec.md` (tabla de rutas), nota en `frontend/018`, `docs/specs/frontend/deuda-tecnica.md` (D-F5) y `CHANGELOG.md`.

## Verificación final

- [ ] `cd frontend && npm ci && npm run lint && npm run build && npm test` en verde (CI)
- [ ] Cada criterio con su test
- [ ] 360 px: todo lo que se toca mide al menos 48 px y nada se sale de la pantalla
