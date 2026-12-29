---
estado: borrador
modulo: search
rf: [RF07]
autor: Javi
fecha: 2026-12-29
---

# 017 · La bandeja del técnico, limitada a sus departamentos

Issue: #428 · Amplía la spec `search/007` · Mismo ámbito que el mapa (D-S2) y el panel (spec `search/012`)

## Objetivo

El mapa y el panel solo enseñan al técnico lo asignado a sus departamentos, y el detalle de una incidencia ajena le da 404 (spec `incidents/011`). La bandeja no: le lista todas las `ASSIGNED` de la ciudad, con su título, y con `departmentId` puede pedir las de cualquier departamento. Ve títulos que no puede abrir, y la bandeja no cuadra con el mapa ni con el panel.

## Alcance

- Incluye: el ámbito del técnico en `GET /api/v1/search/incidents`, con las mismas fuentes que el panel (`UserDirectory.departmentIdsOf` y `AssignmentService.incidentIdsAssignedTo`), y que la web solo le ofrezca sus departamentos en el filtro.
- Fuera de alcance: el operador y el administrador, que siguen viendo todo; `GET /api/v1/search/districts`.

## Criterios de aceptación

1. Dado un `TECHNICIAN`, cuando consulta la bandeja sin `departmentId`, entonces solo recibe incidencias asignadas ahora a alguno de sus departamentos, con los demás filtros y el orden de siempre.
2. Dado un `TECHNICIAN` con un `departmentId` suyo, entonces solo las de ese departamento; con uno que no es suyo, 403 `FORBIDDEN`.
3. Dado un `TECHNICIAN` sin departamentos, o sin nada asignado a ellos, entonces 200 con la página vacía y sin `nextPageToken`.
4. Dado un `OPERATOR` o un `ADMIN`, entonces la bandeja no cambia.
5. Dada la web, entonces el filtro de departamento del técnico solo ofrece sus departamentos (los de su sesión), como en el panel (spec `frontend/021`, criterio 6), y un 403 se explica en la región de errores.

## Contrato

Sin cambios de forma. `GET /api/v1/search/incidents` puede responder 403 `FORBIDDEN` a un técnico con un `departmentId` ajeno.

## Decisiones de diseño

1. **El ámbito, desde las fuentes vigentes**, como el panel (spec `search/012`, decisión 2): los departamentos del técnico en `identity` y lo asignado ahora en `lifecycle` (ADR-0019 ya lo permite). Se filtra igual que el `departmentId` del operador, lote a lote (spec `search/011`).
2. **403 y no lista vacía** con un departamento ajeno, igual que el panel: pedir lo de otro departamento no es un filtro que no encuentra nada.

## Impacto en otros módulos

Ninguno: usa `UserDirectory` y `AssignmentService`, ya permitidos.

## Deuda técnica

Ninguna.

## Preguntas abiertas

Ninguna.
