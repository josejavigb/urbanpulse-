---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF05, RF06, RF13]
autor: Fernan
fecha: 2026-10-29
---

# 008 · Acceso del personal a incidencias, adjuntos y comentarios

Issue: #112 · Depende de la spec 007 (#111, PR #114)

## Objetivo

Que el personal municipal vea las incidencias ajenas, sus adjuntos y sus comentarios, y que operadores y técnicos puedan aportar adjuntos y comentarios (deudas D-10, D-11 y D-18). Hasta ahora todo pasaba por "solo el dueño", porque no había roles; desde el #89 los hay (`identity/005`). De paso, se corrigen el contrato de descarga de adjuntos y el código `201` de los `POST` en OpenAPI.

## Alcance

- Incluye:
  - Acceso del personal a `GET /incidents/{id}`, a los adjuntos (subir, listar y descargar) y a los comentarios (añadir y listar).
  - El contrato de descarga de adjuntos con la cabecera `Authorization`.
  - La decisión sobre los metadatos EXIF (D-17).
  - Declarar el `201` de los tres `POST` de `incidents` en el contrato OpenAPI y regenerar `docs/api/openapi.json`.
  - Renombrar el método del controlador que expone el detalle (`IncidentController.findById` llama a `findForCurrentUser`).
  - Actualizar el registro de deuda: D-10, D-11 y D-18 cerradas; D-17 actualizada; D-22 nueva.
