---
estado: implementada        # borrador | aprobada | implementada
modulo: identity
rf: [RF01, RF02, RF18]  # pendiente de la v1 V1-10
autor: Ignacio
fecha: 2026-12-05
---

# 012 · Cuentas de personal

Issue: #210

## Objetivo

Hoy las cuentas de operadores y técnicos solo existen en los datos de ejemplo del perfil `dev`: el registro público siempre crea ciudadanos (spec `identity/003`). Esta spec deja que el `ADMIN` dé de alta al personal desde la API, con su rol y, si es técnico, sus departamentos (spec `identity/011`), y que vea las cuentas de personal que hay.

Las pantallas van en la spec `frontend/017`, en la misma PR.

## Alcance

- Incluye:
  - `POST /api/v1/users`: el `ADMIN` crea una cuenta de `OPERATOR` o de `TECHNICIAN` con nombre, correo, contraseña inicial y, solo para técnicos, departamentos.
  - `GET /api/v1/users`: el listado de la spec `identity/011` pasa a listar todo el personal (`OPERATOR`, `TECHNICIAN` y `ADMIN`), con el rol de cada cuenta y el filtro `role` opcional.
  - `GET /api/v1/users/{id}`: una cuenta de personal, para el `Location` del alta (ADR-0008).
  - La auditoría del alta (RF18).
