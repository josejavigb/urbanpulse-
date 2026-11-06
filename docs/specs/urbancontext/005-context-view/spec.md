---
estado: implementada
modulo: urbancontext
rf: [RF24]
autor: juanjosolerg
fecha: 2026-10-27
---

# 005 · Vista contextual con Leaflet

Issue #76. Depende de #74 / PR #77. Revisión final delegada por el usuario;
PR encadenadas autorizadas sin merges.

## Objetivo y alcance

Mostrar la fotografía de P5 en componentes React aislados, con Leaflet y una
lista usable desde móvil aunque fallen las teselas. No implementa el mapa de
búsqueda RF08 de P4 ni cambia App.tsx, navegación o formularios ajenos.

## Criterios de aceptación

1. Dado un contexto pendiente, al mostrarlo se indica calculando o se permite
   actualizar, sin tratar la consistencia eventual como un error.
2. Dado un contexto degradado o no disponible, se muestran calidad, territorios,
   coordenadas y procedencia con fechas conocidas; no se inventa observedAt.
3. Dada una fotografía, Leaflet muestra la posición y sus candidatos, atribución
   OpenStreetMap y controles. El cliente no calcula distancias ni decide asociaciones.
4. Sin teselas, a 360 px se mantienen coordenadas, lista y selección; no hay
   desbordamiento horizontal. La lista es alternativa al mapa.
5. Solo un clic explícito emite la selección; los controles se desactivan durante
   el guardado, sin callback o para el activo confirmado. Un fallo permite reintentar
   sin exponer detalles internos.
6. Los mensajes de error se deciden por code; no por texto del servidor.
7. La previsualización indica que sus datos son sintéticos y su selección local.
8. Tests de componentes, lint y ambas compilaciones pasan. CI dedicado a P5
   ejecuta tests y build de la vista también en PR encadenadas.

## Contrato, datos y dependencias

`UrbanContextPanel` recibe un modelo de presentación propio y callbacks, sin
peticiones HTTP. `ContextMap` solo dibuja el snapshot. No duplica tipos HTTP
existentes: todavía no hay endpoint/OpenAPI de P5. Tras integrar P1 #66 y el
contrato de #39, el contenedor deberá usar tipos generados y adaptar la respuesta.

La entrada `/urban-context.html` y su configuración de build son independientes
de la aplicación principal. Son una previsualización, no una pantalla conectada.
No se añade router ni estado global. Sin cambios de datos, eventos o arquitectura.

## Verificación y límites

- 11 pruebas Vitest/Testing Library de estados, callback, selección y errores.
- `npm run lint`, `npm run build` y `npm run build:urban-context` en verde.
- Chromium real: escritorio 1440 px y móvil 360 px; tres marcadores SVG, atribución,
  selección explícita, ausencia de desbordamiento y lista accesible con teselas fallidas.
- El entorno no carga las teselas públicas; se verifica el fallback, no se afirma
  validación visual de un mapa base descargado. Capturas en `screenshots/`.
- No se añade MSW todavía porque no hay llamadas HTTP en esta entrega; se usará
  al conectar el cliente de API. No se usa geolocalización, que pertenece a RF04.

## Supuestos

- [CONFIRMADO] Leaflet/react-leaflet y Vitest/Testing Library según ADR-0012.
- [CONFIRMADO] El usuario exige esperar la integración de P1 #66 para endpoints.
- [CONFIRMADO] Los cambios compartidos se limitan a dependencias/lockfile y
  scripts necesarios para P5, más entrada propia de changelog. Workflow nuevo
  exclusivo P5, sin editar el CI existente.
- [PENDIENTE EXTERNO] Acceso a fuentes y teselas reales; no se sustituyen por datos
  ficticios de producción.
