---
estado: aprobada        # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF03]              # da el catálogo de la "categoría opcional" de RF03; también lo usarán RF07 y RF15
autor: Ignacio
fecha: 2026-10-27
---

# 004 · Catálogo de categorías

Issue: #22

## Objetivo

RF03 permite indicar una categoría al reportar una incidencia, pero hoy la categoría es texto libre (deuda D-04 de P2), así que puede tener erratas o duplicados. Además:

- el frontend no tiene una lista de categorías para el formulario;
- P2 no puede validar la categoría elegida;
- P3 asignará las incidencias según su categoría.

Esta spec crea en `identity` el catálogo de categorías:

- la entidad `Category`, con una lista inicial;
- un endpoint público para consultarla;
- un método en la fachada `CatalogService` para que otros módulos comprueben si una categoría existe.

La otra parte del issue #22, `currentUserRoles()`, ya llegó con el PR #66.

## Alcance

- Incluye:
  - La entidad `Category` y su tabla `categories`, con una migración de `identity` que crea también la **lista inicial** de categorías en todos los entornos.
  - `GET /api/v1/categories`: la lista completa de categorías, ordenada por nombre. Es pública: no pide token.
  - `CatalogService.categoryExists(categoryId)`, en la fachada que creó el PR #66.
  - La implementación real de `CatalogService`, que sustituye a `ProvisionalCatalogService`. `departmentOf` y `departmentExists` siguen sin conocer ningún departamento hasta el issue #43, y la deuda D-I1 se queda solo con esa parte.
- Fuera de alcance:
  - Crear, editar o dar de baja categorías: issue #43, solo para `ADMIN`.
  - `Department` y el departamento de cada categoría (`Category.departmentId`): issue #43.
  - Pasar la incidencia de texto libre a `categoryId` (deuda D-04). Es código de `incidents`: lo hace P2, o P3 con la revisión de P2, como dice la deuda D-L2 de `lifecycle`. Esta spec solo les da lo que necesitan.
  - Traducir los nombres o cambiarlos según el idioma.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dada una base de datos recién migrada, cuando se hace `GET /api/v1/categories` sin token, entonces responde 200 con las 8 categorías de la lista inicial (sección "Datos"), cada una con `id` y `name`, ordenadas por nombre.
2. Dada una petición a `GET /api/v1/categories` con un token caducado o mal formado, cuando se envía, entonces también responde 200: el endpoint no mira el token.
3. Dado el id de una categoría que existe, cuando otro módulo llama a `CatalogService.categoryExists(id)`, entonces devuelve `true`. Con un id que no existe, o con `null`, devuelve `false`.
4. Dada cualquier categoría, cuando se llama a `CatalogService.departmentOf(id)`, entonces devuelve vacío, y `departmentExists` devuelve `false` para cualquier id, igual que hasta ahora (hasta el issue #43).
5. Dado el esquema migrado, cuando se intenta guardar una segunda categoría con un nombre que ya existe, entonces la base de datos lo rechaza (`categories_name_key`).
6. Después del cambio, `ProvisionalCatalogService` ya no existe, `ModularityTests` pasa y `./mvnw -B verify` pasa entero.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/categories` | Público, sin token | — | 200 `List<CategoryResponse>`, ordenada por nombre | — |

```java
record CategoryResponse(Long id, String name) {}

// identity/CatalogService.java (API pública), método nuevo
boolean categoryExists(Long categoryId);
```

**Excepción a ADR-0008:** la lista **no va paginada**. Es un catálogo pequeño (unas 10 categorías) y el frontend siempre la quiere entera para un desplegable o un filtro. Si algún día crece mucho, se pagina con una versión nueva del endpoint.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__identity_create_categories.sql`:

| Columna | Tipo | Nulo | Notas |
|---|---|---|---|
| `id` | `bigint` identity | no | Clave primaria |
| `name` | `varchar(100)` | no | Índice único `categories_name_key` |

La misma migración inserta la lista inicial, en todos los entornos y no solo en `dev`, porque el formulario de incidencias la necesita siempre:

1. Agua y alcantarillado
2. Alumbrado público
3. Calzada y aceras
4. Limpieza viaria
5. Mobiliario urbano
6. Parques y jardines
7. Residuos y contenedores
8. Señalización y semáforos

No hay categoría "Otros": RF03 dice que la categoría es opcional, así que una incidencia que no encaja en ninguna se reporta sin categoría.

## Impacto en otros módulos

- **incidents (P2):** puede validar el `categoryId` con `CatalogService.categoryExists` cuando pase de texto libre a id (deuda D-04). Esta spec no toca su código.
- **lifecycle (P3):** `departmentOf` sigue devolviendo vacío hasta el issue #43, así que su asignación sigue con el departamento fijo provisional (deuda D-L2).
- **frontend:** puede cargar `GET /api/v1/categories` antes de que la persona inicie sesión.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` La lista inicial va en una migración de Flyway, en todos los entornos. El administrador podrá cambiarla con el issue #43 (decisión de Ignacio, 2026-10-27).
- `[CONFIRMADO]` `GET /api/v1/categories` es público, sin token (decisión de Ignacio, 2026-10-27).
- `[CONFIRMADO]` La lista se devuelve entera, sin paginar, como excepción a ADR-0008 (decisión de Ignacio, 2026-10-27).
- `[CONFIRMADO]` `categoryExists` va en `CatalogService`, y no en una fachada `CategoryService` aparte como decía el issue #22 al crearse (decisión de Ignacio, 2026-10-27).
- `[INFERIDO]` Los 8 nombres de la lista inicial. Son los habituales en los avisos urbanos de un ayuntamiento. Se revisan al aprobar esta spec.
- `[INFERIDO]` El nombre es único tal como se escribe. Que no se repita con otras mayúsculas o acentos lo decidirá el issue #43, que es donde se crean categorías nuevas.
- `[INFERIDO]` El orden por nombre lo hace PostgreSQL con su ordenación por defecto, que coloca bien las palabras con acentos. Ningún nombre de la lista inicial empieza por vocal acentuada.
- `[INFERIDO]` Esta rama sale de la del PR #66, porque amplía su `CatalogService`. Se fusiona después de los PR #65 y #66.

## Preguntas abiertas

- Ninguna.
