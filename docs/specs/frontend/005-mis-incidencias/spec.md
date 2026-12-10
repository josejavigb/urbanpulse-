---
estado: implementada    # borrador | aprobada | implementada
modulo: frontend
rf: [RF06]
autor: Fernando
fecha: 2026-11-02
---

# 005 · Mis incidencias del ciudadano

Issue: #144

## Objetivo

`/incidents` es la pantalla de inicio del ciudadano (`homeOf` en `app/access.ts`), pero hoy muestra el hueco "En construcción": el ciudadano no puede ver las incidencias que ha registrado ni su estado, y la demo empieza en una pantalla vacía.

Esta spec sustituye ese hueco (de P2, spec `frontend/001`) por la lista de las incidencias del usuario, con su estado y su última novedad, y un acceso a cada detalle (spec `frontend/004`).

## Alcance

- Incluye, en `frontend/src/features/incidents/list/`:
  - La lista de incidencias del usuario, en el orden de la API, paginada por cursor con "Cargar más".
  - Una tarjeta por incidencia (título, estado, categoría y fecha) que lleva a su detalle.
  - Los estados de carga, vacío (con acceso a "Nueva incidencia") y error.
  - La pantalla en la ruta `/incidents` de `frontend/src/app/routes.tsx`.
- Fuera de alcance:
  - Filtros, búsqueda u orden propio: la guía visual los deja fuera y la API no los ofrece.
  - Reabrir desde la lista: vive en el detalle (P3, spec `frontend/002`).
  - El listado para el personal: es la bandeja de P4 (RF07).
  - Cambios en el backend.

## Ruta

| Ruta | Pantalla | Roles | Dueño |
|---|---|---|---|
| `/incidents` | Mis incidencias | `CITIZEN` | P2 (esta spec) |

Ya está en `frontend/src/app/access.ts` y en la barra inferior ("Mis incidencias"). Esta spec solo cambia su pantalla en `routes.tsx`. El personal que abra `/incidents` vuelve a su inicio, como ya hace `RequireRole`.

## Contrato (ADR-0008)

Ya existe en `docs/api/openapi.json`; no se cambia.

| Método | Ruta | Token | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/incidents?reporter=me&pageSize=&pageToken=` | Sí | — | 200 `CursorPageIncidentSummary` | 401, 422 `VALIDATION_ERROR`, `INVALID_PAGE_TOKEN` |
| GET | `/api/v1/categories` | No | — | 200 `CategoryResponse[]` (solo activas) | — |

- `IncidentSummary`: `id`, `title`, `status`, `categoryId` (puede ser nulo), `createdAt`, `updatedAt`.
- Orden de la API: `createdAt` descendente y después `id` descendente (spec `incidents/004`). El cliente no reordena.
- Tipos: `components['schemas']['IncidentSummary']` y `Category` (ya definido en `features/incidents/detail/detailApi.ts`).

## Diseño

- `MyIncidentsPage.tsx`: la página, dentro de `Page` con el título "Mis incidencias".
- `IncidentCard.tsx`: la tarjeta, que es un enlace a `/incidents/{id}` con el título como nombre accesible, `StatusBadge` con texto y una línea "Categoría · Actualizada hace …".
- `myIncidentsApi.ts`: la ruta del listado y, si hacen falta, los textos de error propios.
- Reutiliza `useCursorList` y `ListStatus` (de `features/incidents/detail/`, P5), `detailApi.categories`, `relativeTime`, `messageForError`, `Card`, `StatusBadge` y `Button`.
- El estado vacío es propio de la pantalla (texto y enlace "Crear incidencia" a `/incidents/new`); `ListStatus` recibe `empty={false}` para no repetir su "No hay …".

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library + MSW).

1. **Dado** un ciudadano con incidencias, **cuando** abre `/incidents`, **entonces** ve una tarjeta por incidencia, en el orden de la API, con el título, el estado en texto (`StatusBadge`), el nombre de la categoría y "Actualizada hace …" a partir de `updatedAt`.
2. **Dada** una tarjeta, **cuando** el ciudadano la pulsa, **entonces** va a `/incidents/{id}`.
3. **Dada** una respuesta con `nextPageToken`, **cuando** pulsa "Cargar más", **entonces** se añade la página siguiente detrás de la actual, sin repetir incidencias; sin más páginas, el botón desaparece.
4. **Dado** un ciudadano sin incidencias, **cuando** abre `/incidents`, **entonces** ve un mensaje de lista vacía y un enlace "Crear incidencia" a `/incidents/new`.
5. **Dado** que el listado falla, **cuando** se muestra el error, **entonces** sale un mensaje según su `code` con un botón para reintentar; con `INVALID_PAGE_TOKEN`, el botón vuelve a cargar la lista desde el principio.
6. **Dadas** las categorías, **entonces** se piden una sola vez; `categoryId` nulo muestra "Sin categoría"; un id que la API ya no devuelve (categoría dada de baja) no muestra un nombre inventado; y si falla `GET /api/v1/categories`, la lista se muestra igual, sin nombres de categoría.
7. **Dado** un usuario de personal (`OPERATOR`, `TECHNICIAN` o `ADMIN`), **cuando** abre `/incidents`, **entonces** vuelve a su inicio y no se pide el listado. Desde la spec `frontend/019`, ve el aviso "Acceso denegado" (sin pedir el listado) y vuelve a su inicio con "Ir a mi área".
8. **Dada** la maqueta `docs/frontend/guia-visual/04-mis-incidencias.png`, la pantalla funciona a 360 px sin desbordarse, usa los tokens `--up-*` y los componentes de `ui/`, los controles miden al menos 48 px, y las cargas y los errores se anuncian (`aria-live`).

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **P5 (`features/incidents/detail/useCursorList.ts`):** se le añade un parámetro opcional `pageSize`, con 6 por defecto, para que el detalle no cambie; esta pantalla pide 20. Es un cambio mínimo en código de P5: se declara en el plan y se pide su revisión en el PR.
- **P1 y P3:** ninguno. No se tocan `access.ts`, `BottomNav` ni la base del frontend.

## Decisiones

1. **Fecha de la tarjeta:** `updatedAt`, con la etiqueta "Actualizada hace …" para que no se confunda con la fecha de creación, que es la que ordena la lista (2026-11-02).
2. **Tamaño de página:** 20, con el parámetro opcional en `useCursorList` descrito en "Impacto en otros módulos" (2026-11-02).
3. **Paginación:** "Cargar más", como el detalle y los avisos (2026-11-02).

## Supuestos

- `[CONFIRMADO]` El endpoint, sus parámetros y el orden por `createdAt` descendente están en `IncidentController.findMine` e `IncidentRepository`.
- `[CONFIRMADO]` `/incidents` es solo para `CITIZEN` (`access.ts`) y `homeOf` lleva al ciudadano a esta ruta.
- `[CONFIRMADO]` La guía visual deja fuera los filtros y el botón "Reabrir" de esta pantalla.
- `[INFERIDO]` `GET /api/v1/categories` sin token devuelve solo las categorías activas, así que una categoría dada de baja no tiene nombre en el cliente; es el mismo trato que le da el detalle (spec `frontend/004`).

## Preguntas abiertas

Ninguna.
