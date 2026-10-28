---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF11, RF07, RF03]  # da los departamentos de la asignación (RF11) y del filtro (RF07), y la gestión del catálogo de RF03
autor: Ignacio
fecha: 2026-10-28
---

# 006 · Departamentos y administración de los catálogos

Issue: #43

## Objetivo

P3 asigna cada incidencia al departamento de su categoría (RF11, issue #30), y P4 filtrará por departamento (RF07). Hoy no hay departamentos: `CatalogService.departmentOf` y `departmentExists` son solo firmas que no conocen ninguno (deuda D-I1). Además, la lista de categorías es fija, y el administrador no puede cambiarla.

Esta spec añade al módulo `identity`:

- los departamentos, con una lista inicial, y el departamento de cada categoría (lo que pidió P3 en el issue #43);
- la implementación real de `departmentOf` y `departmentExists`, que cierra la deuda D-I1;
- la consulta de departamentos;
- que el `ADMIN` cree, edite, dé de baja y reactive categorías y departamentos.

## Alcance

- Incluye:
  - La entidad `Department` y su tabla `departments`, con una lista inicial de 6 departamentos en todos los entornos.
  - El departamento de cada categoría (`Category.departmentId`), **obligatorio**. La migración asigna uno a cada una de las 8 categorías iniciales.
  - **Baja lógica** de categorías y departamentos (`active`). Una categoría o un departamento inactivo deja de salir en los listados y no se puede elegir para nada nuevo, pero lo que ya lo usa lo conserva.
  - Endpoints de consulta (públicos) y de administración (solo `ADMIN`) de los dos catálogos (ver "Contrato").
  - Los métodos de `CatalogService`, reales: `categoryExists`, `departmentOf` y `departmentExists`.
- Fuera de alcance:
  - El registro de auditoría de los cambios del administrador (RF18): issue #44.
  - Asignar las incidencias a un departamento: lo hace P3 (issue #30) con `departmentOf`.
  - Pasar la incidencia de texto libre a `categoryId` (deuda D-04 de `incidents`): lo hace P2.
  - Borrar de verdad una categoría o un departamento, y reordenar los listados a mano.
  - Que el `ADMIN` cambie el rol de un usuario o dé de alta personal.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

### Lista inicial y relación

1. Dada una base de datos recién migrada, cuando se hace `GET /api/v1/departments` sin token, entonces responde 200 con los 6 departamentos de la lista inicial (sección "Datos"), ordenados por nombre.
2. Dada una base de datos recién migrada, cuando se hace `GET /api/v1/categories`, entonces cada una de las 8 categorías iniciales trae su `departmentId`, con el reparto de la sección "Datos".

### Fachada para otros módulos

3. Dada una categoría (activa o inactiva), cuando otro módulo llama a `departmentOf(categoryId)`, entonces devuelve el id de su departamento. Con un id que no existe, o con `null`, devuelve vacío.
4. Dado un departamento activo, `departmentExists(id)` devuelve `true`. Si está inactivo, no existe o el id es `null`, devuelve `false`.
5. Dada una categoría activa, `categoryExists(id)` devuelve `true`. Si está inactiva, no existe o el id es `null`, devuelve `false`: una categoría inactiva no se puede elegir en una incidencia nueva.

### Administración (solo `ADMIN`)

6. Dado un `ADMIN`, cuando hace `POST /api/v1/departments` con un nombre nuevo, entonces responde 201 con `Location: /api/v1/departments/{id}` y el departamento activo.
7. Dado un `ADMIN`, cuando hace `POST /api/v1/categories` con un nombre nuevo y un departamento activo, entonces responde 201 con `Location: /api/v1/categories/{id}` y la categoría activa con ese departamento.
8. Dado un `ADMIN`, cuando hace `PATCH /api/v1/categories/{id}` cambiando el nombre o el departamento, o `PATCH /api/v1/departments/{id}` cambiando el nombre, entonces responde 200 con los datos nuevos. Los campos que no se envían no cambian.
9. Dado un nombre que ya existe en el mismo catálogo, aunque sea con otras mayúsculas (`"alumbrado público"`), cuando se crea o se renombra, entonces responde 409 `CATEGORY_NAME_TAKEN` o `DEPARTMENT_NAME_TAKEN`, y no cambia nada.
10. Dada una categoría con un `departmentId` que no existe o está inactivo, cuando se crea o se edita, entonces responde 422 `INVALID_DEPARTMENT`, y no cambia nada.
11. Dado un `ADMIN`, cuando hace `POST /api/v1/categories/{id}:deactivate`, entonces responde 200 con `active = false`, y la categoría deja de salir en `GET /api/v1/categories`. Con `:activate` vuelve. Hacerlo dos veces seguidas no da error.
12. Dado un departamento con alguna categoría activa, cuando el `ADMIN` hace `POST /api/v1/departments/{id}:deactivate`, entonces responde 409 `DEPARTMENT_IN_USE` y no cambia nada: primero hay que mover o dar de baja sus categorías. Sin categorías activas, responde 200 con `active = false`.
13. Dado un `ADMIN`, cuando hace `GET /api/v1/categories?includeInactive=true` o `GET /api/v1/departments?includeInactive=true`, entonces recibe también los inactivos, con su campo `active`. Sin ser `ADMIN`, ese parámetro responde 403.
14. Dado un `id` que no existe, cuando se consulta, edita, activa o da de baja, entonces responde 404 `CATEGORY_NOT_FOUND` o `DEPARTMENT_NOT_FOUND`.
15. Dado un usuario sin token, cuando llama a cualquier endpoint de administración, entonces responde 401. Con un rol que no es `ADMIN` (también `OPERATOR`), responde 403 `FORBIDDEN`.
16. Dado un cuerpo con el nombre vacío o de más de 100 caracteres, o una categoría sin `departmentId`, cuando se crea, entonces responde 422 `VALIDATION_ERROR`.

### General

17. Después del cambio, la deuda D-I1 está cerrada, `ModularityTests` pasa y `./mvnw -B verify` pasa entero.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/departments` | Público (`includeInactive=true`: `ADMIN`) | `includeInactive` opcional | 200 `List<DepartmentResponse>`, por nombre | 401/403 con `includeInactive` |
| GET | `/api/v1/departments/{id}` | Público | — | 200 `DepartmentResponse` (también inactivo) | 404 `DEPARTMENT_NOT_FOUND` |
| POST | `/api/v1/departments` | `ADMIN` | `CreateDepartmentRequest` | 201 `DepartmentResponse` + `Location` | 401, 403, 409 `DEPARTMENT_NAME_TAKEN`, 422 |
| PATCH | `/api/v1/departments/{id}` | `ADMIN` | `UpdateDepartmentRequest` | 200 `DepartmentResponse` | 401, 403, 404, 409, 422 |
| POST | `/api/v1/departments/{id}:deactivate` | `ADMIN` | — | 200 `DepartmentResponse` | 401, 403, 404, 409 `DEPARTMENT_IN_USE` |
| POST | `/api/v1/departments/{id}:activate` | `ADMIN` | — | 200 `DepartmentResponse` | 401, 403, 404 |
| GET | `/api/v1/categories` | Público (`includeInactive=true`: `ADMIN`) | `includeInactive` opcional | 200 `List<CategoryResponse>`, por nombre | 401/403 con `includeInactive` |
| GET | `/api/v1/categories/{id}` | Público | — | 200 `CategoryResponse` (también inactiva) | 404 `CATEGORY_NOT_FOUND` |
| POST | `/api/v1/categories` | `ADMIN` | `CreateCategoryRequest` | 201 `CategoryResponse` + `Location` | 401, 403, 409 `CATEGORY_NAME_TAKEN`, 422 `INVALID_DEPARTMENT` o `VALIDATION_ERROR` |
| PATCH | `/api/v1/categories/{id}` | `ADMIN` | `UpdateCategoryRequest` | 200 `CategoryResponse` | 401, 403, 404, 409, 422 |
| POST | `/api/v1/categories/{id}:deactivate` | `ADMIN` | — | 200 `CategoryResponse` | 401, 403, 404 |
| POST | `/api/v1/categories/{id}:activate` | `ADMIN` | — | 200 `CategoryResponse` | 401, 403, 404, 422 `INVALID_DEPARTMENT` (si su departamento está inactivo) |

```java
record DepartmentResponse(Long id, String name, boolean active) {}
record CreateDepartmentRequest(@NotBlank @Size(max = 100) String name) {}
record UpdateDepartmentRequest(@Size(min = 1, max = 100) String name) {}       // null: no cambia

record CategoryResponse(Long id, String name, Long departmentId, boolean active) {}   // gana departmentId y active
record CreateCategoryRequest(@NotBlank @Size(max = 100) String name, @NotNull Long departmentId) {}
record UpdateCategoryRequest(@Size(min = 1, max = 100) String name, Long departmentId) {}   // null: no cambia
```

- `CategoryResponse` gana dos campos. Es un cambio compatible: quien ya lo usa sigue funcionando.
- Los listados siguen sin paginar, como en la spec `identity/004`: son catálogos pequeños.
- Los nombres se guardan sin espacios alrededor, y se validan ya sin ellos: `"   "` es un nombre vacío.

```java
// identity/CatalogService.java (API pública), semántica final
boolean categoryExists(Long categoryId);          // existe y está activa
Optional<Long> departmentOf(Long categoryId);     // departamento de la categoría, activa o no
boolean departmentExists(Long departmentId);      // existe y está activo
```

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__identity_create_departments.sql`:

- **Tabla `departments`:** `id` (`bigint` identity), `name` (`varchar(100) not null`) y `active` (`boolean not null default true`). Índice único sobre `lower(name)`.
- **Tabla `categories`:**
  - gana `department_id` (`bigint not null`, con clave ajena a `departments`, porque los dos son de `identity`) y `active` (`boolean not null default true`);
  - su índice único `categories_name_key` pasa a ser sobre `lower(name)`.
- **Lista inicial y reparto:**

| Departamento | Categorías |
|---|---|
| Aguas y saneamiento | Agua y alcantarillado |
| Alumbrado público | Alumbrado público |
| Limpieza y residuos | Limpieza viaria; Residuos y contenedores |
| Movilidad | Señalización y semáforos |
| Parques y jardines | Parques y jardines |
| Vía pública | Calzada y aceras; Mobiliario urbano |

## Impacto en otros módulos

- **lifecycle (P3):** `departmentOf` y `departmentExists` son reales. Su asignación (issue #30) ya puede dejar el departamento fijo provisional y cerrar su deuda D-L2. Las incidencias sin categoría necesitan su propia regla en `lifecycle`.
- **incidents (P2):** `categoryExists` solo da `true` para categorías activas. Esta spec no toca su código.
- **search (P4):** puede listar los departamentos para su filtro (RF07) con `GET /api/v1/departments`.
- **frontend:** `CategoryResponse` trae `departmentId` y `active`. La pantalla de administración de los catálogos usaría estos endpoints.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` Departamentos, relación y administración van juntos en esta spec (decisión de Ignacio, 2026-10-28).
- `[CONFIRMADO]` La lista inicial de departamentos y el reparto van en una migración, en todos los entornos (decisión de Ignacio, 2026-10-28).
- `[CONFIRMADO]` Toda categoría tiene un departamento (decisión de Ignacio, 2026-10-28).
- `[CONFIRMADO]` La baja es lógica (`active`) y se puede reactivar (decisión de Ignacio, 2026-10-28).
- `[INFERIDO]` Los 6 departamentos y su reparto. Se revisan al aprobar esta spec.
- `[INFERIDO]` El nombre es único sin distinguir mayúsculas (`lower(name)`), pero sí acentos: no distinguirlos exigiría la extensión `unaccent` de PostgreSQL, y no compensa para catálogos que gestiona una sola persona. Así se cierra lo que la spec `identity/004` dejaba para este issue.
- `[INFERIDO]` Un departamento con categorías activas no se puede dar de baja (409). Si se pudiera, esas categorías apuntarían a un departamento inactivo y la asignación de P3 se quedaría sin destino.
- `[INFERIDO]` Las consultas son públicas, como el listado de categorías de la spec `identity/004`: son catálogos sin datos personales. Solo `includeInactive=true` pide `ADMIN`.
- `[INFERIDO]` Las acciones de dar de baja y reactivar siguen ADR-0008 (`POST .../{id}:deactivate`), y repetirlas no da error.
- `[INFERIDO]` Como el rol se exige en el servicio (spec `identity/005`), un `POST` o `PATCH` de administración con un cuerpo no válido responde 422 antes que el 401 o el 403. Es lo que ya acepta la spec `identity/005` para la v1.
- `[INFERIDO]` Esta rama sale de la del PR #67 (categorías) e incluye la del PR #89 (`requireAnyRole`). Se fusiona después de los dos.

## Preguntas abiertas

- Ninguna.
