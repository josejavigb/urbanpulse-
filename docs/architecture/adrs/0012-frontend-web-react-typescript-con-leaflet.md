---
status: proposed
date: 2026-10-25
---

# ADR-0012: Cliente web React + TypeScript adaptado a móvil, con mapas Leaflet

## Contexto

- ADR-0009 eligió React Native para el cliente móvil, con `react-native-maps`.
- El profesor ha indicado que la primera versión se haga como **aplicación web** con mapas **Leaflet**, y que en el móvil basta con poder indicar las coordenadas de la incidencia (marcándolas en el mapa o escribiéndolas). No hace falta una aplicación nativa.
- El repositorio ya tiene un cliente web en `frontend/` (React 19 + TypeScript + Vite, PR #16).
- Con esto, **RF08 (mapa) vuelve al alcance de la v1**. RF08 es del módulo `search` (P4) según ADR-0003.
- Requisitos del cliente que no cambian: registrar incidencias (RF03), indicar su localización (RF04), adjuntar evidencias (RF05) y consultar sus incidencias (RF06).
- Principio del enunciado: la solución más sencilla que cumpla los atributos de calidad medidos.

## Opciones consideradas

1. Mantener React Native (ADR-0009).
2. Aplicación web React + TypeScript adaptada a móvil, con Leaflet para los mapas.
3. Aplicación web con otra biblioteca de mapas (MapLibre GL, Google Maps).

## Decisión

Opción 2. Sustituye a ADR-0009.

- **Cliente:** aplicación web en `frontend/` con React + TypeScript y Vite. Diseño mobile-first: se usa desde el navegador del móvil y del ordenador.
- **Mapas:** Leaflet, mediante `react-leaflet` (versión compatible con React 19). Teselas de OpenStreetMap con su atribución obligatoria. El mapa sirve para mostrar incidencias (RF08) y para elegir la posición de una nueva.
- **Localización:** la persona indica la posición marcándola en el mapa o escribiendo las coordenadas. Si el navegador da la posición del GPS (`navigator.geolocation`), se ofrece como punto de partida y se envía su precisión (`accuracyMeters`). El backend registra de dónde viene la posición (`GPS`, `MAP` o `MANUAL`).
- **Evidencias:** `<input type="file" accept="image/*,video/mp4">` (en el móvil abre la cámara o la galería).
- **API:** tipos TypeScript generados desde `docs/api/openapi.json` con `openapi-typescript` (ADR-0008). Errores tratados según el `code` del ProblemDetail, nunca según el texto.
- **Desarrollo local:** el servidor de Vite reenvía `/api` al backend (`server.proxy` en `vite.config.ts`), así que no hace falta CORS en desarrollo. La configuración de producción se decide con el despliegue.
- **Pruebas del cliente:** Vitest + Testing Library, con la API simulada (MSW). Sustituye a la mención de Jest de ADR-0011 para el frontend. E2E opcional.
- **Lógica geoespacial:** sigue en el backend (ADR-0006). El cliente solo pinta y envía coordenadas.

## Consecuencias

- (+) Una sola base de código para móvil y ordenador, sin emuladores ni tiendas de aplicaciones.
- (+) Leaflet es ligero, gratuito y sin clave de API.
- (+) Aprovecha el cliente que ya existe en `frontend/`.
- (−) Menos integración con el dispositivo que una app nativa (cámara y GPS dependen del navegador; el GPS exige HTTPS fuera de `localhost`).
- (−) Las teselas públicas de OpenStreetMap tienen una política de uso: valen para la v1 y las demos, no para tráfico real. Si se despliega con usuarios reales, se revisa (proveedor de teselas propio o del Ayuntamiento).
- Hay que alinear los documentos que dependían de ADR-0009: `AGENTS.md`, las skills `frontend-feature` y `testing`, `workspace.dsl` y el índice de ADR.

## Verificación

- La aplicación arranca con `npm run dev` y se ve correctamente en una pantalla de móvil (360 px de ancho) y de ordenador.
- Se puede elegir la posición de una incidencia en un mapa Leaflet centrado en Málaga, o escribir sus coordenadas.
- Registra una incidencia contra la API (`POST /api/v1/incidents`) a través del proxy de Vite.
- Hay al menos un test de componente con Vitest + Testing Library en el CI.
