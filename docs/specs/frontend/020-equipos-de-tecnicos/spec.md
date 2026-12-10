---
estado: aprobada        # borrador | aprobada | implementada
modulo: frontend
rf: [RF11, RF18]        # la pantalla de la spec identity/014 (deuda D-L4 de lifecycle, #301)
autor: Jose Javier
fecha: 2026-12-08
---

# 020 · Equipos de técnicos en administración

Issue: #326 · Backend: spec [`identity/014`](../../identity/014-equipos-de-tecnicos/spec.md), en la misma PR · La revisa Ignacio

## Objetivo

La spec `identity/014` añade equipos de técnicos dentro de cada departamento. Esta spec da al `ADMIN` la pantalla para gestionarlos: ver los equipos de cada departamento, crearlos, renombrarlos, darlos de baja, reactivarlos y elegir sus miembros entre los técnicos del departamento.

Sigue las demás pantallas de administración de `identity` (spec `frontend/008`) y la de prioridad sugerida de la #302 (spec `lifecycle/012`, decisión 14): estilos de `admin.css`, carga y error con `LoadState` y los departamentos con `listCatalog`, todo de `features/identity/admin/` [Revisión de Ignacio, #317].

## Alcance

- Incluye, en `frontend/src/features/identity/admin/`:
  - **Equipos** (`/admin/teams`): pantalla nueva, solo para `ADMIN`.
  - Un acceso "Equipos" en el inicio de administración (`/admin`) y la ruta en `app/access.ts` y `app/routes.tsx`.
  - Las llamadas nuevas en `adminApi.ts`, con los tipos generados de `docs/api/openapi.json`.
  - En la auditoría, los textos de las acciones `TEAM_CREATED`, `TEAM_UPDATED`, `TEAM_DEACTIVATED`, `TEAM_ACTIVATED` y `TEAM_MEMBERS_CHANGED` y del tipo de recurso `TEAM` (`adminMessages.ts`).
