---
estado: borrador        # borrador | aprobada | implementada
modulo: frontend
rf: [RF02, RF18]
autor: Ignacio
fecha: 2026-11-05
---

# 008 · Pantallas del administrador

Issue: #N

## Objetivo

El rol `ADMIN` ya puede gestionar las categorías y los departamentos (spec `identity/006`) y consultar el registro de auditoría (spec `identity/008`), pero solo por la API: en el cliente web no tiene ninguna pantalla propia y su navegación es la del resto del personal. Esta spec le da tres pantallas para hacerlo desde la aplicación.

Sustituye el punto "Administración" que la spec `frontend/001` dejaba fuera de alcance, salvo la gestión de usuarios del personal, que sigue fuera.

## Alcance

- Incluye, en `frontend/src/features/identity/admin/`:
  - **Inicio de administración** (`/admin`): accesos a las tres pantallas.
  - **Departamentos** (`/admin/departments`): lista con los inactivos, crear, renombrar, dar de baja y reactivar.
  - **Categorías** (`/admin/categories`): lista con las inactivas y su departamento, crear, cambiar el nombre o el departamento, dar de baja y reactivar.
  - **Auditoría** (`/admin/audit-logs`): las entradas de la más reciente a la más antigua, con "Cargar más" por cursor y filtros por tipo de recurso, id del recurso y fechas.
  - Las cuatro rutas, solo para `ADMIN`, en `app/access.ts` y `app/routes.tsx`, y la entrada "Administración" en la navegación del `ADMIN`.
- Fuera de alcance:
  - Cambios en el backend: se usa la API que ya existe.
  - Gestionar usuarios del personal (crear operadores y técnicos, cambiar roles): no hay API.
  - Mostrar el nombre de quien hizo cada acción de la auditoría: la API solo da su id y no hay forma de consultar el nombre de otro usuario.
  - Borrar de verdad o reordenar a mano: la API solo tiene baja lógica y ordena por nombre.

## Criterios de aceptación

Cada criterio se convierte en al menos un test (Vitest + Testing Library, con la API simulada con MSW), salvo el 12, que es manual.

### Acceso

1. Dado un `ADMIN`, cuando entra, entonces su navegación muestra "Administración", que lleva a `/admin`. Desde ahí llega a "Departamentos", "Categorías" y "Auditoría".
2. Dado un `CITIZEN`, `OPERATOR` o `TECHNICIAN`, cuando abre cualquier ruta `/admin…`, entonces no la ve: el guardia de rutas lo lleva a su inicio, como con cualquier ruta que no puede abrir (spec `frontend/001`). Su navegación no muestra "Administración".

### Departamentos

3. Dado un `ADMIN` en `/admin/departments`, cuando carga, entonces ve todos los departamentos por nombre (`GET /api/v1/departments?includeInactive=true`), cada uno con "Activo" o "Inactivo" en texto.
4. Dado un nombre nuevo, cuando lo crea, entonces aparece en la lista y sale un aviso de éxito. Con un nombre que ya existe, ve "Ya hay un departamento con ese nombre." (409 `DEPARTMENT_NAME_TAKEN`) junto al campo, y el formulario conserva lo escrito.
5. Dado un departamento, cuando lo renombra, entonces la lista muestra el nombre nuevo. Los errores son los del criterio 4.
6. Dado un departamento activo, cuando pulsa "Dar de baja" y lo confirma, entonces pasa a "Inactivo". Si tiene categorías activas, ve "No se puede dar de baja: tiene categorías activas. Muévelas a otro departamento o dalas de baja antes." (409 `DEPARTMENT_IN_USE`) y no cambia. Un departamento inactivo tiene "Reactivar", sin confirmación.

### Categorías

7. Dado un `ADMIN` en `/admin/categories`, cuando carga, entonces ve todas las categorías por nombre (`GET /api/v1/categories?includeInactive=true`), cada una con el nombre de su departamento y "Activa" o "Inactiva".
8. Dado un nombre nuevo y un departamento activo elegido de un desplegable, cuando crea la categoría, entonces aparece en la lista. El desplegable solo ofrece departamentos activos. Con un nombre repetido, ve "Ya hay una categoría con ese nombre." (409 `CATEGORY_NAME_TAKEN`); con un departamento que ya no está activo, "Elige un departamento activo." (422 `INVALID_DEPARTMENT`).
9. Dada una categoría, cuando cambia su nombre o su departamento, entonces la lista lo refleja. Dar de baja (con confirmación) y reactivar funcionan como en los departamentos.

### Auditoría

10. Dado un `ADMIN` en `/admin/audit-logs`, cuando carga, entonces ve las 20 entradas más recientes (`GET /api/v1/audit-logs?pageSize=20`), cada una con:
    - la acción en texto ("Categoría creada", "Incidencia validada"…, con el código tal cual si no se conoce);
    - el recurso ("Categoría 3", "Incidencia 120"), con enlace al detalle si es una incidencia;
    - quién la hizo ("Usuario 5", "Tú" si es el propio administrador, o "Sistema" si el actor es nulo, como el cierre automático);
    - el detalle, si lo hay, y la fecha relativa con la fecha exacta al lado.

    "Cargar más" pide la página siguiente con `pageToken`, y desaparece cuando no hay más.
