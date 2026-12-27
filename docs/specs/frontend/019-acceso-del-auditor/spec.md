---
estado: implementada    # borrador | aprobada | implementada
modulo: frontend
rf: [RF02, RF18]
autor: Ignacio
fecha: 2026-12-07
---

# 019 · Acceso del auditor y avisos de acceso en la aplicación

Issue: #207 · Backend: spec [`identity/013`](../../identity/013-rol-auditor/spec.md), en la misma PR · Diseño: [vistas aprobadas](../../../frontend/segunda-iteracion/vistas-aprobadas/README.md) ("Personal · Sesión caducada" y "Personal · Acceso denegado", #201) · Depende de: spec [`frontend/017`](../017-cuentas-de-personal/spec.md) (#306)

## Objetivo

Que el auditor entre a su área de solo lectura, el registro de auditoría, y no vea nada más. Y, para todos los roles, distinguir lo que las vistas aprobadas separan:
- **sesión caducada:** volver a entrar y seguir en la misma consulta, con sus filtros;
- **acceso denegado:** un aviso con "Ir a mi área", sin cerrar la sesión.

Hoy el auditor no puede ni entrar: su inicio sería `/inbox`, que no puede ver, y la guarda le devolvería a su inicio en bucle. Y una ruta no permitida redirige en silencio, sin decir por qué.

## Alcance

- Incluye:
  - `AUDITOR` en el tipo `Role`, sus textos, sus rutas, su inicio y su cabecera.
  - El registro de auditoría en una ruta propia, `/audit-logs`, compartida por `AUDITOR` y `ADMIN`, con los filtros en la URL. `/admin/audit-logs` lleva a la nueva.
  - El aviso de acceso denegado en lugar de la redirección silenciosa, para todos los roles.
  - El rol `AUDITOR` en el alta y el listado de "Cuentas de personal" (spec `frontend/017`).
- Fuera de alcance:
  - El panel de análisis de la auditoría (#206, DD-003): esta spec solo da acceso a la consulta que ya existe.
  - El detalle de las incidencias para el auditor: ve la referencia sin enlace.
  - Cambiar cómo se cierra la sesión por un 401 o el texto de sesión caducada de la spec `frontend/001`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library, con la API simulada con MSW).

**Inicio y cabecera del auditor**

1. Dado un `AUDITOR` que inicia sesión (sin una ruta pedida), entonces llega a `/audit-logs`, con el título "Auditoría" y la etiqueta "Solo lectura". "/" y una ruta que no existe también le llevan ahí.
2. Dado un `AUDITOR` con sesión, entonces la cabecera le ofrece "Auditoría" y sus accesos de cuenta (avisos y perfil), y no ofrece "Nueva", "Bandeja", "Mapa" ni "Administración". El perfil muestra el rol "Auditor".
3. Dado un `AUDITOR`, cuando abre una entrada del registro sobre una incidencia, entonces ve su referencia como texto, sin enlace al detalle. El `ADMIN` conserva el enlace.

**Ruta compartida del registro**

4. Dado un `ADMIN`, cuando abre la auditoría desde "Administración", entonces llega a `/audit-logs`, con el mismo comportamiento que hoy (spec `frontend/008`), y el botón atrás vuelve a "Administración". `/admin/audit-logs` (enlaces anteriores) lleva a `/audit-logs`, conservando la consulta.
5. Dado el registro con filtros aplicados (tipo de recurso, recurso, persona y fechas), entonces los filtros están en la URL: al recargar, o al copiar la dirección en otra pestaña, se ve la misma consulta. Al cambiar un filtro y aplicarlo, la URL cambia sin añadir una entrada por cada tecla.

**Sesión caducada** (vistas aprobadas)

6. Dado un `AUDITOR` en `/audit-logs` con filtros, cuando una petición responde 401, entonces va a "Entrar" con el aviso de sesión caducada; al volver a entrar, regresa a `/audit-logs` con los mismos filtros y la misma consulta. Lo mismo para cualquier rol en una ruta suya (por ejemplo, el `OPERATOR` en la bandeja con filtros).
7. Dado que al volver a entrar lo hace otra cuenta, sin permiso para esa ruta, entonces llega al inicio de su rol, no al aviso de acceso denegado (no se le enseña lo que pedía otra persona).

**Acceso denegado** (vistas aprobadas, todos los roles)

8. Dado un usuario con sesión, cuando abre una ruta que existe pero su rol no puede ver (por ejemplo, un `AUDITOR` en `/admin/staff`, o un `CITIZEN` en `/inbox`), entonces ve, dentro de la aplicación y con su cabecera, el aviso "Acceso denegado" con un texto que no revela datos de esa ruta y el botón "Ir a mi área", que le lleva al inicio de su rol. La sesión sigue abierta.
9. Dado el aviso de acceso denegado, entonces se anuncia en una región `aria-live`, el foco va a su título y el botón mide al menos 48 px (guía visual). La URL sigue siendo la pedida.
10. Dado un 403 `FORBIDDEN` de la API en una pantalla que el rol sí puede abrir, entonces se sigue mostrando como hoy (`messageForError`), sin cerrar la sesión.

**Cuentas de personal** (amplía la spec `frontend/017`)

11. Dado el `ADMIN` en "Cuentas de personal", cuando elige el rol "Auditor" en el alta, entonces no aparecen los departamentos y la cuenta se crea con `role: "AUDITOR"`. La lista del personal muestra el rol "Auditor" en texto.

**Rutas por rol**

