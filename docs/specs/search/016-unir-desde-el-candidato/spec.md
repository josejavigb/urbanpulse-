---
estado: aprobada
modulo: search
rf: [RF16]
autor: Javi
fecha: 2026-12-29
---

# 016 · Unir desde el candidato a duplicado

Issue: #197 · Spec `incidents/018` (decisión 6) · ADR-0029 · DD-004

## Objetivo

`incidents` ya sabe unir dos incidencias (`IncidentService.merge`, spec `incidents/018`), pero el operador todavía no puede hacerlo: la unión se decide desde un candidato a duplicado, que es de `search`. Esta spec pone el endpoint acordado en #197 y deja los candidatos, el mapa y el panel coherentes después de unir y de separar.

## Alcance

- Incluye:
  - `POST /api/v1/search/duplicates/{id}:merge`, junto a `:confirm` y `:reject`.
  - Dos estados nuevos del candidato: `MERGED` (se unió desde él) y `OBSOLETE` (ya no tiene sentido porque una de sus incidencias se absorbió).
  - Que una unión nunca deje la avería fuera del mapa.
  - El panel (`incident_facts`) al unir y al separar.
  - Buscar duplicados de la incidencia nueva que sale de una separación.
- Fuera de alcance:
  - `reportCount` en la bandeja y el mapa: los resultados que da `incidents` (`IncidentSearchCandidate`, `IncidentMapPoint`) no lo llevan. Es un cambio de P2; va en otra PR, cuando Fernando lo exponga.
  - La pantalla de unir (spec `frontend/023`, Fernando).
  - Unir sin candidato: siempre se une desde uno (spec `incidents/018`, decisión 6).

## Criterios de aceptación

**Unir**

1. Dado un `OPERATOR` y un candidato `PENDING` o `CONFIRMED`, cuando pide `:merge` con `survivorIncidentId` igual a una de las dos incidencias del candidato y una `Idempotency-Key`, entonces en una sola transacción se llama a `IncidentService.merge(superviviente, la otra, motivo, clave)`, el candidato pasa a `MERGED` con el motivo, y responde 200 con el candidato y el resultado de la unión (`survivorIncidentId`, `absorbedIncidentId`, `reportCount`).
2. Dado un `survivorIncidentId` que no es ninguna de las dos del candidato, o sin él, entonces 422 `VALIDATION_ERROR` y no se une nada.
3. Dado un candidato `REJECTED` u `OBSOLETE`, entonces 409 `DUPLICATE_CANDIDATE_NOT_MERGEABLE` y no se une nada. Un candidato que no existe da 404.
4. Dado un error de `incidents` (no se puede unir, bloqueo, clave reutilizada con otros datos o en curso), entonces se devuelve su error tal cual y el candidato no cambia: es la misma transacción.
5. Dada la misma petición repetida con la misma clave después de unir, entonces responde 200 con el mismo resultado, sin volver a unir ni cambiar nada (`incidents` repite su resultado y el candidato ya está `MERGED` con esa superviviente).
6. Sin `Idempotency-Key`, o si no es un UUID, 400 `MALFORMED_REQUEST`. Sin token, 401; con otro rol, 403.

**Candidatos y mapa después de unir**

7. Dada una unión con cualquier superviviente, entonces la superviviente sigue en el mapa: el candidato `MERGED` ya no la oculta (el mapa solo oculta la `duplicateIncidentId` de los `CONFIRMED`), y la absorbida deja de salir porque `incidents` la filtra.
8. Dado `IncidentsMerged`, entonces los candidatos `PENDING` y `CONFIRMED` en los que está la absorbida pasan a `OBSOLETE`. Así no se ofrece unir con una incidencia que ya no existe, y una confirmada como duplicado de la absorbida vuelve a salir en el mapa en vez de quedarse oculta para siempre. Repetir el evento no cambia nada.

**Panel**

9. Dado `IncidentsMerged`, entonces la absorbida deja de contar en el panel y sus reportes se suman a la superviviente (`totals.reports`). Repetir el evento no suma dos veces.
10. Dado `IncidentReportSplit`, entonces la incidencia nueva cuenta en el panel con su categoría, estado y fecha de alta, y la de origen tiene un reporte menos. Repetir el evento no cambia nada.

**Separar**

11. Dado `IncidentReportSplit`, entonces se buscan candidatos a duplicado para la incidencia nueva con las mismas reglas que al crear una (spec `search/006` y `search/014`), porque la separación no publica `IncidentCreated`. La de origen no se propone: el operador acaba de decidir que no son la misma.

## Contrato

```
POST /api/v1/search/duplicates/{id}:merge
Idempotency-Key: <uuid>
{ "survivorIncidentId": 41, "reason": "Mismo aviso" }        // reason opcional, hasta 500

200 { "candidate": DuplicateCandidateResponse, "survivorIncidentId": 41, "absorbedIncidentId": 42, "reportCount": 2 }
```

- `DuplicateCandidateResponse.status` admite además `MERGED` y `OBSOLETE` (solo valores añadidos).
- Errores: 400, 401, 403, 404 `DUPLICATE_CANDIDATE_NOT_FOUND`, 409 `DUPLICATE_CANDIDATE_NOT_MERGEABLE` y los de `IncidentService.merge`, 422.

## Decisiones de diseño

1. **Una transacción, `incidents` primero.** Se valida el candidato, se llama a `merge` (que se une a la transacción) y después se marca `MERGED`. Si `merge` falla, no cambia nada. Repetir con la misma clave funciona porque `merge` repite su resultado y marcar `MERGED` con la misma superviviente no cambia nada.
2. **`MERGED` y no `CONFIRMED`:** el mapa oculta la `duplicateIncidentId` de los `CONFIRMED` (spec `search/008`). Si el operador elige esa como superviviente y el candidato se quedase `CONFIRMED`, la avería desaparecería del mapa entera (lo señaló Fernando). Con un estado propio no hace falta tocar el filtro del mapa.
3. **`OBSOLETE` por evento, no en la petición:** `IncidentsMerged` llega también si alguien une por otro camino en el futuro, y el listener es idempotente (spec `search/006`, criterio 5). Mientras llega, un candidato con la absorbida puede seguir pendiente unos segundos; si alguien intenta unir con él, `incidents` responde 409 porque la absorbida ya no se puede unir.
4. **El candidato guarda la superviviente** (`survivor_incident_id`, nula salvo en `MERGED`) para responder igual al repetir y para que quede constancia de qué se eligió.
5. **El panel se corrige con los eventos** (`IncidentFactWriter`), en la misma línea que el resto de `incident_facts` (spec `search/012`).
6. **La incidencia nueva de una separación se trata como recién creada** para los duplicados: se leen su posición y su fecha con `IncidentService.findById` y se pasa por `DuplicateDetectionService`, sin la de origen, que está en el mismo sitio y volvería a salir como candidata.

## Impacto en otros módulos

- Ninguno en código. Usa `IncidentService.merge` y `findById` y escucha `IncidentsMerged` e `IncidentReportSplit`, todo público en `incidents` (P2 → P4 permitido).
- La pantalla de unir (spec `frontend/023`) llama a este endpoint.

## Deuda técnica

- **D-S5 (nueva):** si la separación se procesa antes que la unión del mismo reporte, la de origen cuenta un reporte de más en el panel.

`reportCount` en la bandeja y el mapa lo expone `incidents` (spec `incidents/020`, #432).

## Preguntas abiertas

- **Q-1 (Fernando):** ¿te vale la respuesta del contrato para la pantalla de `frontend/023`, o necesitas algo más del resultado de la unión?