- Fuera de alcance:
  - Listados del personal (cola de trabajo, filtros por estado, categoría o departamento): RF07, de P4 (decisión 10 del #100).
  - `GET /incidents` (mis incidencias) no cambia: devuelve solo las del usuario actual, sea cual sea su rol.
  - El alta ciudadana se rige por [incidents/017](../017-alta-auditada-y-medida/spec.md).
  - Limitar al técnico a las incidencias de su departamento: los técnicos no tienen departamento (D-L5 de `lifecycle`). Queda como deuda D-22.
  - Reescribir las specs 004–006, que están implementadas (`docs/specs/README.md`): ver "Specs anteriores superadas".

## Decisiones de diseño

1. **Quién accede.** Ver: el dueño, `OPERATOR`, `TECHNICIAN` y `ADMIN`. Aportar (subir adjuntos y comentar): el ciudadano dueño, `OPERATOR` y `TECHNICIAN`, según [incidents/017](../017-alta-auditada-y-medida/spec.md). Es coherente con P3, donde `ADMIN` ve el historial de estados de cualquier incidencia pero no hace transiciones.
2. **404 para el ciudadano, 403 para el personal.** Un `CITIZEN` que pide una incidencia ajena sigue recibiendo 404, igual que si no existiera, para no revelar qué ids existen (spec 004); queda en el log como acceso denegado. Quien sí puede verla pero no aportar (`ADMIN`) recibe 403 `FORBIDDEN` (el común de `identity/005`) al intentar aportar: ya sabe que existe.
3. **Una sola regla de acceso.** La comprobación vive en `IncidentService` y la usan el detalle, los adjuntos y los comentarios. Los permisos del personal se comprueban con `currentUserRoles()`. Desde incidents/017, contribuir como dueño exige un rol de escritura mediante `requireAnyRole`. `findForCurrentUser` mantiene su nombre y pasa a significar "una incidencia que el usuario actual puede ver": para un ciudadano sigue siendo solo la suya, así que P3 (`reopen` e historial, que solo lo llaman con `CITIZEN`) no cambia. La descarga de un adjunto deja de leer `IncidentRepository` directamente y pasa por la misma regla.
4. **Las reglas de estado no cambian.** En `REJECTED` y `CLOSED` nadie sube adjuntos ni comenta, tampoco el personal (409 de las specs 005 y 006). Ver, listar y descargar se permite en cualquier estado.
5. **EXIF (D-17): se mantiene.** Los adjuntos solo los ven el dueño y el personal municipal, y la posición que puede llevar el EXIF ya está en la incidencia. La D-17 sigue abierta, con un nuevo "Revisar cuando": que otros ciudadanos puedan ver los adjuntos.
6. **Descarga con `Authorization`.** `<img src>` y `<video src>` no envían la cabecera, así que el cliente pide el contenido con `fetch` y `Authorization: Bearer`, y lo muestra con `URL.createObjectURL`. El token no viaja en la URL, porque acabaría en los logs y en el historial. Se pierde el avance con `Range` en los vídeos, aceptable con 20 MB como máximo.
7. **`CommentAdded` no cambia.** Lo publica `CommentService.add` desde el #107 (P3). Cuando comenta el personal se publica igual, con su `authorId`, y P3 avisa solo con los comentarios del dueño (`lifecycle/003`, decisión 3).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

### Detalle

1. Dado una incidencia de otra persona, cuando un `OPERATOR`, un `TECHNICIAN` o un `ADMIN` pide `GET /api/v1/incidents/{id}`, entonces responde 200 con la incidencia y no se escribe ningún acceso denegado en el log.
2. Dado una incidencia de otra persona, cuando la pide un `CITIZEN`, entonces responde **404** `INCIDENT_NOT_FOUND` y queda una línea de acceso denegado en el log.
3. Dado un id que no existe, cuando lo pide el personal, entonces responde **404** `INCIDENT_NOT_FOUND`.
4. Dado un usuario sin sesión, cuando llama a cualquiera de los endpoints de esta spec, entonces responde **401**.

### Adjuntos

5. Dado una incidencia de otra persona en un estado no final, cuando un `OPERATOR` o un `TECHNICIAN` sube un JPEG, PNG o MP4, entonces responde **201** y el adjunto guarda como `uploaderId` al miembro del personal.
6. Dado una incidencia de otra persona, cuando un `ADMIN` sube un adjunto, entonces responde **403** `FORBIDDEN`.
7. Dado una incidencia de otra persona, cuando el personal (incluido `ADMIN`) lista sus adjuntos o descarga uno, entonces responde 200.
8. Dado una incidencia en `REJECTED` o `CLOSED`, cuando el personal sube un adjunto, entonces responde **409** `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`.
9. Dado un adjunto de una incidencia ajena, cuando lo descarga un `CITIZEN`, entonces responde **404** `ATTACHMENT_NOT_FOUND`, igual que si no existiera.

### Comentarios

10. Dado una incidencia de otra persona en un estado no final, cuando un `OPERATOR` o un `TECHNICIAN` comenta, entonces responde **201**, el comentario guarda como `authorId` al miembro del personal y se publica `CommentAdded` con ese `authorId`.
11. Dado una incidencia de otra persona, cuando un `ADMIN` comenta, entonces responde **403** `FORBIDDEN`.
12. Dado una incidencia de otra persona, cuando el personal (incluido `ADMIN`) lista sus comentarios, entonces responde 200 con los de todos los autores.
13. Dado una incidencia en `REJECTED` o `CLOSED`, cuando el personal comenta, entonces responde **409** `INCIDENT_NOT_ACCEPTING_COMMENTS`.
14. Dado una incidencia ajena, cuando un `CITIZEN` comenta o lista, entonces responde **404** `INCIDENT_NOT_FOUND`.

### Dueño y P3

15. El dueño conserva la lectura. Para aportar debe ser `CITIZEN`, `OPERATOR` o `TECHNICIAN`, según incidents/017.
16. Dado un `CITIZEN`, cuando P3 llama a `findForCurrentUser` (`reopen` e historial de cambios de estado, #106), entonces sigue recibiendo 404 en las incidencias ajenas: el comportamiento para P3 no cambia.

### Contrato y módulos

17. El contrato OpenAPI declara **201** en `POST /incidents`, `POST /incidents/{id}/attachments` y `POST /incidents/{id}/comments`, y `docs/api/openapi.json` está regenerado (`OpenApiContractTest` en verde).
18. `ModularityTests` sigue en verde.

## Contrato (ADR-0008)

Quién puede usar cada ruta:

| Método | Ruta | Antes | Ahora |
|---|---|---|---|
| GET | `/api/v1/incidents/{id}` | Dueño | Dueño, `OPERATOR`, `TECHNICIAN`, `ADMIN` |
| POST | `/api/v1/incidents/{id}/attachments` | Dueño | Ciudadano dueño, `OPERATOR`, `TECHNICIAN` |
| GET | `/api/v1/incidents/{id}/attachments` | Dueño | Dueño, `OPERATOR`, `TECHNICIAN`, `ADMIN` |
| GET | `/api/v1/attachments/{attachmentId}/content` | Dueño | Dueño, `OPERATOR`, `TECHNICIAN`, `ADMIN` |
| POST | `/api/v1/incidents/{id}/comments` | Dueño | Ciudadano dueño, `OPERATOR`, `TECHNICIAN` |
| GET | `/api/v1/incidents/{id}/comments` | Dueño | Dueño, `OPERATOR`, `TECHNICIAN`, `ADMIN` |
| GET | `/api/v1/incidents` | Las mías | Sin cambios |
| POST | `/api/v1/incidents` | Cualquier usuario con sesión | `CITIZEN` según [incidents/017](../017-alta-auditada-y-medida/spec.md) |

Los DTO no cambian. En el contrato, los tres `POST` pasan a declarar `201` (hoy declaran `200`, aunque ya devuelven `201`).

Ejemplo para el frontend (descarga de un adjunto):

```js
const res = await fetch(`/api/v1/attachments/${id}/content`, {
  headers: { Authorization: `Bearer ${token}` },
});
const url = URL.createObjectURL(await res.blob());  // <img src={url}> o <video src={url}>
// URL.revokeObjectURL(url) al desmontar
```

## Eventos (ADR-0004)

- Publica: sin cambios (decisión 7).
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios de esquema.

## Impacto en otros módulos

- **P1 (identity):** usa `CurrentUserService.currentUserRoles()`, ya disponible. No cambia nada de `identity`.
- **P3 (lifecycle), revisa josejavigb:**
  - `findForCurrentUser` no cambia para un ciudadano (criterio 16).
  - El personal ya puede abrir el detalle de las incidencias de su cola.
  - Los comentarios del personal publican `CommentAdded` con su `authorId`; el listener de `lifecycle/003` ya filtra por el dueño.
  - El #107 (`CommentAdded` en `CommentService`) ya está en develop: esta spec se implementa sobre él y no cambia el evento.
- **P4 (search):** el listado del personal (RF07) puede enlazar al detalle. Revisa: Javier-Hernando.
- **P5:** ninguno.
- **Frontend:** muestra los adjuntos con `fetch` + `Authorization` + `URL.createObjectURL` (decisión 6).

## Specs anteriores superadas

| Spec | Qué queda superado |
|---|---|
| 004 | El detalle solo para el dueño → también el personal (decisiones 1 a 3). Las referencias a #29 corresponden a #27, que integró la #29 |
| 005 | Solo el dueño sube, lista y descarga → también el personal. El ejemplo `<img src="/api/v1/attachments/7/content">` ya no funciona → decisión 6 |
| 006 | Solo el dueño comenta → también `OPERATOR` y `TECHNICIAN`. Las referencias a #29 corresponden a #27 |
| 004–006 | "400 hasta el manejador de P1" → 422 y `code`, desde `identity/002` (D-01, cerrada). "Usuario provisional" → JWT de `identity/003` (D-06, cerrada) |

## Deuda (`docs/specs/incidents/deuda-tecnica.md`)

| ID | Cambio |
|---|---|
| D-10 | Cerrada: el personal ve el detalle |
| D-11 | Cerrada: el personal sube, lista y descarga adjuntos |
| D-18 | Cerrada: el personal comenta y lista comentarios |
| D-17 | Sigue abierta. Nuevo "Revisar cuando": que otros ciudadanos puedan ver los adjuntos. Se quita #42 de "Se resuelve con" |

Nueva:

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen | Estado |
|---|---|---|---|---|---|---|---|
| D-22 | Todo `OPERATOR`, `TECHNICIAN` y `ADMIN` ve todas las incidencias, sus adjuntos y sus comentarios | Los técnicos no tienen departamento (D-L5 de `lifecycle`) | Un técnico ve datos de incidencias que no son de su área | Los técnicos tengan departamento: limitar al técnico a las incidencias asignadas a su departamento | — | spec 008 | Abierta |

## Supuestos

1. `[CONFIRMADO]` `currentUserRoles()` devuelve los roles del token y `ADMIN` no hereda los demás (`identity/005`). En un `@MockitoBean` devuelve un conjunto vacío, así que los tests actuales siguen tratando al usuario como ciudadano; los del personal tienen que configurar el rol.
2. `[CONFIRMADO]` P3 solo llama a `findForCurrentUser` con `CITIZEN` (`StatusChangeService.java:105-106, 121-122`).
3. `[CONFIRMADO]` Los tres `POST` de `incidents` declaran hoy `200` en `openapi.json`.
4. `[INFERIDO]` Un usuario tiene un solo rol en la práctica; si tiene varios, basta con que uno sea de personal.
5. `[CONFIRMADO]` Roles que ven y que aportan, y que la creación no cambia (decisión de Fernan, 2026-10-29).

## Preguntas abiertas

Ninguna.
