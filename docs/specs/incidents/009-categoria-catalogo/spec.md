---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF03]
autor: Fernan
fecha: 2026-10-29
---

# 009 · Categoría de la incidencia desde el catálogo de P1

Issue: #113 · Depende de la spec 008 (#112, PR #117)

## Objetivo

Que la categoría de una incidencia sea un id del catálogo de P1 (`identity/004` y `006`) y no texto libre (deuda D-04). P3 la necesita como id para proponer el departamento con `departmentOf`, y P4 para filtrar.

## Alcance

- Incluye:
  - `category` (texto libre) → `categoryId` validado con `CatalogService.categoryExists`, con su migración.
  - `InvalidCategoryException` (422 `INVALID_CATEGORY`).
  - Regenerar `docs/api/openapi.json`.
  - Ajustar los dos tests de P3 que dejan de compilar: `StatusChangeServiceTest.java:445` e `IncidentLifecycleControllerTest.java:294`.
  - Actualizar el registro de deuda: D-04 cerrada.
- Fuera de alcance:
  - Cambiar la categoría de una incidencia ya creada.
  - `IncidentCreated` no cambia (P5 depende de su firma, informe del #92).
  - Proponer el departamento según la categoría: lo decide P3 (D-L2 de `lifecycle`).

## Decisiones de diseño

1. **Opcional, como en la spec 003.** Si llega, tiene que existir y estar activa (`CatalogService.categoryExists`): si no, 422 `INVALID_CATEGORY`. Una incidencia conserva su `categoryId` aunque la categoría se dé de baja después (`departmentOf` responde también con categorías inactivas, `identity/006`).
2. **Migración sin traducir los textos antiguos.** Se añade `category_id` (nula, sin FK porque `categories` es de `identity`, ADR-0003) y se elimina `category`. Las filas existentes quedan con `category_id` nulo: solo hay datos de prueba (como en la D-09), y traducir el texto exigiría leer la tabla de `identity` desde una migración de `incidents`.
3. **Misma posición en `ReportIncidentCommand`.** `categoryId` ocupa el lugar del antiguo `category`, así que los tests de P5 que pasan `null` por posición siguen compilando.
4. **El campo antiguo se ignora.** Una petición que todavía envía `category` no falla: Jackson descarta los campos desconocidos. Se avisa al frontend en el PR.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un `categoryId` de una categoría activa, cuando se crea una incidencia, entonces responde 201 y la incidencia trae ese `categoryId`.
2. Dado una petición sin `categoryId`, cuando se crea, entonces responde 201 con `categoryId` a `null`.
3. Dado un `categoryId` que no existe o de una categoría inactiva, cuando se crea, entonces responde **422** `INVALID_CATEGORY`, no se guarda nada y no se publica `IncidentCreated`.
4. Dado una incidencia creada con una categoría que después se da de baja, cuando se consulta, entonces conserva su `categoryId`.
5. Dado una base de datos con filas anteriores a esta spec, cuando se aplica la migración, entonces `category` desaparece, `category_id` existe y admite nulos, y la aplicación arranca con `ddl-auto: validate` (`DatabaseMigrationTest`).
6. Dado una petición que todavía envía el campo antiguo `category`, cuando se crea, entonces se ignora.
7. El contrato OpenAPI: `IncidentCreateRequest`, `IncidentResponse` e `IncidentSummary` llevan `categoryId` y no `category`, y `docs/api/openapi.json` está regenerado (`OpenApiContractTest` en verde).
8. `ModularityTests` sigue en verde, y `StatusChangeServiceTest` e `IncidentLifecycleControllerTest` (P3) compilan y pasan con el cambio declarado.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents` | Cualquier usuario con sesión | `IncidentCreateRequest` | 201 `IncidentResponse` + `Location` | 401, 422 `VALIDATION_ERROR` o `INVALID_CATEGORY` |

```java
// incidents.web
record IncidentCreateRequest(..., Long categoryId) {}      // opcional; antes String category

// incidents (paquete raíz)
record ReportIncidentCommand(..., Long categoryId, ...) {} // misma posición que el antiguo category
record IncidentResponse(..., Long categoryId, ...) {}       // antes String category
record IncidentSummary(..., Long categoryId, ...) {}        // antes String category
```

Error nuevo de `incidents`, en el paquete raíz y extendiendo `DomainException`: `InvalidCategoryException`, 422 `INVALID_CATEGORY`.

Ejemplo para el frontend:

```http
POST /api/v1/incidents
{ "title": "Farola apagada", "categoryId": 2, "latitude": 36.7196, "longitude": -4.4214, "locationSource": "MAP" }
```

El `categoryId` sale de `GET /api/v1/categories` (público, sin token).

## Eventos (ADR-0004)

- Publica: sin cambios. `IncidentCreated(incidentId, latitude, longitude, createdAt)` no lleva la categoría.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__incidents_replace_category_with_category_id.sql`:

- Añade `category_id bigint`, nula y sin FK.
- Elimina `category varchar(100)`.

## Impacto en otros módulos

- **P1 (identity):** usa `CatalogService.categoryExists`, ya disponible. No cambia nada de `identity`.
- **P3 (lifecycle), revisa josejavigb:**
  - Las respuestas que devuelven `IncidentResponse` llevan `categoryId` en lugar de `category`.
  - **Código de P3 que cambia:** `StatusChangeServiceTest.java:445` e `IncidentLifecycleControllerTest.java:294` construyen un `IncidentResponse` con `"alumbrado"` como categoría, por posición. Se cambian en este trabajo (solo ese argumento) y se declaran en el PR. Los demás tests de P3 y P5 que crean incidencias pasan `null` como categoría en `ReportIncidentCommand` y siguen compilando.
  - Con `categoryId`, P3 puede proponer el departamento con `departmentOf` (D-L2 de `lifecycle`).
  - **Orden con el #109:** también cambia `IncidentResponse` (`priority` como enum). Quien fusione después trae `develop` y regenera la instantánea.
- **P4 (search):** puede filtrar por `categoryId`. Revisa: Javier-Hernando.
- **P5 (urbancontext):** ninguno (decisión 3).
- **Frontend:** envía `categoryId` (de `GET /api/v1/categories`) en lugar de `category`. Si envía `category`, se ignora en silencio (decisión 4).
- **Equipo:** la migración borra la columna `category`; en las bases locales se pierde ese texto de prueba.

## Specs anteriores superadas

| Spec | Qué queda superado |
|---|---|
| 003 | `category` en texto libre → `categoryId` (decisiones 1 y 2) |

## Deuda (`docs/specs/incidents/deuda-tecnica.md`)

| ID | Cambio |
|---|---|
| D-04 | Cerrada: `categoryId` validado con `CatalogService.categoryExists` (decisiones 1 y 2). Se corrige el texto, que decía `CategoryService` y "#22 no existe" |

## Supuestos

1. `[CONFIRMADO]` `CatalogService.categoryExists` responde `true` solo con categorías activas, y `departmentOf` también con inactivas (`identity/006`).
2. `[CONFIRMADO]` Nadie fuera de `incidents` lee `category`: ni el frontend ni otros módulos. Solo `StatusChangeServiceTest.java:445` e `IncidentLifecycleControllerTest.java:294` (P3) pasan un texto por posición; el resto pasa `null`.
3. `[INFERIDO]` No hay datos reales: perder el texto de `category` en las filas locales no afecta a nadie.
4. `[CONFIRMADO]` La categoría es opcional (decisión de Fernan, 2026-10-29).

## Preguntas abiertas

Ninguna.