11. Dados los filtros tipo de recurso (Incidencia, Categoría o Departamento), id del recurso y fechas "desde" y "hasta" (días completos en la hora de España), cuando los aplica, entonces la lista se vuelve a pedir desde el principio con `resourceType`, `resourceId`, `from` (inicio del día "desde") y `to` (inicio del día siguiente a "hasta"). El id solo se puede escribir con un tipo elegido, y un "desde" posterior al "hasta" se avisa sin llamar a la API. Sin resultados, ve "No hay entradas con estos filtros."

### Comunes

12. **Manual:** las tres pantallas se usan en un móvil de 360 px sin desplazamiento horizontal, con botones de al menos 48 px y textos de la guía visual.
13. Dados los errores de carga (sin conexión, 401, 500), cuando ocurren, entonces cada pantalla muestra el mensaje común de `messageForError` con "Reintentar", sin datos a medias. Un 401 cierra la sesión como en el resto de la aplicación.

## Contrato (ADR-0008)

Solo se usan endpoints que ya existen (specs `identity/006` y `identity/008`), todos con el token del `ADMIN`:

| Método | Ruta | Uso |
|---|---|---|
| GET | `/api/v1/departments?includeInactive=true` | Lista de departamentos |
| POST | `/api/v1/departments` | Crear (`{ name }`) |
| PATCH | `/api/v1/departments/{id}` | Renombrar (`{ name }`) |
| POST | `/api/v1/departments/{id}:deactivate` / `:activate` | Dar de baja / reactivar |
| GET | `/api/v1/categories?includeInactive=true` | Lista de categorías |
| POST | `/api/v1/categories` | Crear (`{ name, departmentId }`) |
| PATCH | `/api/v1/categories/{id}` | Cambiar nombre o departamento |
| POST | `/api/v1/categories/{id}:deactivate` / `:activate` | Dar de baja / reactivar |
| GET | `/api/v1/audit-logs` | `resourceType`, `resourceId`, `from`, `to`, `pageSize`, `pageToken` |

Los tipos salen de `src/api/generated/` (ADR-0012), sin escribir tipos a mano.

## Eventos (ADR-0004)

Ninguno nuevo. Cada cambio de catálogo ya publica su `AuditableAction` en el backend (spec `identity/008`), así que aparece en la pantalla de auditoría.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **Navegación común (`app/BottomNav.tsx`, P1):** el `ADMIN` tiene su propia lista de entradas: Bandeja, Administración, Avisos y Perfil. "Mapa" no se le muestra porque todavía no existe (RF08). La PR #159 de Juanjo también cambia `BottomNav.tsx`: la que entre después resuelve el conflicto conservando las dos cosas.
- **Resto de bloques:** ninguno. Las acciones de la auditoría de `lifecycle` y `urbancontext` solo se traducen a texto.

## Supuestos

- `[CONFIRMADO]` La API de catálogos y de auditoría está implantada y solo la usa el `ADMIN` (specs `identity/005`, `006` y `008`).
- `[CONFIRMADO]` Las acciones conocidas de la auditoría son las de los catálogos (`CATEGORY_*` y `DEPARTMENT_*`), las de `lifecycle` (`INCIDENT_VALIDATED`, `INCIDENT_REJECTED`, `INCIDENT_INFO_REQUESTED`, `INCIDENT_ASSIGNED`, `INCIDENT_STARTED`, `INCIDENT_RESOLVED`, `INCIDENT_CLOSED`, `INCIDENT_REOPENED` e `INCIDENT_PRIORITY_CHANGED`) y la de `urbancontext` (`URBAN_CONTEXT_ASSET_SELECTED`). Una acción desconocida se muestra con su código.
- `[INFERIDO]` No hay maquetas del administrador en la guía visual: se usan los componentes y estilos que ya existen (`Card`, `Button`, `TextField`, `SelectField`, `Alert`).
- `[INFERIDO]` "Dar de baja" pide confirmación porque deja de ofrecer el elemento a todo el mundo; "Reactivar" no, porque es fácil de deshacer.

## Preguntas abiertas

1. **Navegación:** ¿el `ADMIN` tiene "Administración" en el menú, en lugar de "Mapa" (propuesta), o basta con un acceso desde su Perfil, que no choca con la PR #159?
2. **Filtro por quién lo hizo:** ¿lo dejamos fuera, como propone la spec? La API lo admite (`actorId`), pero sin nombres solo se podría filtrar por un número.
3. **Calendario:** ¿esto entra en la entrega de mañana, o va a la siguiente? Son tres pantallas con sus tests: si entra mañana, el resto de PRs abiertas tienen prioridad para revisar y fusionar.
