---
estado: implementada     # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF10, RF18]
autor: Jose Javier
fecha: 2026-12-05
---

# 012 · Prioridad asistida por categoría

Issue: #300 · Depende de la spec `lifecycle/004` (prioridad manual, implementada) · Toca la pantalla de prioridad del panel de acciones del personal (spec `frontend/002`) y añade una pantalla en `/admin` (spec `frontend/008`) · Cierra la deuda D-L6

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia la decisión 5 y los criterios 1 y 8. Solo el operador consulta la sugerencia de una incidencia, y la respuesta por categoría no lleva `updatedBy` ni `updatedAt`. Lo demás de esta spec no cambia.

## Objetivo

Que el operador pueda fijar la prioridad de una incidencia partiendo de una prioridad sugerida para su categoría, y que quede constancia de cuándo la decisión fue asistida (RF10, RF18). La sugerencia es una regla fija que decide el `ADMIN`, no una predicción.

## Por qué hace falta ahora

El RF10 pide prioridad "manual o asistida", guardando siempre la justificación, y el RF18 pide auditar las decisiones asistidas. Hoy solo existe la manual (spec `lifecycle/004`), y la D-L6 lo dejó abierto porque se entendía la asistida como un modelo (RF20). Una sugerencia por categoría, fijada por el `ADMIN`, cubre la parte "asistida" del RF10 sin modelos ni predicción.

## Alcance

- Incluye:
  - La entidad `PrioritySuggestion` de `lifecycle` y su tabla `priority_suggestions`: una prioridad sugerida por categoría como mucho.
  - Rutas propias de `lifecycle` para que el `ADMIN` liste, fije y quite sugerencias, solo de categorías activas al fijarlas.
  - Una ruta para que el personal consulte la sugerencia de una incidencia.
  - El campo nuevo `acceptedSuggestion` en `:set-priority`, comprobado en el servidor.
  - La columna nueva `priority_changes.assisted` y el campo `assisted` en `PriorityChangeResponse`.
  - La auditoría (RF18) de los cambios de sugerencia y de los cambios de prioridad asistidos.
  - En el frontend, el botón "Usar la sugerida" en `PriorityForm` (panel de acciones del personal).
  - En el frontend, la pantalla "Prioridad sugerida" (`/admin/priority-suggestions`, solo `ADMIN`), como la de categorías (spec `frontend/008`): lista cada categoría activa con su sugerencia o "Sin sugerencia", y permite fijarla, cambiarla y quitarla. Las sugerencias de una categoría dada de baja (decisión 4) aparecen también, marcadas "Inactiva" y solo con "Quitar".
  - En el frontend, los textos de las acciones de auditoría nuevas en `auditActions` (`frontend/src/features/identity/admin/adminMessages.ts`): `PRIORITY_SUGGESTION_SET` ("Prioridad sugerida fijada") y `PRIORITY_SUGGESTION_REMOVED` ("Prioridad sugerida quitada").
  - Cerrar la D-L6 y actualizar la línea del RF10 en `.agents/context/domain.md`, en la fase de build.
- Fuera de alcance:
  - Cualquier modelo, predicción o aprendizaje a partir del historial: es el RF20, fuera de la v1.
  - Aplicar la sugerencia sola al crear o validar la incidencia: la prioridad la sigue fijando siempre un `OPERATOR` (spec `lifecycle/004`, decisión 2).
  - Sugerencias por otros criterios (departamento, distrito, contexto urbano).
  - Cambiar las rutas `/categories` o la entidad `Category` de `identity`.
  - Mostrar "asistida" en el historial de prioridad del detalle (spec `frontend/014`): el dato llega en la respuesta, y la pantalla la decide su dueño.
  - Añadir `assisted` al evento `IncidentPriorityChanged` (spec `lifecycle/011`, decisión 10).
  - Índices nuevos (decisión 11).

## Decisiones de diseño

