---
estado: implementada        # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF02, RF11]        # pendiente de la v1 V1-04 (deuda D-L5 de lifecycle)
autor: Ignacio
fecha: 2026-12-03
---

# 011 · Departamentos de cada técnico

Issue: #235

## Objetivo

Hoy un técnico no pertenece a ningún departamento: `User` solo tiene un rol (spec `identity/003`). Por eso cualquier `TECHNICIAN` puede aceptar cualquier incidencia asignada (deuda D-L5 de `lifecycle`), el mapa no admite técnicos (D-S2 de `search`) y el acceso del personal por asignación (#192) no se puede calcular.

Esta spec relaciona técnicos y departamentos en `identity` y lo expone de dos formas:
- a los demás módulos, con una fachada pública que dice a qué departamentos pertenece un técnico y qué técnicos tiene un departamento;
- al propio técnico, en su perfil (`GET /api/v1/users/me`).

Es la parte de `identity` del pendiente V1-04. La usan la #225 de José (cola y avisos por departamento), la #192 de Fernando (acceso del personal) y el técnico en el mapa (D-S2).

## Alcance

- Incluye:
  - Tabla `user_departments`: un técnico puede pertenecer a varios departamentos, o a ninguno.
  - Dos métodos nuevos en la fachada pública `identity.UserDirectory`: `departmentIdsOf(userId)` y `technicianIdsIn(departmentId)`.
  - Dos endpoints para el `ADMIN`: listar los técnicos con sus departamentos y fijar los departamentos de uno, con su auditoría.
  - El campo `departments` en `GET /api/v1/users/me`.
  - Los técnicos de ejemplo del perfil `dev` con departamentos.
- Fuera de alcance:
  - Aplicar el alcance por departamento: aceptar trabajo y avisos (#225, `lifecycle`), acceso a incidencias (#192, `incidents`), bandeja y mapa (`search`). Cada uno en su spec.
  - Crear cuentas de personal: es la #210. Esta spec solo da departamentos a técnicos que ya existen.
  - Las pantallas (los departamentos en el perfil y la gestión de técnicos en administración): van en la spec `frontend/016`, en la misma PR.
  - Equipos o cuadrillas dentro de un departamento (D-L4): siguen fuera.
  - Departamentos en el token JWT: no se guardan ahí (ver Supuestos).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**Fachada para otros módulos**

1. Dado un técnico que pertenece a dos departamentos activos, cuando otro módulo llama a `departmentIdsOf(id)`, entonces devuelve los ids de los dos.
2. Dado un técnico sin departamentos, un usuario que no es técnico, un id que no existe o `null`, cuando se llama a `departmentIdsOf`, entonces devuelve un conjunto vacío y no lanza nada.
3. Dado un técnico que pertenece a un departamento dado de baja (inactivo), cuando se llama a `departmentIdsOf`, entonces ese departamento no aparece (Q-3).
4. Dado un departamento activo con tres técnicos, cuando se llama a `technicianIdsIn(departmentId)`, entonces devuelve los ids de los tres. Con un departamento sin técnicos, inactivo, inexistente o `null`, devuelve un conjunto vacío.
5. Dado que se llama fuera de una petición HTTP (por ejemplo, desde un listener asíncrono), cuando se llama a cualquiera de los dos métodos, entonces funciona igual: no lee el usuario actual ni exige ningún rol, como `emailOf` (spec `identity/009`).
6. Dado que la base de datos falla, cuando se llama a cualquiera de los dos métodos, entonces la excepción se propaga. Nunca devuelve un conjunto vacío ni "todos" por un error, para que ningún consumidor confunda un fallo con "sin departamentos" (lo que piden la spec `incidents/011` y el DD-006).

**Gestión por el administrador**

7. Dado un `ADMIN` y un técnico, cuando fija sus departamentos con `PUT /api/v1/users/{id}/departments` y una lista de departamentos activos, entonces responde 200 con la lista guardada, y desde ese momento `departmentIdsOf` devuelve exactamente esos. La lista sustituye a la anterior; una lista vacía le quita todos.
8. Dado ese cambio, cuando se guarda, entonces se publica `AuditableAction` `USER_DEPARTMENTS_CHANGED` sobre el usuario, con los departamentos antes y después en el detalle (spec `identity/008`). Si la lista es la misma que ya tenía, responde 200 y no se audita nada.
9. Dado un usuario que no es `TECHNICIAN`, cuando el `ADMIN` intenta fijarle departamentos, entonces responde 422 `USER_NOT_TECHNICIAN` y no cambia nada.
10. Dado un departamento inexistente o inactivo en la lista, cuando el `ADMIN` la envía, entonces responde 422 `INVALID_DEPARTMENT` (el mismo código que al crear una categoría, spec `identity/006`) y no cambia nada. Un id repetido cuenta una sola vez.
11. Dado un usuario que no existe, cuando el `ADMIN` envía la petición, entonces responde 404 `USER_NOT_FOUND`.
12. Dado que no hay token, cuando se llama al endpoint de gestión, entonces responde 401; con un token que no es de `ADMIN`, 403 `FORBIDDEN`.
17. Dado un `ADMIN` y un técnico, cuando pide `GET /api/v1/users/{id}/departments`, entonces recibe sus departamentos activos en ese momento, con la misma forma que la respuesta del `PUT` y ordenados por nombre. La pantalla los pide al abrir el formulario, para no partir de una fila antigua (revisión de la PR #280). Los errores son los del criterio 9 (422 `USER_NOT_TECHNICIAN`), el 11 (404 `USER_NOT_FOUND`) y el 12 (401 y 403 `FORBIDDEN`).

13. Dado un `ADMIN`, cuando pide `GET /api/v1/users?role=TECHNICIAN`, entonces recibe los técnicos (id, nombre, correo y departamentos activos), los más recientes primero, paginados por cursor (`pageSize` de 1 a 100, por defecto 20, y `pageToken`, ADR-0008). Con otro valor de `role`, o sin él, responde 422 `VALIDATION_ERROR`: por ahora solo se listan técnicos, y la #210 ampliará la lista al resto del personal. Sin token, 401; con un token que no es de `ADMIN`, 403 `FORBIDDEN`.

    > Actualizado por la spec `identity/012` (criterios 10 y 11): `role` es opcional y admite `OPERATOR`, `TECHNICIAN` y `ADMIN`, y cada cuenta trae su rol (`StaffUserResponse`). Con `role=TECHNICIAN` el listado sigue igual.

**Perfil**

14. Dado un técnico con departamentos, cuando pide `GET /api/v1/users/me`, entonces la respuesta trae `departments` con el id y el nombre de cada departamento activo, ordenados por nombre. A los demás roles, y a un técnico sin departamentos, `departments` les llega como lista vacía.

**Datos de ejemplo**

15. Dado el perfil `dev`, cuando arranca la aplicación, entonces cada técnico de ejemplo (`tecnico@` y `tecnico2@` a `tecnico9@`) pertenece a uno o dos departamentos, de modo que cada uno de los seis departamentos tiene al menos un técnico. Hay al menos un técnico con dos departamentos. Volver a arrancar no duplica nada.

**General**

16. Después del cambio, `ModularityTests`, `OpenApiContractTest` (con la instantánea regenerada) y `./mvnw -B verify` pasan enteros.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/users/{id}/departments` | ADMIN | — | 200 `UserDepartmentsResponse` | 401, 403 `FORBIDDEN`, 404 `USER_NOT_FOUND`, 422 `USER_NOT_TECHNICIAN` |
| PUT | `/api/v1/users/{id}/departments` | ADMIN | `UserDepartmentsRequest` | 200 `UserDepartmentsResponse` | 401, 403 `FORBIDDEN`, 404 `USER_NOT_FOUND`, 422 `USER_NOT_TECHNICIAN`, 422 `INVALID_DEPARTMENT`, 422 `VALIDATION_ERROR` |
| GET | `/api/v1/users?role=TECHNICIAN&pageSize&pageToken` | ADMIN | — | 200 `CursorPage<TechnicianResponse>` | 401, 403 `FORBIDDEN`, 400 `INVALID_PAGE_TOKEN`, 422 `VALIDATION_ERROR` |
| GET | `/api/v1/users/me` | cualquier usuario con token | — | 200 `UserResponse` (gana `departments`) | 401 |

`PUT` porque la petición sustituye el conjunto entero, y repetirla da el mismo resultado.

```java
// identity/web
record UserDepartmentsRequest(@NotNull @Size(max = 20) List<@NotNull @Positive Long> departmentIds) {}
record UserDepartmentsResponse(Long userId, List<DepartmentSummary> departments) {}
record DepartmentSummary(Long id, String name) {}
record TechnicianResponse(Long id, String fullName, String email, List<DepartmentSummary> departments) {}
record UserResponse(Long id, String email, String fullName, String role, Instant createdAt,
                    List<DepartmentSummary> departments) {}
```

Fachada pública, en el paquete raíz (amplía la de la spec `identity/009`):

```java
public interface UserDirectory {

    /** El correo del usuario, normalizado. Vacío si no existe o el id es null (spec identity/009). */
    Optional<String> emailOf(Long userId);

    /**
     * Los ids de los departamentos activos a los que pertenece el técnico. Vacío si no tiene ninguno,
     * no es técnico, no existe o el id es null. Si la consulta falla, lanza la excepción: nunca devuelve
     * vacío por un error.
     */
    Set<Long> departmentIdsOf(Long userId);

    /** Los ids de los técnicos que pertenecen al departamento, si está activo. Vacío en cualquier otro caso. */
    Set<Long> technicianIdsIn(Long departmentId);
}
```

## Eventos (ADR-0004)

- Publica: `AuditableAction` `USER_DEPARTMENTS_CHANGED`, recurso `USER`, al cambiar los departamentos de un técnico.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__identity_create_user_departments.sql`:

```sql
create table user_departments (
    user_id       bigint not null references users (id),
    department_id bigint not null references departments (id),
    primary key (user_id, department_id)
);
```

Las dos tablas son de `identity`, así que las claves ajenas están permitidas (ADR-0003). Sin índice por departamento: con tan pocas filas no aporta, y si algún día hace falta, llega con su medición (revisión de José en la PR #280). Los departamentos no se borran (baja lógica), así que no hace falta `on delete`.

Datos de ejemplo del perfil `dev`: se añaden en `db/seed/afterMigrate.sql` (spec `identity/010`), con `on conflict do nothing`.

## Impacto en otros módulos

- **lifecycle (José, #225):** con `departmentIdsOf(technicianId)` comprueba que el técnico pertenece al departamento de la asignación antes de `:start`, y con `technicianIdsIn(departmentId)` sabe a quién avisar al asignar. Resuelve D-L5 cuando la #225 lo aplique. En sus tests, simula `UserDirectory` con `@MockitoBean`.
- **incidents (Fernando, #192):** calcula el alcance del personal con `departmentIdsOf`. La dirección P2 → P1 ya está permitida. Lo que sigue abierto en su spec 011 es cómo lee la asignación vigente de `lifecycle`, no esta parte.
- **search (Javi y Juanjo):** cuando se apliquen #192 y #225, el mapa y los indicadores podrán admitir al técnico con `departmentIdsOf` (D-S2 y DD-006). P4 → P1 ya está permitida.
- **Datos de demo (`scripts/demo-data`):** hoy un técnico al azar empieza cualquier incidencia. Cuando la #225 exija el departamento, el script tendrá que elegir un técnico del departamento asignado. Puede saberlo con el nuevo `departments` de `GET /users/me`. Lo hace quien implemente la #225.
- **Carga de volumen (`scripts/volume-data`, José):** los técnicos de carga se insertan por SQL. Si algún experimento necesita técnicos con departamento, la carga tendrá que rellenar `user_departments`.
- **Nadie más:** `ModularityTests` no cambia de reglas; todos los consumidores ya pueden depender de P1.

## Supuestos

- `[CONFIRMADO]` Un técnico puede pertenecer a varios departamentos, o a ninguno (criterios del issue #235).
- `[INFERIDO]` Los departamentos no van en el token JWT. Se leen en cada petición, para que un cambio del `ADMIN` se note al momento, también en sesiones abiertas (lo que pide la spec `incidents/011`). Cuesta una consulta pequeña por petición que los necesite, sobre una clave primaria.
- `[INFERIDO]` Solo los `TECHNICIAN` tienen departamentos. Operadores y administradores ven todo (DD-006), así que no los necesitan.
- `[CONFIRMADO]` Si dos `ADMIN` guardan a la vez los departamentos del mismo técnico, gana el último: el bloqueo del técnico evita que se mezclen las dos listas, pero no hay control de versión. Queda como deuda D-I4 (decisión del 2026-12-04, revisión de la PR #280).
- `[INFERIDO]` Los endpoints van bajo `/users`. La #210 (alta de personal) ampliará el listado a operadores y administradores y reutilizará la gestión de departamentos.
- `[INFERIDO]` El listado de técnicos usa el cursor común `shared.PageCursor` (fecha de alta e id), como los demás listados.
- `[INFERIDO]` El límite de 20 departamentos por petición es holgado (hay 6) y evita peticiones sin límite.
- `[CONFIRMADO]` Q-1, Q-2 y Q-3, decididas el 2026-12-03 (ver abajo).

## Preguntas abiertas

Ninguna. Resueltas el 2026-12-03:

- **Q-1. Endpoint del `ADMIN`:** entra ya, sin esperar a la #210, para que la #225 y la #192 se puedan probar con datos reales.
- **Q-2. Pantallas:** entran en esta misma PR, en la spec `frontend/016`. Los cambios de estilo de la base del frontend (spec `frontend/012`, PR #255) ya están integrados. Para que el `ADMIN` pueda elegir al técnico hace falta el listado del criterio 13.
- **Q-3. Departamento dado de baja:** sus técnicos dejan de contar en él. La pertenencia se conserva en la tabla, pero la fachada, el listado y el perfil solo devuelven los departamentos activos. Si se reactiva, vuelve a contar sin que el `ADMIN` tenga que hacer nada.
