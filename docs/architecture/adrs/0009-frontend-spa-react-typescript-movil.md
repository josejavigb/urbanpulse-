---
status: proposed
date: 2026-10-03
---

# Construir el frontend como SPA web mobile-first con React + TypeScript (PWA)

## Contexto

- La primera entrega (en unas 3 semanas) es una aplicación principalmente móvil.
- El equipo conoce React + TypeScript de clase, y el ejemplo de contenedores de los apuntes usa "Web Frontend · React / TypeScript".
- El ciudadano necesita geolocalización (RF04) y fotos (RF05). El enunciado pide una interfaz sencilla.

## Opciones consideradas

1. SPA web responsive e instalable (PWA) con Vite + React + TypeScript.
2. App nativa multiplataforma con React Native / Expo.
3. Vistas renderizadas en servidor (Thymeleaf).

## Decisión

Opción 1, en la carpeta `frontend/`:

- Vite + React + TypeScript, diseño mobile-first y React Router.
- Geolocalización con `navigator.geolocation`. Cámara con `<input type="file" accept="image/*" capture="environment">`.
- PWA básica (manifest + service worker) para poder instalarla en el móvil.
- Organización por funcionalidad, espejo de los módulos del backend: `src/features/incidents`, `src/features/lifecycle`… El código común va en `src/shared`.
- Cliente HTTP con los tipos generados del contrato (ADR-0008).
- Tests con Vitest + Testing Library, simulando la API con MSW.
- En docker-compose se sirve como estáticos detrás de nginx. En desarrollo se usa el servidor de Vite.

## Consecuencias

- (+) Una sola base de código, con lo que el equipo ya sabe.
- (+) Despliegue trivial (estáticos; en AWS, S3 + CloudFront).
- (−) Acceso nativo limitado: por ejemplo, las notificaciones push en iOS.
- (−) **El navegador solo permite geolocalización y cámara en HTTPS o en `localhost`.** Para probar desde un móvil real contra el portátil hace falta HTTPS (certificado de desarrollo de Vite o un túnel). Hay que tenerlo en cuenta antes de la demo.

## Verificación

- Tests de componentes de las pantallas de reporte y listado, con la API simulada.
- Antes de la demo, prueba manual en un móvil real a través de HTTPS.