1. **La sugerencia vive en `lifecycle`, no en la categoría.** Es una regla de cómo se prioriza, no un dato del catálogo. Guardarla en `Category` cambiaría una entidad de `identity` (alternativa descartada en la issue). `lifecycle` la referencia por `categoryId`, sin clave ajena (ADR-0003).
2. **Una sugerencia por categoría, que se sustituye o se quita.** `PUT` la crea (201 con `Location` a la misma ruta) o la sustituye (200, también si ya era la misma), y es idempotente: repetirlo deja el mismo estado. `DELETE` la quita. Sin historial propio: los cambios quedan en la auditoría (decisión 8).
3. **Solo se fija para una categoría activa** (`CatalogService.categoryExists`); si no, 422 `INVALID_CATEGORY`, el mismo código que `incidents` usa para una categoría no válida. Quitarla no comprueba la categoría, para poder limpiar la de una categoría dada de baja.
4. **Una sugerencia ya fijada sigue valiendo si la categoría se da de baja.** Las incidencias antiguas conservan su categoría inactiva (como `departmentOf`) y siguen necesitando prioridad. El `ADMIN` puede quitarla si ya no sirve. Así no se consulta el catálogo en cada lectura.
5. **Solo el `ADMIN` gestiona las sugerencias** (`requireAnyRole(Role.ADMIN)`); el resto de roles, 403. **El personal** (`OPERATOR`, `TECHNICIAN`, `ADMIN`) consulta la sugerencia de una incidencia, como el historial de prioridad (spec `lifecycle/004`, decisión 6). El `CITIZEN`, 403.
6. **La aceptación la comprueba el servidor.** Con `acceptedSuggestion = true`, `setPriority` exige que la incidencia tenga categoría, que esa categoría tenga sugerencia y que coincida con la prioridad pedida. Si no hay categoría o sugerencia, 422 `PRIORITY_SUGGESTION_UNAVAILABLE`; si no coincide (por ejemplo, porque el `ADMIN` la cambió mientras tanto), 422 `PRIORITY_SUGGESTION_MISMATCH`. Así, "asistida" nunca depende de lo que diga el cliente.
7. **La justificación sigue siendo obligatoria siempre** (RF10), también al aceptar la sugerencia. El resto de reglas de la spec `lifecycle/004` no cambia: solo `OPERATOR`, estados finales con 409 `INCIDENT_NOT_ACCEPTING_PRIORITY` y la misma prioridad con 409 `PRIORITY_UNCHANGED`.
8. **Auditoría (RF18) con `shared.AuditableAction`**, dentro de la transacción y solo si algo cambia:
   - Cambio de prioridad asistido: la misma acción `INCIDENT_PRIORITY_CHANGED` de la spec `lifecycle/004`, con el detalle terminado en " (asistida)": "sin prioridad → HIGH (asistida)". El manual no cambia.
   - Fijar una sugerencia: `PRIORITY_SUGGESTION_SET`, tipo `CATEGORY`, el id de la categoría y el detalle "sin sugerencia → HIGH" o "MEDIUM → HIGH". Fijar la misma que ya tiene responde 200 y no audita.
   - Quitarla: `PRIORITY_SUGGESTION_REMOVED`, tipo `CATEGORY`, el id de la categoría y el detalle "HIGH → sin sugerencia".