- Fuera de alcance:
  - Elegir un equipo al asignar (`AssignForm`) y el botón "Empezar" de sus miembros: son de la spec `lifecycle/015` (#317).
  - Ver los equipos de un técnico en su perfil o en `/admin/technicians`.
  - Cambiar los componentes comunes de los catálogos (`CatalogItem`, `CatalogForm`, `useCatalog`) o `LoadState`. Si hace falta, se declara en el plan para que lo revise Ignacio.

## Criterios de aceptación

Cada criterio se convierte en al menos un test (Vitest + Testing Library, con la API simulada con MSW), salvo el 13, que es manual porque los tests no ven estilos ni temas.

### Acceso

1. Dado un `ADMIN` en `/admin`, entonces ve el acceso "Equipos" ("Los técnicos de cada departamento que trabajan juntos."), que lleva a `/admin/teams`.
2. Dado un `CITIZEN`, `OPERATOR`, `TECHNICIAN` o `AUDITOR`, cuando abre `/admin/teams`, entonces no la ve: ve el aviso "Acceso denegado" de la spec `frontend/019` (criterio 8), como en las demás rutas `/admin…`, y "Ir a mi área" lo lleva a su inicio. La ruta solo tiene el rol `ADMIN` en `access.ts`.

### Lista por departamento

3. Dado un `ADMIN` en `/admin/teams`, cuando carga, entonces se piden los departamentos con `listCatalog<Department>('departments')` y ve un desplegable "Departamento" con los activos, por nombre, con el primero elegido. Para ese departamento se piden sus equipos (`GET /api/v1/departments/{id}/teams?includeInactive=true`) y ve cada uno con su nombre, "Activo" o "Inactivo" en texto y sus miembros por nombre, o "Sin miembros". Sin equipos, ve "Este departamento no tiene equipos".
4. Dado que cambia de departamento, entonces se piden los equipos del nuevo; si la respuesta del anterior llega tarde, se descarta (no se mezcla con la del departamento elegido).
5. Dado que no hay ningún departamento activo, entonces ve un aviso que lo explica, sin desplegable ni formulario.

### Crear y renombrar

6. Dado un nombre nuevo, cuando pulsa "Crear equipo", entonces se envía `POST /api/v1/departments/{id}/teams`, la lista se vuelve a pedir, el equipo aparece y sale un aviso de éxito. Con 409 `TEAM_NAME_TAKEN` ve "Ya hay un equipo con ese nombre en este departamento." junto al campo y conserva lo escrito. Con un nombre vacío no se envía nada y se pide el nombre.
7. Dado un equipo, cuando pulsa "Renombrar" y guarda otro nombre, entonces se envía `PATCH /api/v1/teams/{id}` solo con `name`, y la lista muestra el nombre nuevo. Los errores son los del criterio 6. Si no cambia el nombre, no se envía nada.

### Baja y reactivación

8. Dado un equipo activo, cuando pulsa "Dar de baja" y lo confirma, entonces se envía `:deactivate` y pasa a "Inactivo", con sus miembros. Un equipo inactivo tiene "Reactivar", sin confirmación (es fácil de deshacer, como en `frontend/008`). Si su departamento está de baja, el 422 `INVALID_DEPARTMENT` se muestra junto al equipo ("No se puede reactivar: su departamento está de baja.").

### Miembros

9. Dado un equipo, cuando pulsa "Cambiar miembros", entonces se piden en ese momento el equipo (`GET /api/v1/teams/{id}`) y los técnicos del departamento (`GET /api/v1/departments/{id}/technicians`, spec `identity/014`, decisión 9). Ve una casilla por técnico (`up-admin__checks`, como en `frontend/016`), marcadas según el equipo recibido y no según la fila. Mientras cargan no se puede guardar.
10. Dado ese formulario, cuando cambia las casillas y guarda, entonces se envía `PUT /api/v1/teams/{id}/members` con los ids marcados, la fila muestra los miembros que devuelve la API y sale un aviso. Con todas desmarcadas se guarda sin miembros.
11. Dado un error al guardar, entonces se muestra junto al formulario y se conserva lo marcado: con 422 `INVALID_TEAM_MEMBER` ("Algún técnico ya no es de este departamento.") se vuelven a pedir los técnicos; con 422 `INVALID_DEPARTMENT` o 404 `TEAM_NOT_FOUND`, el mensaje lo explica y la lista se vuelve a pedir.

### Errores de carga y auditoría

12. Dado que no cargan los departamentos o los equipos (error de red o 5xx), entonces se muestra `LoadState` con el mensaje común y "Reintentar", sin datos a medias (spec `frontend/008`, criterio 15); si falla la recarga después de un cambio, la lista anterior se queda con el error y "Reintentar", como en las categorías. Si lo que no carga es el formulario de miembros, el error y "Reintentar" salen en el formulario, sin poder guardar. Con 401 se cierra la sesión.
13. **Manual**, con el backend real a 360 px y en tema claro y oscuro: el `ADMIN` crea un equipo, le pone dos técnicos, lo renombra, lo da de baja y lo reactiva, y ve las cinco acciones en la auditoría. Sin desplazamiento horizontal y con botones de al menos 48 px. Solo usa clases de `admin.css` y componentes de la base (spec `frontend/012`).
14. Dadas entradas de auditoría con las acciones `TEAM_*` y el recurso `TEAM`, cuando el `ADMIN` abre la auditoría, entonces ve "Equipo creado", "Equipo renombrado", "Equipo dado de baja", "Equipo reactivado", "Miembros del equipo cambiados" y el tipo "Equipo". Además, "Equipo" aparece en el filtro "Tipo de recurso" de `/audit-logs`, que comparten el `ADMIN` y el `AUDITOR`: al filtrar por él se envía `resourceType=TEAM` [Revisión de Ignacio, #327].

### General

15. `npm run lint`, `npm run build` y `npm test` pasan enteros, con los tipos regenerados de `docs/api/openapi.json`.

## Contrato

No añade API: usa la de la spec `identity/014` (equipos y `GET /api/v1/departments/{id}/technicians`, en la misma PR) y `GET /api/v1/departments?includeInactive=true` con `listCatalog` (spec `identity/006`). Los tipos salen de `docs/api/openapi.json` con el generador de siempre.

## Impacto en otros módulos

- **Base del frontend y administración (Ignacio):** una ruta en `app/access.ts` y `app/routes.tsx`, el acceso en `AdminHomePage`, las llamadas en `adminApi.ts` y los textos en `adminMessages.ts`. No cambia componentes comunes.
- **lifecycle (José, #317):** ninguno. El listado de técnicos que usa la pantalla está en `identity/014`, en esta misma PR, así que no depende de la #317 (revisión de Ignacio en la #327).
- **Nadie más.**

## Supuestos

- `[CONFIRMADO]` La pantalla va en una spec de `frontend`, con `admin.css` y `LoadState` como en la #302 (Ignacio, #317, 2026-12-08).
- `[CONFIRMADO]` Solo la ve el `ADMIN`; el `AUDITOR` (#320, ya en `develop`) ve "Acceso denegado" con "Ir a mi área", como el resto de `/admin` salvo la auditoría (Ignacio, revisión de la #327, 2026-12-08 19:49).
- `[INFERIDO]` Los equipos se ven de un departamento cada vez, elegido en un desplegable, porque el listado del backend es por departamento. El desplegable solo ofrece departamentos activos: en uno de baja no se puede crear ni reactivar un equipo.
- `[INFERIDO]` Los miembros se eligen del listado de técnicos de un departamento y no de `GET /api/v1/users?role=TECHNICIAN`, que está paginado y trae todos los departamentos.
- `[CONFIRMADO]` El listado de técnicos de un departamento está en `identity/014`, en esta misma PR, y la pantalla no depende de la #317 (Ignacio, revisión de la #327, 2026-12-08).

## Preguntas abiertas

Ninguna.
