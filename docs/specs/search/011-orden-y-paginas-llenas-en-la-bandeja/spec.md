---
estado: implementada
modulo: search
rf: [RF07]
autor: Javi
fecha: 2026-12-05
---

# 011 · Orden elegible y páginas llenas en la bandeja

Issue: #204 · Pendiente V1-07 de `docs/reparto.md` (la vuelta desde el detalle ya está en la spec `frontend/011`)

## Objetivo

V1-07 pide dos cosas que faltan en la bandeja del personal (spec `search/007`):

- **Elegir el orden.** Hoy siempre sale por prioridad y, a igual prioridad, la más antigua primero. Quien revisa lo que acaba de entrar necesita ver primero las más recientes.
- **Páginas llenas con filtros.** Los filtros de distrito y departamento se aplican después de leer la página de `incidents`. Con esos filtros, una página puede traer 2 de 20 o ninguna, y el usuario tiene que pulsar "Cargar más" una y otra vez.

## Alcance

- Incluye:
  - El parámetro `order` en `GET /api/v1/search/incidents`: `PRIORITY` (por defecto, el orden de hoy), `NEWEST` (más recientes primero) y `OLDEST` (más antiguas primero).
  - En `incidents`, la consulta del personal en esos dos órdenes por fecha, con su cursor (`IncidentSearchOrder`).
  - Rellenar la página: `search` sigue leyendo lotes de `incidents` hasta llenar `pageSize` o llegar al tope de lotes (decisión 3).
  - En la bandeja (`frontend`), un selector "Ordenar por" que se guarda en la URL como `order`.
- Fuera de alcance:
  - Filtrar distrito y departamento dentro de la consulta de `incidents` (en SQL): necesitaría pasar listas de ids entre módulos (D-L8, riesgo R-4 del DD-006). Si la medición de la #229 lo pide, irá en otra spec.
  - Ordenar el mapa: el mapa no pagina (ADR-0016).

## Criterios de aceptación

1. Dado `order=NEWEST`, cuando se consulta, entonces las incidencias salen de la más reciente a la más antigua y, a igual fecha, por id descendente; con `order=OLDEST`, al revés. Sin `order`, o con `PRIORITY`, el orden es el de hoy.
2. Dado un orden por fecha y varias páginas, cuando se recorren con `nextPageToken`, entonces cada incidencia sale una sola vez y en orden.
3. Dado un `pageToken` de un orden distinto del pedido, entonces responde 400 `INVALID_PAGE_TOKEN`. Un token de antes de esta spec (sin orden) se acepta como `PRIORITY`.
4. Dado un `order` que no existe, entonces responde 422 `VALIDATION_ERROR`.
5. Dado un filtro de distrito o departamento y un primer lote de `incidents` con menos coincidencias que `pageSize`, cuando se consulta, entonces `search` lee más lotes hasta llenar la página, y `nextPageToken` continúa justo después de la última incidencia devuelta.
6. Dado que tras 5 lotes la página sigue sin llenarse y quedan incidencias, entonces devuelve lo encontrado con `nextPageToken`, y la siguiente página sigue desde la última incidencia leída. Nunca lee más de 5 lotes por petición (decisión 3).
7. Dado que no quedan más incidencias, entonces `nextPageToken` es nulo aunque la página no esté llena.
8. Dada la bandeja, cuando se elige "Más recientes" en "Ordenar por", entonces la consulta lleva `order=NEWEST`, se guarda en la URL y se conserva al volver del detalle. "Prioridad" es el orden por defecto y no se escribe en la URL.

## Contrato (ADR-0008)

| Método | Ruta | Cambio |
|---|---|---|
| GET | `/api/v1/search/incidents` | Nuevo parámetro opcional `order`: `PRIORITY` \| `NEWEST` \| `OLDEST`. 422 `VALIDATION_ERROR` si no es uno de ellos; 400 `INVALID_PAGE_TOKEN` si el token es de otro orden. |

Se regenera `docs/api/openapi.json`.

## Decisiones de diseño

1. **El orden por fecha usa la fecha de creación** (`createdAt`) y el id como desempate, igual que el cursor de hoy.
2. **El token lleva el orden.** Así una página siguiente no mezcla órdenes. Los tokens de hoy (sin orden) siguen valiendo como `PRIORITY`, para no romper una lista abierta durante el despliegue.
3. **Tope de 5 lotes por petición.** Cada lote es de `pageSize` (máximo 100), así que una petición lee como mucho 500 incidencias de `incidents` y hace como mucho 5 consultas de distrito a `urbancontext` (lotes acotados, ADR-0015). Sin filtros de distrito ni departamento, el primer lote siempre llena la página: no cambia nada.
4. **`IncidentSearchOrder` en el paquete raíz de `incidents`**, junto a `IncidentSearchCriteria`. El método de hoy se mantiene y equivale a `PRIORITY`.

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Sin migraciones. Las consultas por fecha usan `created_at`; si la medición de la #229 muestra que hace falta un índice, se propone con su medición.

## Impacto en otros módulos

- **`incidents` (Fernando):** el enum `IncidentSearchOrder`, una sobrecarga de `IncidentService.searchForStaff` y dos consultas en `IncidentRepository`. Lo revisa Fernando.
- **`urbancontext` (Juanjo):** ninguno; se sigue llamando a `filterIncidentIdsByDistrict` con lotes acotados.
- **`frontend`:** el selector "Ordenar por" de la bandeja.

## Supuestos

- `[CONFIRMADO]` La consulta de `incidents` ya ordena por prioridad, fecha e id con cursor (spec `search/007`).
- `[INFERIDO]` 5 lotes bastan para que, con los filtros habituales, casi siempre se llene la página; si no, el usuario sigue con "Cargar más", como hoy.

## Deuda técnica

Ninguna nueva.

## Preguntas abiertas

Ninguna.