9. **Orden de los errores de `:set-priority`:** 422 `VALIDATION_ERROR` o 400 → 401 → 403 → 404 → 409 → 422 de la sugerencia. La sugerencia se comprueba después de `IncidentService.changePriority`, con la categoría de la incidencia que devuelve y dentro de la misma transacción: si no cuadra, se lanza la excepción y se deshace todo (spec `lifecycle/004`, decisión 8). Así no hace falta otra lectura de la incidencia y la fila sigue bloqueada mientras se comprueba.
10. **El evento `IncidentPriorityChanged` (spec `lifecycle/011`, PR #289) no lleva `assisted`.** Su único consumidor, la tabla de resumen del panel de operación (DD-006, 7.2 a 7.4), solo guarda la prioridad actual y su instante (`priority`, `priority_at`). Quien necesite saber si fue asistida lo lee del historial (`PriorityChangeResponse.assisted`). Si la 011 se integra antes, esta spec no la cambia.
11. **Sin índices nuevos.** La sugerencia se lee por `category_id`, que es la clave primaria de `priority_suggestions`, y la tabla tiene una fila por categoría como mucho (decenas). `priority_changes` gana una columna, pero no se filtra ni se ordena por ella. Si una medición con la carga por SQL (`EXPLAIN ANALYZE`) mostrara otra cosa, se propondría el índice en esta misma PR.
12. **Frontend: el botón rellena, el operador decide.** Al abrir "Cambiar prioridad", `PriorityForm` pide la sugerencia de la incidencia. Si la hay, muestra "Sugerida: Alta" y el botón "Usar la sugerida", que elige esa prioridad en el selector y marca la aceptación. Si el operador cambia después el selector, la aceptación se quita (aunque vuelva a elegir la misma a mano, la petición va como manual). Si no hay sugerencia, o falla su consulta, el formulario es el de ahora, sin el botón: la sugerencia nunca impide cambiar la prioridad.
13. **Fijar, quitar y aceptar la sugerida se serializan por categoría** (salió en la revisión de código de la #302). `set` y `remove` toman un bloqueo consultivo de PostgreSQL por categoría (`pg_advisory_xact_lock`), y aceptar la sugerida en `:set-priority` toma el mismo bloqueo en modo compartido (`pg_advisory_xact_lock_shared`). Así, dos administradores a la vez sobre la misma categoría no dan 500 (el segundo espera y ve lo que guardó el primero), y la sugerencia no cambia entre la comprobación y el guardado del cambio asistido. El bloqueo dura lo que la transacción y no necesita tablas ni índices. Lo prueba `PrioritySuggestionConcurrencyIntegrationTest`.
14. **La pantalla "Prioridad sugerida" reutiliza el cliente del catálogo de `identity`**, con permiso de Nacho (su comentario en la #302): pide las categorías con `listCatalog<Category>('categories')` y el tipo `Category` de `features/identity/admin/adminApi.ts` (ya pide `includeInactive=true`), y muestra la carga y su error con `LoadState` de `features/identity/admin/CatalogPageState.tsx`, como las demás pantallas de administración. Su cliente propio solo tiene las tres llamadas de `/priority-suggestions`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test. Backend: unitarios de los servicios, web de los controladores (códigos, ProblemDetail, 401/403) e integración con Testcontainers. Frontend: Vitest + Testing Library con la API simulada con MSW.

### Gestión de sugerencias (`ADMIN`)

1. Dado una categoría activa sin sugerencia, cuando un `ADMIN` fija `HIGH`, entonces responde 201 con `Location` a `/api/v1/priority-suggestions/{categoryId}` y con `categoryId`, `priority = HIGH`, `updatedBy` y `updatedAt`, la sugerencia queda guardada y se publica `PRIORITY_SUGGESTION_SET` con "sin sugerencia → HIGH". *Unitario, web e integración.*
2. Dado una categoría con sugerencia `MEDIUM`, cuando un `ADMIN` fija `HIGH`, entonces responde 200 (sin `Location`), queda `HIGH` y se audita "MEDIUM → HIGH". Si fija otra vez `MEDIUM` cuando ya es `MEDIUM`, responde 200 y no se audita nada. *Unitario, web e integración.*
3. Dado una categoría inactiva o que no existe, cuando un `ADMIN` fija una sugerencia, entonces responde 422 `INVALID_CATEGORY` y no se guarda ni se audita nada. *Unitario y web.*
4. Dado una petición sin prioridad, responde 422 `VALIDATION_ERROR`; con una prioridad que no existe, o con un `categoryId` que no es un número, 400 `MALFORMED_REQUEST`. *Web.*
5. Dado una categoría con sugerencia, cuando un `ADMIN` la quita, entonces responde 204, deja de haber sugerencia y se publica `PRIORITY_SUGGESTION_REMOVED` con "HIGH → sin sugerencia", aunque la categoría esté inactiva. Dado una categoría sin sugerencia, cuando la quita, entonces responde 404 `PRIORITY_SUGGESTION_NOT_FOUND`. *Unitario, web e integración.*
6. Dado varias sugerencias, cuando un `ADMIN` las lista, entonces recibe todas, ordenadas por `categoryId`. *Web e integración.*
7. Dado un usuario sin sesión, cuando lista, fija o quita una sugerencia, entonces responde 401. Dado un `OPERATOR`, un `TECHNICIAN` o un `CITIZEN`, responde 403 `FORBIDDEN`. En ningún caso cambia nada. *Web y unitario.*

### Sugerencia de una incidencia (personal)

8. Dado una incidencia cuya categoría tiene sugerencia `HIGH`, cuando la consulta un `OPERATOR`, un `TECHNICIAN` o un `ADMIN`, entonces recibe `incidentId`, `categoryId` y `suggestedPriority = HIGH`. *Unitario, web e integración.*
9. Dado una incidencia sin categoría, o con una categoría sin sugerencia, cuando se consulta, entonces responde 200 con `suggestedPriority` nula. *Unitario e integración.*
10. Dado un `CITIZEN`, responde 403 `FORBIDDEN`; sin sesión, 401; una incidencia que no existe, 404 `INCIDENT_NOT_FOUND`. *Web.*

### Fijar la prioridad aceptando la sugerencia (`OPERATOR`)

11. Dado una incidencia cuya categoría sugiere `HIGH`, cuando un `OPERATOR` fija `HIGH` con motivo y `acceptedSuggestion = true`, entonces la incidencia queda en `HIGH`, el `PriorityChange` se guarda con `assisted = true` y la auditoría `INCIDENT_PRIORITY_CHANGED` lleva el detalle terminado en " (asistida)". *Unitario e integración.*
12. Dado la misma incidencia, cuando el `OPERATOR` pide `URGENT` con `acceptedSuggestion = true`, entonces responde 422 `PRIORITY_SUGGESTION_MISMATCH`, la prioridad no cambia y no se guarda ni se audita nada. *Unitario, web e integración.*
13. Dado una incidencia sin categoría, o con una categoría sin sugerencia, cuando el `OPERATOR` fija una prioridad con `acceptedSuggestion = true`, entonces responde 422 `PRIORITY_SUGGESTION_UNAVAILABLE` y nada cambia. *Unitario e integración.*
14. Dado una incidencia con o sin sugerencia, cuando el `OPERATOR` fija una prioridad sin `acceptedSuggestion` o con `false`, entonces funciona como en la spec `lifecycle/004` (incluida la prioridad distinta de la sugerida), con `assisted = false` y el detalle de auditoría de siempre. *Unitario, web e integración.*
15. Dado `acceptedSuggestion = true` sin motivo o con el motivo en blanco, cuando se envía, entonces responde 422 `VALIDATION_ERROR`: la justificación sigue siendo obligatoria. *Web.*
16. Dado `acceptedSuggestion = true` en una incidencia `CLOSED` o con la misma prioridad que ya tiene, cuando se envía, entonces responde 409 (`INCIDENT_NOT_ACCEPTING_PRIORITY` o `PRIORITY_UNCHANGED`) antes que cualquier 422 de la sugerencia (decisión 9). *Unitario.*

### Historial y datos existentes

17. Dado cambios asistidos y manuales, cuando el personal consulta `GET /incidents/{id}/priority-changes`, entonces cada elemento trae `assisted` (`true` o `false`). *Web e integración.*
18. Dado filas de `priority_changes` anteriores a la migración, cuando se aplica, entonces todas quedan con `assisted = false` y el historial las devuelve así. *Integración.*

### Frontend (`PriorityForm`, Vitest + Testing Library + MSW)

19. Dado una incidencia con sugerencia `HIGH`, cuando el operador abre "Cambiar prioridad", entonces ve "Sugerida: Alta" y el botón "Usar la sugerida". Al pulsarlo, el selector queda en "Alta" y, con el motivo, la petición lleva `priority = HIGH` y `acceptedSuggestion = true`.
20. Dado que el operador pulsa "Usar la sugerida" y después cambia el selector, cuando envía, entonces la petición lleva la prioridad elegida y `acceptedSuggestion = false`.
21. Dado una incidencia sin sugerencia (`suggestedPriority` nula) o un fallo al consultarla, cuando abre el formulario, entonces no aparece el botón y puede cambiar la prioridad como ahora.
22. Dado una respuesta 422 `PRIORITY_SUGGESTION_MISMATCH` o `PRIORITY_SUGGESTION_UNAVAILABLE`, cuando llega, entonces muestra "La sugerencia ha cambiado. Vuelve a abrir el formulario para ver la actual." y no cierra el formulario.
23. Dado que el motivo está vacío, cuando pulsa "Usar la sugerida" y envía, entonces no se envía nada y pide el motivo, como en la spec `frontend/002`.

### Frontend (pantalla "Prioridad sugerida" en `/admin`, Vitest + Testing Library + MSW)

24. Dado un `ADMIN` en `/admin/priority-suggestions`, cuando carga, entonces ve el nombre de cada categoría activa (`GET /api/v1/categories?includeInactive=true`) con su prioridad sugerida en texto ("Alta") o "Sin sugerencia" (`GET /api/v1/priority-suggestions`). Una sugerencia de una categoría dada de baja aparece con el nombre de la categoría y "Inactiva", solo con "Quitar".
25. Dado una categoría sin sugerencia, cuando el `ADMIN` elige una prioridad y la fija, entonces se envía `PUT /api/v1/priority-suggestions/{categoryId}` con esa prioridad, la lista la muestra y sale un aviso de éxito. Dado una categoría con sugerencia, cuando la cambia, entonces la lista muestra la nueva.
26. Dado una categoría con sugerencia, cuando el `ADMIN` pulsa "Quitar" y lo confirma, entonces se envía `DELETE /api/v1/priority-suggestions/{categoryId}` y la categoría pasa a "Sin sugerencia".
27. Dado una respuesta 422 `INVALID_CATEGORY` al fijar, entonces ve "La categoría no existe o está dada de baja." y la lista se vuelve a cargar; dado un 403 `FORBIDDEN` al cargar, fijar o quitar, entonces ve "No tienes permiso." (`FORBIDDEN` de `lib/errors.ts`). En ningún caso la lista muestra un cambio que no se ha guardado.
28. Dado un `CITIZEN`, un `OPERATOR` o un `TECHNICIAN`, cuando abre `/admin/priority-suggestions`, entonces el guardia de rutas lo lleva a su inicio (spec `frontend/008`, criterio 2). Desde la spec `frontend/019`, le muestra el aviso "Acceso denegado" y vuelve a su inicio con "Ir a mi área". Dado un `ADMIN` en `/admin`, entonces ve el acceso "Prioridad sugerida".
29. Dado entradas de auditoría con `PRIORITY_SUGGESTION_SET` y `PRIORITY_SUGGESTION_REMOVED`, cuando el `ADMIN` abre `/admin/audit-logs`, entonces ve "Prioridad sugerida fijada" y "Prioridad sugerida quitada" (spec `frontend/008`, criterio 10).

Las fronteras de módulo las sigue verificando `ModularityTests`, y el contrato, `OpenApiContractTest`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/priority-suggestions` | `ADMIN` | — | 200 `List<PrioritySuggestionResponse>` | 401, 403 `FORBIDDEN` |
| PUT | `/api/v1/priority-suggestions/{categoryId}` | `ADMIN` | `SetPrioritySuggestionRequest` | 201 `PrioritySuggestionResponse` con `Location` si la crea; 200 `PrioritySuggestionResponse` si la sustituye o ya era la misma | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN`, 422 `INVALID_CATEGORY` o `VALIDATION_ERROR` |
| DELETE | `/api/v1/priority-suggestions/{categoryId}` | `ADMIN` | — | 204 | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN`, 404 `PRIORITY_SUGGESTION_NOT_FOUND` |
| GET | `/api/v1/incidents/{id}/priority-suggestion` | `OPERATOR`, `TECHNICIAN`, `ADMIN` | — | 200 `IncidentPrioritySuggestionResponse` | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND` |
| POST | `/api/v1/incidents/{id}:set-priority` (cambia) | `OPERATOR` | `SetPriorityRequest` con `acceptedSuggestion` | 200 `IncidentResponse` | Los de la spec `lifecycle/004` y 422 `PRIORITY_SUGGESTION_UNAVAILABLE` o `PRIORITY_SUGGESTION_MISMATCH` |
| GET | `/api/v1/incidents/{id}/priority-changes` (cambia) | Como en la spec `lifecycle/004` | — | 200 `CursorPage<PriorityChangeResponse>` con `assisted` | Como en la spec `lifecycle/004` |

- El listado no se pagina: tiene como mucho una fila por categoría, un catálogo cerrado de decenas, como `GET /categories` (regla de la Q-3 del DD-001).
- `PUT` es idempotente: repetir la misma petición deja el mismo estado. Responde 201 cuando la categoría no tenía sugerencia y la crea, con `Location` a la misma ruta (la sugerencia se identifica por la categoría, sin id propio), como pide ADR-0008 para una creación; 200 cuando sustituye la que había o ya era la misma.
- `acceptedSuggestion` es opcional: si falta o es `null`, vale `false`. Los clientes de ahora siguen funcionando igual.

```java
// lifecycle.web
public record SetPrioritySuggestionRequest(@NotNull IncidentPriority priority) {}

public record SetPriorityRequest(@NotNull IncidentPriority priority,
                                 @NotBlank @Size(max = 2000) String reason,
                                 Boolean acceptedSuggestion) {}

// lifecycle (paquete raíz)
public record PrioritySuggestionResponse(Long categoryId, IncidentPriority priority, Long updatedBy,
                                         Instant updatedAt) {}

/** categoryId y suggestedPriority son nulos si la incidencia no tiene categoría o la categoría no tiene sugerencia. */
public record IncidentPrioritySuggestionResponse(Long incidentId, Long categoryId,
                                                 IncidentPriority suggestedPriority) {}

public record PriorityChangeResponse(Long id, Long incidentId, Long actorId, IncidentPriority oldPriority,
                                     IncidentPriority newPriority, String reason, boolean assisted,
                                     Instant createdAt) {}
```

Para la categoría no válida, 422 `INVALID_CATEGORY`, se reutiliza `incidents.InvalidCategoryException` ("La categoría {id} no existe o está dada de baja"), que está en el paquete raíz de `incidents` (sugerencia de Nacho en la #302). Errores nuevos, cada uno con su excepción que extiende `shared.DomainException`:

| Código | HTTP | Mensaje |
|---|---|---|
| `PRIORITY_SUGGESTION_NOT_FOUND` | 404 | "La categoría no tiene prioridad sugerida" |
| `PRIORITY_SUGGESTION_UNAVAILABLE` | 422 | "La incidencia no tiene una prioridad sugerida que aceptar" |
| `PRIORITY_SUGGESTION_MISMATCH` | 422 | "La prioridad no coincide con la sugerida para su categoría" |

En la fase de build se regenera `docs/api/openapi.json` (`./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`) y, con él, los tipos generados del frontend.

## Eventos (ADR-0004)

- Publica: `shared.AuditableAction` (decisión 8), dentro de la transacción: `INCIDENT_PRIORITY_CHANGED` (como ahora, con " (asistida)" si lo es), `PRIORITY_SUGGESTION_SET` y `PRIORITY_SUGGESTION_REMOVED`. Ningún evento de dominio nuevo.
- `IncidentPriorityChanged` (spec `lifecycle/011`), si ya está integrado, se publica igual que hasta ahora, sin `assisted` (decisión 10).
- Consume: ninguno.

## Datos (ADR-0005)

Dos migraciones nuevas de `lifecycle` en `src/main/resources/db/migration/`. El instante del nombre se fija en la fase de build, posterior a la última migración de `develop`.

- `V<yyyyMMddHHmm>__lifecycle_create_priority_suggestions.sql`, tabla `priority_suggestions`:

| Columna | Tipo | Restricciones |
|---|---|---|
| `category_id` | `bigint` | PK, sin FK (la categoría es de `identity`, ADR-0003) |
| `priority` | `varchar(20)` | no nula; `CHECK` de los cuatro valores |
| `updated_by` | `bigint` | no nula, sin FK |
| `updated_at` | `timestamp(6) with time zone` | no nula |

  Quitar la sugerencia borra la fila. Sin más índices que la clave primaria (decisión 11).

- `V<yyyyMMddHHmm>__lifecycle_add_priority_change_assisted.sql`: `priority_changes.assisted boolean not null default false`. Las filas que ya existen quedan con `false`. En la entidad, `@Column(nullable = false)` y un parámetro más en `PriorityChange.record`.

## Impacto en otros módulos

- **P1 (`identity`), Nacho:** solo se usa lo que ya es público. `CatalogService.categoryExists` al fijar la sugerencia, `CurrentUserService.requireAnyRole` y `currentUserId`, y la auditoría con `AuditableAction`, que `identity` guarda sin cambios. No se toca `/categories` ni `Category`. Lo revisa en esta PR por el uso del catálogo y de la auditoría, y por estos cambios en su frontend, que se le declaran:
  - `frontend/src/features/identity/admin/adminMessages.ts`: las dos entradas nuevas de `auditActions` (`PRIORITY_SUGGESTION_SET` y `PRIORITY_SUGGESTION_REMOVED`), sugerencia suya, con su test en `AuditLogPage.test.tsx`.
  - `frontend/src/features/identity/admin/AdminHomePage.tsx`: el acceso "Prioridad sugerida" en la lista de secciones de `/admin`, con su test en `AdminHomePage.test.tsx`.
  - No cambian los componentes de categorías (`CategoriesPage`, `CatalogForm`, `CatalogItem`, `useCatalog`) ni `adminApi.ts` ni `CatalogPageState.tsx`: la pantalla nueva vive en `lifecycle` y reutiliza, sin cambiarlos, `listCatalog`, `Category` y `LoadState` de `identity`, con permiso de Nacho en la #302 (decisión 14).
- **P2 (`incidents`):** ninguno. Se usa `IncidentResponse.categoryId`, que devuelve `IncidentService.changePriority` y `findById`.
- **P4 (`search`), Javi:** ninguno. El evento de la spec `lifecycle/011` no cambia (decisión 10).
- **Frontend (`frontend/src/features/lifecycle/`):** `PriorityForm.tsx`, `lifecycleApi.ts` y sus tests, que son del panel de acciones de `lifecycle` (spec `frontend/002`). `StaffActionPanel` no cambia sus props: la sugerencia se pide por el id de la incidencia. El historial del detalle (spec `frontend/014`, Juanjo) no se toca.
- **Frontend, la pantalla de administración:** `frontend/src/features/lifecycle/admin/` (página, cliente y tests), de `lifecycle`. La ruta `/admin/priority-suggestions` (solo `ADMIN`, dueño P3) se añade en `frontend/src/app/access.ts`, `frontend/src/app/routes.tsx` y la tabla "Rutas" de la spec `frontend/001`, como cada ruta nueva.
- **Documentación, en la fase de build:** `docs/specs/lifecycle/deuda-tecnica.md` (cerrar D-L6), la línea del RF10 de `.agents/context/domain.md` ("solo prioridad manual; la asistida es predicción" pasa a decir que la asistida por categoría está en la v1 y la predicción es el RF20) y `CHANGELOG.md`.

## Supuestos

1. `[CONFIRMADO]` La categoría de una incidencia es opcional (`incidents.category_id` admite `null`) y no se cambia después de crearla: no hay ninguna acción que la modifique.
2. `[CONFIRMADO]` `CatalogService.categoryExists` da `false` para una categoría inactiva, inexistente o `null` (spec `identity/006`).
3. `[CONFIRMADO]` La tabla de resumen del DD-006 (7.2 a 7.4) solo guarda la prioridad actual y su instante: no necesita `assisted`.
4. `[CONFIRMADO]` Las categorías son un catálogo cerrado de decenas: el listado de sugerencias no necesita paginación ni índices.
## Deuda técnica

- **Se cierra D-L6** (en la fase de build): la prioridad asistida existe, con una sugerencia por categoría. La predicción sigue siendo el RF20.
- No se abre ninguna deuda nueva: la pantalla de administración de las sugerencias entra en esta spec.

## Preguntas abiertas

Ninguna.