12. Dado la tabla de rutas, entonces `AUDITOR` solo puede abrir `/audit-logs`, `/notifications` y `/profile`. `/incidents/new` e `/incidents/:id` dejan de estar abiertas a todos los roles y pasan a `CITIZEN` y al personal operativo (`OPERATOR`, `TECHNICIAN` y `ADMIN`), con el mismo comportamiento para ellos. El test de navegación que recorre todas las rutas con su primer rol sigue cubriendo cada una.
   > **Nota (2026-12-12):** [`incidents/017`](../../incidents/017-alta-auditada-y-medida/spec.md) deja el alta solo al ciudadano: `/incidents/new` pasa a `CITIZEN` y el personal ya no ve «Nueva». Afecta a este criterio. Lo de aquí es la decisión original.
   >
   > **Nota (2026-12-27):** la spec [`frontend/021`](../021-panel-de-auditoria/spec.md) da al auditor una pantalla más, `/audit-panel`, con su acceso "Panel" en la cabecera. Afecta a este criterio y al 2. Además, las entradas de `/audit-logs` con UUID ganan el botón "Ver su historia".

**General**

13. `npm run lint`, `npm run build` y `npm test` en verde. Los tipos de rol siguen siendo exhaustivos (`Record<Role, …>`): un rol nuevo sin texto o sin cabecera no compila.

## Contrato (ADR-0008)

No hay endpoints nuevos. Usa `GET /api/v1/audit-logs` (ahora también para `AUDITOR`) y `POST`/`GET /api/v1/users` con el rol `AUDITOR` (spec `identity/013`). El rol llega como `string` en `GET /api/v1/users/me`: el tipo `Role` sigue declarado a mano en `src/lib/labels.ts`, porque en el contrato no es un enum.

## Rutas (spec `frontend/001`, tabla "Rutas")

| Ruta | Pantalla | Roles | Dueño |
|---|---|---|---|
| `/audit-logs` | Auditoría (registro, solo lectura) | `AUDITOR`, `ADMIN` | P1 |
| `/admin/audit-logs` | Lleva a `/audit-logs` | `ADMIN` | P1 |
| `/incidents/new`, `/incidents/:id` | Sin cambios | `CITIZEN`, `OPERATOR`, `TECHNICIAN`, `ADMIN` (antes, todos) | P2, P5 y P3 |
| `/notifications`, `/profile` | Sin cambios | todos, también `AUDITOR` | P3, P1 |

> **Nota (2026-12-12):** [`incidents/017`](../../incidents/017-alta-auditada-y-medida/spec.md) deja el alta solo al ciudadano: `/incidents/new` pasa a `CITIZEN` y el personal ya no ve «Nueva». Afecta a la fila de `/incidents/new`. Lo de aquí es la decisión original.

Inicio del rol (`homeOf`): `CITIZEN` → `/incidents`; `ADMIN` → `/admin`; `AUDITOR` → `/audit-logs`; `OPERATOR` y `TECHNICIAN` → `/inbox`. El caso por defecto deja de existir: cada rol tiene su inicio explícito.

## Datos

Sin almacenamiento nuevo. Los filtros del registro van en la URL; la sesión sigue en `sessionStorage` (spec `frontend/001`).

## Impacto en otros módulos

- **Rutas de otros dueños (`/incidents/new`, `/incidents/:id`):** solo cambian sus roles en `access.ts`, que es de P1, para cerrarlas al `AUDITOR`. Su pantalla no cambia. Se avisa en la PR a Fernando, Juanjo y José.
- **Tests que comprueban la redirección silenciosa de una ruta no permitida:** pasan a comprobar el aviso. Además de los de P1 (`navigation.test.tsx`), hay cuatro casos de otros dueños: tres en `MyIncidentsPage.test.tsx` (P2, Fernando: el personal que abre `/incidents`) y uno en `InboxPage.test.tsx` (P4, Javi: el ciudadano que abre `/inbox`). Conservan todas sus comprobaciones (no se consulta el listado ni los duplicados) y, donde iban al inicio, llegan con "Ir a mi área". Al integrar la #302 se sumaron los tres casos de `/admin/priority-suggestions` de `navigation.test.tsx` (spec `lifecycle/012`, criterio 28, de José), adaptados igual, y al integrar la #304 el caso del técnico en `/map` (spec `frontend/018`, criterio 14, de Javi). Se les pide revisión en la PR.
- **Specs `frontend/001` y `frontend/008`:** se actualizan sus criterios de ruta no permitida y la tabla de rutas.

## Supuestos

- `[CONFIRMADO]` El aviso de acceso denegado vale para todos los roles (decisión de Nacho, 2026-12-07).
- `[CONFIRMADO]` El auditor no tiene enlace al detalle de la incidencia (decisión de Nacho, 2026-12-07).
- `[INFERIDO]` El registro va en `/audit-logs`, fuera de `/admin`, para no abrir el área de administración al auditor (alternativas de la issue #207). El `ADMIN` lo sigue abriendo desde "Administración".
- `[INFERIDO]` El área del auditor es directamente el registro, sin una portada intermedia: hoy solo tiene esa consulta. La portada "Mi área de auditoría" de las vistas aprobadas tiene sentido cuando llegue el panel (#206).
- `[INFERIDO]` El auditor conserva "Avisos" y "Perfil" como el resto de roles, aunque hoy no recibe avisos.
- `[INFERIDO]` La vuelta a la ruta tras la sesión caducada ya funciona (`RequireSession` guarda la ruta con su query y `AnonymousOnly` vuelve a ella si el rol puede verla). Lo nuevo es que el registro tenga sus filtros en la URL.

## Preguntas abiertas

Ninguna.
