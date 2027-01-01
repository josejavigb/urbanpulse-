---
estado: implementada
modulo: search
rf: [RF16]
autor: Javi
fecha: 2026-10-30
---

# 006 · Detección y generación automática de candidatos a duplicados

Issue: #56

> Actualizada el 2026-11-05: solo son candidatas las incidencias de la misma categoría (decisión 4 y criterio 8).
>
> Actualizada el 2026-12-27: la puntuación suma el parecido del texto (spec `search/014`); la fórmula de la decisión 5 es ahora la cercanía, que pesa 0,7.
>
> Actualizada el 2026-12-29: el candidato tiene además los estados `MERGED` y `OBSOLETE`, y la incidencia nueva de una separación también busca candidatos (spec `search/016`).

## Objetivo

Completar el requisito RF16 para que el sistema sugiera automáticamente incidencias similares cada vez que se registra una nueva incidencia (`IncidentCreated`), analizando proximidad geográfica y temporal con incidencias abiertas existentes, de modo que los operadores dispongan de candidatos en `/api/v1/search/duplicate-candidates/{incidentId}` sin necesidad de inserciones manuales.

## Alcance

- **Incluye:**
  - Listener asíncrono `@ApplicationModuleListener` en `search` que consume `IncidentCreated`.
  - Método público en `IncidentService` (`incidents`) para consultar incidencias abiertas en un radio geográfico y ventana temporal (se declara en el plan para revisión de Fernando).
  - Algoritmo v1 de similitud (radio 100 metros, ventana de 30 días, estados no finales y misma categoría).
  - Cálculo de `similarityScore` normalizado entre 0.0 y 1.0.
  - Creación idempotente de registros `DuplicateCandidate` en estado `PENDING`.
- **Fuera de alcance:**
  - Procesamiento de lenguaje natural avanzado / embeddings semánticos (fuera de la v1 según ADR-0003 y `AGENTS.md`).
  - Fusión automática de incidencias (la decisión de confirmar o rechazar sigue siendo manual del operador mediante los endpoints de la spec 005).

## Contrato de consulta

- `GET /api/v1/search/duplicate-candidates/{incidentId}` requiere JWT y el rol `OPERATOR`.
- Devuelve un `CursorPage<DuplicateCandidateResponse>` con candidatos `PENDING` cuyo `duplicateIncidentId` coincide con `incidentId`, ordenados por `similarityScore` descendente e `id` descendente. Esta ruta es distinta del listado de search/005, que filtra por `originalIncidentId`.
- Acepta `pageToken` opcional y `pageSize` entre 1 y 100, con valor predeterminado 20.
- Si la incidencia existe y no tiene candidatos, responde `200` con una página vacía. Si no existe, responde `404` `INCIDENT_NOT_FOUND`; sin sesión responde `401` y sin el rol permitido, `403` `FORBIDDEN`.

## Decisiones de diseño

1. **Consumo asíncrono tras el commit (ADR-0004):** `search` escucha `IncidentCreated` con `@ApplicationModuleListener`. Si la búsqueda de duplicados tarda o falla, la creación de la incidencia ya ha respondido `201 Created` al ciudadano (RF26).
2. **Estructura del módulo (ADR-0003):** `DuplicateCandidate`, su enum, repositorio y excepciones viven en `search.domain`; los controladores y DTO HTTP, en `search.web`; las fachadas públicas y DTO compartidos, en el paquete raíz.
3. **Método en `incidents` (P2):** Para respetar las fronteras modulares (ADR-0003), `search` no accede a la tabla `incidents`. Se añade a `IncidentService`:
   ```java
   public List<IncidentProximityCandidate> findOpenWithinDistance(
       double latitude, double longitude, double radiusMeters, Instant since, Long excludeIncidentId);
   ```
   Filtra incidencias en estado activo (`REPORTED`, `VALIDATED`, `ASSIGNED`, `IN_PROGRESS`, `REOPENED`), creadas en los últimos 30 días y dentro del radio usando `GeoDistance.distanceMeters` (`shared.geo`).
4. **Criterio de proximidad y tiempo (v1 para la beta):**
   - Radio máximo: **100 metros**.
   - Ventana temporal: **30 días**.
   - Estados comparables: incidencias no resueltas ni rechazadas.
   - Misma categoría que la incidencia nueva: una farola apagada y un contenedor lleno a pocos metros no son la misma incidencia. `IncidentCreated` no trae la categoría, así que `search` la lee con `IncidentService.findById`, solo si hay incidencias cercanas. Dos incidencias sin categoría sí se comparan.
   - La incidencia candidata debe haberse creado estrictamente antes que la incidencia del evento; así el par siempre va de la incidencia más antigua a la más nueva.
5. **Cálculo de `similarityScore`:**
   - La puntuación refleja la cercanía:
     $$\text{score} = \max(0.5, 1.0 - (\text{distanciaMetros} / 100.0) \times 0.5)$$
     Si la distancia es 0 m, score = 1.0. Si la distancia es 100 m, score = 0.5.
6. **Idempotencia:** Si el evento `IncidentCreated` se reenvía (reentrega por fallo de red o rearranque del registro JDBC), no se crea un duplicado del candidato si el par `(originalIncidentId, duplicateIncidentId)` ya existe en `duplicate_candidates`; la base de datos impone unicidad para el par.

## Criterios de aceptación (Dado / Cuando / Entonces)

1. **Dado** una incidencia abierta preexistente a 30 metros de distancia creada hace 2 días, **cuando** se registra una nueva incidencia y se procesa su evento `IncidentCreated`, **entonces** se crea un `DuplicateCandidate` con estado `PENDING`, `originalIncidentId` de la anterior, `duplicateIncidentId` de la nueva, y `similarityScore` coherente (> 0.8).
2. **Dado** una incidencia preexistente a más de 100 metros de distancia, **cuando** se crea una nueva incidencia, **entonces** no se genera ningún candidato a duplicado.
3. **Dado** una incidencia preexistente en estado `CLOSED` o `REJECTED`, **cuando** se crea una nueva incidencia en la misma ubicación, **entonces** no se genera candidato a duplicado.
4. **Dado** un evento `IncidentCreated` que se procesa por segunda vez, **cuando** el candidato ya existía, **entonces** no se duplica la fila en `duplicate_candidates`.
5. **Dado** que se produce un error durante la detección de duplicados, **cuando** el listener falla, **entonces** la incidencia original permanece creada y registrada correctamente.
6. **Dado** una incidencia existente con candidatos y otra incidencia que solo aparece como `originalIncidentId`, **cuando** el operador consulta `/api/v1/search/duplicate-candidates/{incidentId}`, **entonces** recibe solo los candidatos cuyo `duplicateIncidentId` coincide, paginados y ordenados; si no hay candidatos, recibe una página vacía.
7. **Dado** un evento cuya incidencia tiene una hora de creación y un candidato cercano creado a la misma hora o después, **cuando** se procesa el evento, **entonces** no se crea el par inverso y solo se consideran candidatas las incidencias creadas antes del evento.
8. **Dado** una incidencia abierta a 30 metros de otra categoría, **cuando** se procesa el evento de la nueva, **entonces** no se genera candidato a duplicado.

## Impacto en otros módulos

- **`incidents` (P2):** Se añade `findOpenWithinDistance(...)` en `IncidentService` y `IncidentRepository` para permitir la consulta espacial sin exponer entidades JPA a `search`. Se documentará en el plan y la PR para la revisión de Fernando.
