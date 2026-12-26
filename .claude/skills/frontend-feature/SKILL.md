---
name: frontend-feature
description: "Convenciones del cliente web de UrbanPulse (React + TypeScript + Vite, mobile-first, mapas Leaflet): cliente de API con tipos generados, mapa, geolocalización del navegador, adjuntos y tests con Vitest + Testing Library + MSW. Úsala al crear o modificar código en frontend/."
---

# Cliente web: pantallas y funcionalidades

Decisión: ADR-0012 (`accepted`): web React + TypeScript + Vite. Tests: ADR-0012 y ADR-0011. Contrato de la API: ADR-0008. Lo que ningún ADR define va marcado **[PENDIENTE]**: no lo improvises; pregunta o abre una spec.

La base del cliente (spec `frontend/001`) ya trae la sesión, el cliente de la API, la navegación según el rol, los componentes de la guía visual (`docs/frontend/guia-visual/`) y `npm test` con Vitest, Testing Library y MSW. `react-leaflet` ya está instalado (lo usa P5). Cómo montar una pantalla: `frontend/README.md`.

## Estructura

Fijada por la spec `frontend/001`:

- `src/api/`: `client.ts` (`apiFetch`, `fetchBlob` y `ApiError`) y los tipos generados en `src/api/generated/`.
- `src/session/`: `useSession()` con `user`, `login`, `register` y `logout`. El token va en `sessionStorage`.
- `src/app/`: navegación con `react-router`. `access.ts` tiene las rutas con sus roles y su dueño; `routes.tsx`, la pantalla de cada una. Además, las guardas de rol, `Page` (la cabecera) y la navegación superior (`TopNav`).
- `src/ui/`: componentes y `tokens.css` de la guía visual.
- `src/lib/`: `messageFor(code)`, `relativeTime`, `actorLabel` y los textos de estados, prioridades y roles.
- `src/features/<módulo>/`: las pantallas de cada bloque. Cada dueño sustituye el hueco "En construcción" de su ruta.
- `src/test/`: setup, servidor MSW (`startApiServer`) y `renderApp(ruta, rol)`.

## Reglas

1. **Tipos de la API generados** con `openapi-typescript` a partir de `docs/api/openapi.json` (ADR-0008, ADR-0012). No declares a mano tipos que ya están en el contrato. Se generan en `src/api/generated/api.d.ts` antes de cada `dev`, `build` y `test`, y no se suben al repositorio.
2. **Errores:** el cliente convierte un ProblemDetail en un error tipado. La interfaz decide qué mostrar según `code`, **nunca** según el texto de `message` (ADR-0008).
3. **Desarrollo local:** el servidor de Vite reenvía `/api` al backend (`server.proxy` en `vite.config.ts`), sin CORS en desarrollo. La configuración de producción se decide con el despliegue.
4. **Mobile-first:** la interfaz se diseña para 360 px de ancho y se adapta al ordenador (ADR-0012).
5. **Mapa:** `react-leaflet` con teselas de OpenStreetMap y su atribución, centrado en Málaga. Sirve para mostrar incidencias (RF08) y para elegir la posición de una nueva.
6. **Localización:** la persona marca la posición en el mapa o escribe las coordenadas; `navigator.geolocation` es solo un punto de partida. Envía `locationSource` (`GPS`, `MAP` o `MANUAL`) y `accuracyMeters` **solo con GPS** (regla del backend, spec incidents/003). Contempla el permiso denegado; el GPS exige HTTPS fuera de `localhost`.
7. **Adjuntos:** `<input type="file" accept="image/jpeg,image/png,video/mp4">` (en el móvil abre la cámara o la galería). Un fichero por petición (`POST /api/v1/incidents/{id}/attachments`, campo `file`), máximo 20 MB por fichero. Valida tipo y tamaño en el cliente (RF05); el servidor vuelve a validar, por el contenido real. Los tipos permitidos están en ADR-0010 y ADR-0028: el servidor admite también MOV (`video/quicktime`), aunque la interfaz todavía no lo ofrece. El contrato, en las specs `incidents/005` y `incidents/016`. Para mostrar una foto, `fetchBlob` (el `<img src>` no manda el token).
8. **Lógica geoespacial en el backend** (ADR-0006): el cliente solo pinta y envía coordenadas; no calcula proximidad ni asocia activos.
9. **Consistencia eventual** (ADR-0004): tras crear una incidencia, su contexto y sus duplicados pueden tardar. Muestra un estado "calculando…", no un error.
10. **Estado:** local con React. No metas una librería de estado global sin un ADR.
11. **Accesibilidad** (guía visual): todo lo que se toca mide al menos 48 px (`--up-tap`); cada campo tiene su `<label>` y su error enlazado con `aria-describedby` (`TextField`); los errores y resultados se anuncian en una región `aria-live` (`Alert`); los estados y prioridades llevan siempre texto; iconos en trazo de 2 px, sin emojis.
12. **Estilos:** las variables `--up-*` de `src/ui/tokens.css` y los componentes de `src/ui/`. No escribas colores a mano.

## Tests (ADR-0012, ADR-0011)

- Vitest + Testing Library. Prioriza la lógica y los componentes críticos.
- API simulada con MSW; geolocalización simulada. Ejemplo en `.agents/skills/testing/reference.md`.
- Los E2E son opcionales.
- Antes de cerrar: `npm run lint && npm run build && npm test`, lo mismo que ejecuta el CI.
