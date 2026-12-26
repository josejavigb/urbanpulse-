---
estado: implementada
modulo: search
rf: [RF16]
autor: Javi
fecha: 2026-12-12
---

# 013 · Retirar el listado de duplicados sin paginar

Issue: #344 · DD-001 (RQ-05) · spec `shared/003`

## Objetivo

`GET /api/v1/search/duplicates/{incidentId}` (spec `search/005`) devuelve en una sola lista todos los candidatos en los que la incidencia es la **original**, en cualquier estado. Es la única excepción temporal de la regla de paginación (spec `shared/003`, #345), y el DD-001 (RQ-05) prohíbe las lecturas masivas sin límite.

## Comprobación previa (pedida en #344)

Los dos endpoints **no** devuelven lo mismo:

| | `GET /search/duplicates/{incidentId}` (antiguo) | `GET /search/duplicate-candidates/{incidentId}` (spec `search/006`) |
|---|---|---|
| La incidencia es | la original | la posible duplicada |
| Estados | todos | solo `PENDING` |
| Paginación | no | cursor (`CursorPage`) |
| Quién lo usa | nadie | la bandeja del frontend |

Nadie llama al antiguo: ni el frontend, ni los scripts (`scripts/demo-data`, `scripts/volume-data`), ni otros módulos (búsqueda en el repositorio, 2026-12-12). Por eso se retira sin sustituto. Si un día hace falta ver los candidatos de una incidencia original, se añade paginado en su propia spec.

## Alcance

- Incluye: quitar el `GET` antiguo, `DuplicateSearchService.getCandidatesForIncident` y `DuplicateCandidateRepository.findByOriginalIncidentId`, con sus tests y su entrada en `docs/api/openapi.json`.
- Se quedan: `POST /api/v1/search/duplicates/{id}:confirm` y `:reject`, y `GET /api/v1/search/duplicate-candidates/{incidentId}`.

## Criterios de aceptación

1. Dado `GET /api/v1/search/duplicates/{incidentId}`, entonces ya no existe: no está en el contrato ni en ningún controlador.
2. Dados `:confirm`, `:reject` y el listado paginado, entonces siguen igual, con sus tests.
3. Dado el contrato, entonces ningún `GET` de `search` devuelve una lista sin paginar salvo las excepciones aprobadas de `shared/003` (distritos y mapa). Si #345 ya está integrada, se quita su excepción temporal de `PaginationRule`.

## Contrato (ADR-0008)

Se retira `GET /api/v1/search/duplicates/{incidentId}`. Sin clientes conocidos, así que no hace falta periodo de transición. Se regenera `docs/api/openapi.json`.

## Eventos y datos

Ninguno.

## Deuda técnica

Ninguna.
