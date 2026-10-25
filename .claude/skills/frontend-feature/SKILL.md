---
name: frontend-feature
description: "Convenciones del cliente web de UrbanPulse (React + TypeScript + Vite, mobile-first, mapas Leaflet): cliente de API con tipos generados, mapa, geolocalización del navegador, adjuntos y tests con Vitest + Testing Library + MSW. Úsala al crear o modificar código en frontend/."
---

# Cliente web: pantallas y funcionalidades

Decisión: ADR-0012 (`proposed`, se sigue como convención): web React + TypeScript + Vite. Tests: ADR-0012 y ADR-0011. Contrato de la API: ADR-0008. Lo que ningún ADR define va marcado **[PENDIENTE]**: no lo improvises; pregunta o abre una spec.

`frontend/` ya existe (React 19 + TypeScript + Vite). Vitest, MSW y `react-leaflet` aún no están instalados: los añade la primera spec que los necesite.

## Estructura

**[PENDIENTE]** Estructura de carpetas, navegación (routing) y ruta de salida de los tipos generados. ADR-0012 solo fija React + TypeScript + Vite.

## Reglas

1. **Tipos de la API generados** con `openapi-typescript` a partir de `docs/api/openapi.json` (ADR-0008, ADR-0012). No declares a mano tipos que ya están en el contrato. Ruta de salida de los tipos: **[PENDIENTE]**.
2. **Errores:** el cliente convierte un ProblemDetail en un error tipado. La interfaz decide qué mostrar según `code`, **nunca** según el texto de `message` (ADR-0008).
3. **Desarrollo local:** el servidor de Vite reenvía `/api` al backend (`server.proxy` en `vite.config.ts`), sin CORS en desarrollo. La configuración de producción se decide con el despliegue.
4. **Mobile-first:** la interfaz se diseña para 360 px de ancho y se adapta al ordenador (ADR-0012).
5. **Mapa:** `react-leaflet` con teselas de OpenStreetMap y su atribución, centrado en Málaga. Sirve para mostrar incidencias (RF08) y para elegir la posición de una nueva.
6. **Localización:** la persona marca la posición en el mapa o escribe las coordenadas; `navigator.geolocation` es solo un punto de partida. Envía `locationSource` (`GPS`, `MAP` o `MANUAL`) y `accuracyMeters` **solo con GPS** (regla del backend, spec incidents/003). Contempla el permiso denegado; el GPS exige HTTPS fuera de `localhost`.
7. **Adjuntos:** `<input type="file" accept="image/jpeg,image/png,video/mp4">` (en el móvil abre la cámara o la galería). Un fichero por petición (`POST /api/v1/incidents/{id}/attachments`, campo `file`), máximo 20 MB por fichero. Valida tipo y tamaño en el cliente (RF05); el servidor vuelve a validar, por el contenido real. Los tipos permitidos están en ADR-0010 (en propuesta) y el contrato en la spec `incidents/005`.
8. **Lógica geoespacial en el backend** (ADR-0006): el cliente solo pinta y envía coordenadas; no calcula proximidad ni asocia activos.
9. **Consistencia eventual** (ADR-0004, en propuesta): tras crear una incidencia, su contexto y sus duplicados pueden tardar. Muestra un estado "calculando…", no un error.
10. **Estado:** local con React. No metas una librería de estado global sin un ADR.
11. **Accesibilidad:** criterios **[PENDIENTE]**.

## Tests (ADR-0012, ADR-0011)

- Vitest + Testing Library. Prioriza la lógica y los componentes críticos.
- API simulada con MSW; geolocalización simulada. Ejemplo en `.agents/skills/testing/reference.md`.
- Los E2E son opcionales.
- Antes de cerrar: `npm run lint && npm run build` (y `npm test` cuando Vitest esté configurado).
