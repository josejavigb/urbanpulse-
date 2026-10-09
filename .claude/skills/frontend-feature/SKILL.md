---
name: frontend-feature
description: "Convenciones del frontend móvil de UrbanPulse (React + TypeScript + Vite, PWA): estructura por funcionalidad, cliente de API con tipos generados, geolocalización, cámara y tests con Vitest + MSW. Úsala al crear o modificar código en frontend/."
---

# Frontend: pantallas y funcionalidades

Decisión: ADR-0009, que está en estado *proposed*. Si `frontend/` aún no existe, crearlo es una spec en sí misma: no lo improvises dentro de otra tarea.

## Estructura

```
frontend/src/
├── features/<modulo>/          ← espejo de los módulos backend: incidents, lifecycle, search…
│   ├── <Pantalla>Page.tsx
│   ├── components/
│   ├── api.ts                  ← llamadas de esta funcionalidad, usando el cliente compartido
│   └── *.test.tsx
├── shared/
│   ├── api/client.ts           ← fetch + token JWT + parseo de ProblemDetail
│   ├── api/schema.d.ts         ← GENERADO desde docs/api/openapi.json (no editar a mano)
│   └── ui/                     ← componentes reutilizables
└── app/                        ← rutas, layout, proveedores
```

## Reglas

1. **Tipos de la API generados** con `npx openapi-typescript ../docs/api/openapi.json -o src/shared/api/schema.d.ts`. No declares a mano tipos que ya están en el contrato.
2. **Errores:** el cliente convierte un ProblemDetail en un error tipado. La interfaz decide qué mostrar según `code`, **nunca** según el texto de `message`.
3. **Mobile-first:** diseña para 360 px de ancho y escala hacia arriba. Botones de al menos 44×44 px. Formularios cortos.
4. **Geolocalización:** `navigator.geolocation.getCurrentPosition`. Envía `accuracyMeters` (RF04) y contempla el permiso denegado (corrección manual de la posición).
5. **Fotos:** `<input type="file" accept="image/*" capture="environment">`. Valida tipo y tamaño en el cliente; el servidor vuelve a validar.
6. **HTTPS:** geolocalización y cámara solo funcionan en HTTPS o en `localhost`. Para probar en un móvil real, sirve el dev server con HTTPS.
7. **Consistencia eventual** (ADR-0004): tras crear una incidencia, su contexto y sus duplicados pueden tardar. Muestra un estado "calculando…", no un error.
8. **Accesibilidad:** cada input con su `<label>`. En los tests, busca por rol o etiqueta, no por clase CSS.
9. **Estado:** el estado local con React. No metas una librería de estado global sin un ADR.

## Tests

- Cada pantalla tiene un test con Vitest + Testing Library, con la API simulada con MSW (ejemplo en la skill `testing`).
- Antes de cerrar: `npm run lint && npm test && npm run build`.
