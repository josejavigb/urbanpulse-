# Plan · 005 · Vista contextual P5

1. [x] Modelo de presentación y panel de estados en
   `frontend/src/features/urbancontext/`, sin tocar componentes ajenos.
2. [x] Mapa react-leaflet y fallback accesible a coordenadas/lista.
3. [x] Previsualización separada con fixtures sintéticas explícitas, sin API.
4. [x] Vitest y Testing Library: 11 pruebas, sin fallos. Configuración y scripts
   propios de P5; workflow nuevo `.github/workflows/urbancontext-ui.yml`.
5. [x] Lint sin advertencias y build principal + build de P5 en verde.
6. [x] Chromium a 1440 y 360 px: tres marcadores, atribución, selección local,
   sin errores JavaScript ni desbordamiento; fallback de teselas probado.
7. [x] Diff revisado: sin cambios en versiones de dependencias existentes, sin
   paquetes previos eliminados, sin cambios en App.tsx ni navegación. Commits y push realizados;
   PR #79 encadenada sobre #77, sin merge.

Comandos desde frontend:

```bash
npm ci
npm run test:urban-context
npm run lint
npm run build
npm run build:urban-context
npm run dev
```

Previsualizar `http://localhost:5173/urban-context.html`. El build adicional genera
`dist/urban-context/urban-context.html`; el build principal conserva su entrada.
No se ejecuta la suite backend otra vez: esta entrega no cambia Java ni migraciones.
La última suite backend de la base es de 468 pruebas sin fallos.

Los tests del panel aíslan el mapa; Chromium comprueba el mapa real. Capturas:
[escritorio](screenshots/desktop.png), [móvil](screenshots/mobile.png).
No hay cambios de OpenAPI porque los endpoints esperan P1 #66 por instrucción
expresa. No presentar la previsualización como una integración terminada.