- Fuera de alcance:
  - Crear cuentas de `ADMIN` o de `CITIZEN`: los administradores siguen saliendo del perfil `dev` o de la base de datos, y los ciudadanos, del registro público.
  - Cambiar el rol de una cuenta, editar sus datos o darla de baja.
  - Cambiar la contraseña, recuperarla o invitar por correo: queda como deuda D-I5.
  - El rol `AUDITOR` (#207): cuando exista, se añadirá a los roles que se pueden crear y listar.
  - Listar ciudadanos.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**Alta**

1. Dado un `ADMIN`, cuando envía `POST /api/v1/users` con nombre, correo, contraseña inicial y rol `OPERATOR`, entonces responde 201 con la cuenta creada (`StaffUserResponse`, sin la contraseña) y la cabecera `Location` a `/api/v1/users/{id}`. El correo se guarda normalizado, como en el registro.
2. Dado un `ADMIN`, cuando crea una cuenta de `TECHNICIAN` con una lista de departamentos activos, entonces la cuenta nace con esos departamentos: aparecen en la respuesta, ordenados por nombre, y `UserDirectory.departmentIdsOf` los devuelve. Con la lista vacía o sin ella, el técnico nace sin departamentos.
3. Dado una cuenta recién creada, cuando la persona inicia sesión con su correo y la contraseña inicial, entonces entra con el rol que se le dio, y `GET /api/v1/users/me` devuelve ese rol y, si es técnico, sus departamentos.
4. Dado un alta correcta, cuando se guarda, entonces se publica `AuditableAction` `USER_CREATED` sobre el usuario nuevo, con el `ADMIN` como actor y en el detalle el rol y los ids de los departamentos (spec `identity/008`). El detalle no lleva ni el correo ni la contraseña.
5. Dado un correo que ya tiene cuenta (también uno que solo difiere en mayúsculas o espacios), cuando el `ADMIN` lo envía, entonces responde 409 `EMAIL_ALREADY_REGISTERED`, el mismo código que el registro, y no crea nada.
6. Dado un nombre vacío o de más de 100 caracteres, un correo no válido, una contraseña de menos de 8 caracteres o de más de 72 bytes, un rol que no sea `OPERATOR` ni `TECHNICIAN` (también `ADMIN` y `CITIZEN`), o más de 20 departamentos o un id no positivo, cuando el `ADMIN` envía el alta, entonces responde 422 `VALIDATION_ERROR` con el campo en `errors[]` y no crea nada.
7. Dado un departamento inexistente o inactivo en la lista, cuando el `ADMIN` crea un técnico, entonces responde 422 `INVALID_DEPARTMENT` y no crea la cuenta. Un id repetido cuenta una sola vez.
8. Dado un alta de `OPERATOR` con departamentos, cuando el `ADMIN` la envía, entonces responde 422 `USER_NOT_TECHNICIAN` (spec `identity/011`) y no crea nada: solo los técnicos tienen departamentos.
9. Dado que no hay token, cuando se llama al alta, entonces responde 401; con un token que no es de `ADMIN`, 403 `FORBIDDEN`. En los dos casos no se crea nada.

**Listado y consulta**

10. Dado un `ADMIN`, cuando pide `GET /api/v1/users` sin `role`, entonces recibe todas las cuentas de personal (`OPERATOR`, `TECHNICIAN` y `ADMIN`), nunca ciudadanos, las más recientes primero y paginadas por cursor, como en la spec `identity/011`. Cada cuenta trae id, nombre, correo, rol y departamentos activos (vacíos si no es técnico).
11. Dado un `ADMIN`, cuando pide `GET /api/v1/users?role=OPERATOR`, `TECHNICIAN` o `ADMIN`, entonces recibe solo las cuentas de ese rol. Con `role=CITIZEN` u otro valor, responde 422 `VALIDATION_ERROR`. Sustituye a la regla del criterio 13 de `identity/011`, que exigía `role=TECHNICIAN`. La pantalla de técnicos (spec `frontend/016`) sigue funcionando igual.
12. Dado un `ADMIN`, cuando pide `GET /api/v1/users/{id}` de una cuenta de personal, entonces la recibe con la misma forma que en el listado. Con el id de un ciudadano o uno que no existe, responde 404 `USER_NOT_FOUND`.
13. Dado que no hay token, cuando se llama al listado o a la consulta, entonces responde 401; con un token que no es de `ADMIN`, 403 `FORBIDDEN`.

**General**

14. Después del cambio, `ModularityTests`, `OpenApiContractTest` (con la instantánea regenerada) y `./mvnw -B verify` pasan enteros.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/users` | ADMIN | `CreateStaffUserRequest` | 201 `StaffUserResponse` + `Location` | 401, 403 `FORBIDDEN`, 409 `EMAIL_ALREADY_REGISTERED`, 422 `VALIDATION_ERROR`, 422 `INVALID_DEPARTMENT`, 422 `USER_NOT_TECHNICIAN` |
| GET | `/api/v1/users?role&pageSize&pageToken` | ADMIN | — | 200 `CursorPage<StaffUserResponse>` | 401, 403 `FORBIDDEN`, 400 `INVALID_PAGE_TOKEN`, 422 `VALIDATION_ERROR` |
| GET | `/api/v1/users/{id}` | ADMIN | — | 200 `StaffUserResponse` | 401, 403 `FORBIDDEN`, 404 `USER_NOT_FOUND` |

```java
// identity/web
record CreateStaffUserRequest(
        @NotBlank @Size(max = 100) String fullName,
        @NotBlank @Email @Size(max = 254) String email,          // se normaliza como en RegisterRequest
        @NotBlank @Size(min = 8) @MaxBytes(72) String password,
        @NotNull @Pattern(regexp = "OPERATOR|TECHNICIAN") String role,
        @Size(max = 20) List<@NotNull @Positive Long> departmentIds) {}  // opcional; solo para TECHNICIAN

record StaffUserResponse(Long id, String fullName, String email, String role, List<DepartmentSummary> departments) {}
```

- `StaffUserResponse` sustituye a `TechnicianResponse` de la spec `identity/011`. En el JSON solo se añade `role`; en el contrato cambia el nombre del esquema, así que el frontend actualiza sus tipos en la misma PR.
- `UserListQuery.role` pasa a ser opcional y admite `OPERATOR`, `TECHNICIAN` o `ADMIN`.
- La contraseña nunca sale en ninguna respuesta ni en los logs.

## Eventos (ADR-0004)

- Publica: `AuditableAction` `USER_CREATED`, recurso `USER`, en la misma transacción que el alta.
- Consume: ninguno.

## Datos (ADR-0005)

Sin migración: el alta usa las tablas `users` y `user_departments` que ya existen.

## Impacto en otros módulos

- **frontend (Nacho, spec `frontend/017`, misma PR):** la pantalla "Cuentas de personal" y los tipos nuevos. La pantalla de técnicos cambia el tipo `Technician` por el del esquema nuevo, sin cambiar su comportamiento.
- **Nadie más:** ningún otro módulo usa el listado, y `UserDirectory` no cambia.

## Supuestos

- `[CONFIRMADO]` El `ADMIN` escribe la contraseña inicial y se la pasa a la persona. No hay cambio de contraseña: queda como deuda D-I5 (decisión del 2026-12-05).
- `[CONFIRMADO]` Solo se pueden crear cuentas de `OPERATOR` y `TECHNICIAN` (decisión del 2026-12-05).
- `[CONFIRMADO]` La pantalla incluye el alta y el listado del personal (decisión del 2026-12-05).
- `[CONFIRMADO]` Los departamentos de un técnico se fijan en el mismo alta (decisión del 2026-12-05).
- `[INFERIDO]` La contraseña inicial sigue las mismas reglas que la del registro (8 caracteres como mínimo y 72 bytes como máximo, por BCrypt).
- `[INFERIDO]` El alta audita una sola entrada `USER_CREATED`, con los departamentos en el detalle, en lugar de añadir además una `USER_DEPARTMENTS_CHANGED`.
- `[INFERIDO]` El listado no devuelve ciudadanos: el `ADMIN` no los necesita para gestionar el personal, y así no se expone una lista de vecinos con su correo.

## Deuda técnica

Se añade a `docs/specs/identity/deuda-tecnica.md` en la fase de build:

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con |
|---|---|---|---|---|---|
| D-I5 | El `ADMIN` fija la contraseña inicial del personal y no hay forma de cambiarla | Es lo más sencillo para la v1, sin tablas ni flujos nuevos | El `ADMIN` conoce la contraseña de cada miembro del personal, y la persona no puede cambiarla | Antes de usar la aplicación con personal real o al desplegar en AWS | Cambio de contraseña por el propio usuario, o invitación por correo para que la persona fije la suya |

## Preguntas abiertas

Ninguna.
