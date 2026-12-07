---
estado: borrador        # borrador | aprobada | implementada
modulo: identity
rf: [RF02, RF18]
autor: Ignacio
fecha: 2026-12-07
---

# 013 · Rol AUDITOR, de solo lectura de la auditoría

Issue: #207 · ADR: [0021](../../../architecture/adrs/0021-rol-auditor-de-solo-lectura.md) (propuesto) · Diseño: [DD-003](../../../design-docs/DD-003-servicio-auditoria.md) (RF02, 7.5) · Frontend: spec [`frontend/019`](../../frontend/019-acceso-del-auditor/spec.md), en la misma PR · Depende de: spec [`identity/012`](../012-cuentas-de-personal/spec.md) (#306)

## Objetivo

Que exista una persona que pueda consultar la auditoría sin ser administradora (RF02, F5 del DD-003). Hoy solo el `ADMIN` lee `GET /api/v1/audit-logs`, y darle a alguien ese rol para que audite le da también incidencias, catálogo y cuentas.

Esta spec añade el rol `AUDITOR` a `identity` y al token, le abre la consulta de la auditoría que ya existe y deja que el `ADMIN` cree cuentas de auditor. Es la parte de `identity` que el DD-003 pide antes del servicio de auditoría (paso 1 de su sección 9), y el D6 del reparto.

## Alcance

- Incluye:
  - `AUDITOR` en `identity.Role`, en la base de datos y en el token (claim `roles`), como cualquier otro rol.
  - `GET /api/v1/audit-logs` para `AUDITOR` y `ADMIN`. El resto de roles sigue recibiendo 403.
  - El alta de personal de la spec `identity/012` admite `AUDITOR`, y el listado del personal lo lista y lo filtra.
  - Un auditor de ejemplo en el perfil `dev`: `auditor@urbanpulse.dev`, con la contraseña de siempre.
- Fuera de alcance:
  - El servicio de auditoría, su panel y sus rutas `/audit/api/v1/...` (DD-003, etapa 4, #206).
  - El nombre de cada usuario en `UserDirectory` y los estados como campos de `AuditableAction` (DD-003, sección 5): entran con el servicio de auditoría.
  - Que el auditor lea el detalle de las incidencias: el registro le enseña la referencia sin enlace (spec `frontend/019`).
  - Negar al `AUDITOR` las operaciones de `incidents` que hoy solo exigen sesión (crear una incidencia, y comentar o adjuntar en las propias). Es del módulo de Fernando: se apunta como deuda D-I6 y se le propone (ver "Impacto en otros módulos").
  - Cambiar el rol de una cuenta que ya existe.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**Rol y token**

1. Dado un usuario con rol `AUDITOR`, cuando inicia sesión, entonces el token lleva `roles: ["AUDITOR"]`, `CurrentUserService.currentUserRoles()` devuelve `{AUDITOR}` y `GET /api/v1/users/me` devuelve `role: "AUDITOR"`. *Integración.*
2. Dado el esquema de la base de datos, cuando se guarda un usuario con rol `AUDITOR`, entonces se acepta, y el `CHECK` de `users.role` sigue rechazando cualquier valor que no sea un `Role` (`DatabaseMigrationTest` comprueba que el `CHECK` contiene exactamente los valores del enum). *Integración.*

**Auditoría**

3. Dado un `AUDITOR`, cuando pide `GET /api/v1/audit-logs` (con o sin filtros y páginas), entonces responde 200 con las mismas entradas, filtros y paginación que el `ADMIN` (spec `identity/008`). *Integración y web.*
4. Dado un `CITIZEN`, un `OPERATOR` o un `TECHNICIAN`, cuando pide `GET /api/v1/audit-logs`, entonces responde 403 `FORBIDDEN`; sin token, 401. *Web.*
5. Dado que el registro solo admite añadir filas (spec `identity/008`), entonces no hay ninguna ruta de la API que permita al `AUDITOR` modificar o borrar entradas: la auditoría solo tiene la ruta de lectura. *Revisión del contrato OpenAPI.*

**Sin herencia de permisos** (spec `identity/005`)

6. Dado un `AUDITOR`, cuando llama a una ruta de administración (catálogo: crear, editar o dar de baja categorías y departamentos; técnicos y sus departamentos; alta y listado del personal), entonces responde 403 `FORBIDDEN`, y no cambia nada. *Web, una por cada servicio de administración.*
7. Dado un `AUDITOR`, cuando llama a una acción de personal de otro módulo protegida con `requireAnyRole` (por ejemplo `:validate`, `:assign`, `:set-priority`, la bandeja del personal o el mapa), entonces responde 403 `FORBIDDEN`, porque ningún conjunto de roles de esos módulos incluye `AUDITOR`. *Una prueba por módulo con el rol simulado, sin cambiar su código.*

**Cuentas de auditor** (amplía la spec `identity/012`)

8. Dado un `ADMIN`, cuando envía `POST /api/v1/users` con rol `AUDITOR`, nombre, correo y contraseña inicial, entonces responde 201 con la cuenta (`StaffUserResponse`, `role: "AUDITOR"`, `departments` vacío) y `Location`, y se audita como `USER_CREATED` con el rol en el detalle. La persona entra con esa contraseña como `AUDITOR`. *Integración.*
9. Dado un alta de `AUDITOR` con departamentos, entonces responde 422 `USER_NOT_TECHNICIAN` y no crea nada, como un `OPERATOR` (spec `identity/012`, criterio 8). *Integración.*
10. Dado un `ADMIN`, cuando pide `GET /api/v1/users` sin `role`, entonces la lista incluye también a los auditores; con `role=AUDITOR`, solo a ellos. `CITIZEN` sigue dando 422 `VALIDATION_ERROR`. *Integración.*

**Datos de ejemplo**

11. Dado el perfil `dev`, cuando arranca, entonces existe `auditor@urbanpulse.dev` con rol `AUDITOR` y la contraseña `urbanpulse-dev`, y puede leer la auditoría (`DevSeedIntegrationTest`). Sin el perfil `dev`, no existe. *Integración.*

## Contrato (ADR-0008)

| Método | Ruta | Rol | Cambio |
|---|---|---|---|
| GET | `/api/v1/audit-logs` | **AUDITOR**, ADMIN | Antes solo `ADMIN`. Misma petición y respuesta |
| POST | `/api/v1/users` | ADMIN | `role` admite también `AUDITOR` |
| GET | `/api/v1/users?role` | ADMIN | `role` admite también `AUDITOR` |

```java
record CreateStaffUserRequest(..., @NotNull @Pattern(regexp = "OPERATOR|TECHNICIAN|AUDITOR") String role, ...) {}
```

- `UserResponse.role` y `StaffUserResponse.role` siguen siendo `string` en el contrato: no cambia su tipo, solo los valores posibles.
- `docs/api/openapi.json` cambia en las descripciones de esas rutas y en los valores admitidos de `role`; se regenera con `OpenApiContractTest`.

## Eventos (ADR-0004)

- Publica: nada nuevo. El alta de un auditor publica el mismo `AuditableAction` `USER_CREATED` que el resto del personal.
- Consume: nada.

## Datos (ADR-0005)

- Migración nueva `V<yyyyMMddHHmm>__identity_allow_auditor_role.sql`: sustituye el `CHECK` `users_role_check` por otro con `AUDITOR`. `users.role` ya es `varchar(20)`, así que la columna no cambia.
- Datos de ejemplo del perfil `dev` (`db/seed/afterMigrate.sql`): `auditor@urbanpulse.dev`, con `on conflict do nothing`, como los demás.

## Impacto en otros módulos

- **Ningún cambio de código fuera de `identity`.** Los demás módulos exigen roles con listas explícitas (`requireAnyRole`, `IncidentService.STAFF`, `HistoryRoles`, `LifecycleAction`), y ninguna trata como personal "todo lo que no es `CITIZEN`" sin haber exigido antes un rol de una lista. Un `AUDITOR` recibe 403 en todas las acciones de personal (criterio 7).
- **`incidents` (Fernando), deuda D-I6:** crear una incidencia, y comentar o adjuntar en las propias, solo exigen sesión, así que un `AUDITOR` podría hacerlo por la API (en la aplicación no ve esas acciones, spec `frontend/019`). Se le propone que esas operaciones exijan el rol que corresponda, en una spec suya. Hasta entonces queda como deuda en `docs/specs/identity/deuda-tecnica.md`.
- **ADR-0021 (José):** esta spec implanta su decisión. El ADR sigue en `proposed` hasta que tenga dos aprobaciones.
- **Documentación:** `docs/development.md` (usuarios de ejemplo) y la regla de roles de `AGENTS.md` (cinco roles).

## Supuestos

- `[CONFIRMADO]` El rol, sin herencia y solo de lectura, es el del ADR-0021 y el DD-003 (7.5).
- `[CONFIRMADO]` Las cuentas de auditor las crea el `ADMIN` con el alta de personal de la spec `identity/012` (decisión de Nacho, 2026-12-07). Esta spec no se integra antes que #306.
- `[CONFIRMADO]` El auditor no lee el detalle de las incidencias: el registro le muestra la referencia sin enlace (decisión de Nacho, 2026-12-07).
- `[CONFIRMADO]` La escritura en `incidents` que hoy solo exige sesión queda como deuda y se le propone a Fernando (decisión de Nacho, 2026-12-07).
- `[INFERIDO]` Un `AUDITOR` no tiene departamentos: se le aplica la misma regla que al `OPERATOR` (`USER_NOT_TECHNICIAN`).
- `[INFERIDO]` Un token con `AUDITOR` en una versión anterior del backend daría 401 (rol desconocido): no es un problema, porque no hay versiones desplegadas a la vez.

## Preguntas abiertas

Ninguna.
