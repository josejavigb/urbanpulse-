# Dominio de UrbanPulse (referencia rápida)

Fuente: enunciado del proyecto y propuesta de reparto v12. **La lista oficial de los 26 RF está en [`docs/rf.md`](../../docs/rf.md)**; aquí solo hay lo que ayuda a no equivocarse. Si algo contradice el enunciado, manda el enunciado y hay que corregir este fichero.

## Glosario: un término por concepto

| Español (docs) | Código / JSON | Nota |
|---|---|---|
| Incidencia | `Incident` | Entidad central, con ciclo de vida auditable |
| Adjunto, evidencia | `Attachment` | Binario fuera de la BD; en la BD solo metadatos (ADR-0010) |
| Cambio de estado | `StatusChange` | Actor, instante, motivo y datos. Solo se añaden, nunca se modifican |
| Asignación | `Assignment` | Temporal: una incidencia puede tener varias a lo largo del tiempo (`startedAt`/`endedAt`) |
| Notificación | `Notification` | Derivada de un evento, con su estado de entrega |
| Candidato a duplicado | `DuplicateCandidate` | Se **sugiere**; nunca impide al ciudadano aportar información |
| Activo urbano | `UrbanAsset` | Parada EMT, contenedor, semáforo…, con distancia y confianza |
| Contexto urbano | `UrbanContext` | Fotografía reproducible del contexto en el instante del reporte |
| Observación externa | `ExternalObservation` | Fuente, `observedAt`, `ingestedAt`, `expiresAt`, unidad y calidad |
| Usuario | `User` | Roles: `CITIZEN`, `OPERATOR`, `TECHNICIAN`, `ADMIN` y `AUDITOR` (solo lee la auditoría, spec `identity/013`; `ANALYST` más adelante) |
| Categoría / Departamento | `Category` / `Department` | Catálogos que gestiona el administrador |
| Registro de auditoría | `AuditLog` | Acciones administrativas y decisiones asistidas |

## Ciclo de vida de `Incident` (RF12)

```mermaid
stateDiagram-v2
    [*] --> REPORTED: el ciudadano la crea
    REPORTED --> VALIDATED: validar
    REPORTED --> REJECTED: rechazar
    REPORTED --> REPORTED: pedir información
    VALIDATED --> ASSIGNED: asignar a un departamento
    VALIDATED --> REJECTED: rechazar
    ASSIGNED --> REJECTED: rechazar, si nunca se resolvió
    ASSIGNED --> ASSIGNED: reasignar a otro departamento
    ASSIGNED --> IN_PROGRESS: el técnico empieza
    IN_PROGRESS --> RESOLVED: el técnico resuelve
    IN_PROGRESS --> ASSIGNED: reasignar en curso, o el técnico la devuelve
    RESOLVED --> CLOSED: cerrar, o pasa el plazo
    RESOLVED --> REOPENED: reabrir
    REOPENED --> ASSIGNED: reasignar
    REJECTED --> [*]
    CLOSED --> [*]
```

Transiciones que define el enunciado: REPORTED→VALIDATED, REPORTED→REJECTED, VALIDATED→ASSIGNED, ASSIGNED→IN_PROGRESS, IN_PROGRESS→RESOLVED, RESOLVED→CLOSED, RESOLVED→REOPENED.

**Decisiones de P3 sobre el ciclo de vida** (spec [`lifecycle/001`](../../docs/specs/lifecycle/001-cambios-de-estado/spec.md), "Decisiones de diseño"; no se vuelven a decidir):

1. REOPENED→ASSIGNED: se reasigna sin volver a validar.
2. "Solicitar información" no es un estado: es un `StatusChange` de `REPORTED` a `REPORTED`, con motivo.
3. Se puede rechazar tras VALIDATED (VALIDATED→REJECTED), como dice `docs/rf.md`.
4. El cierre por plazo va en su propia spec (`lifecycle/006`). El operador también cierra a mano (`:close`).
5. ASSIGNED→ASSIGNED: reasignar a otro departamento no es un estado nuevo, es un `StatusChange` de `ASSIGNED` a `ASSIGNED` con motivo. Una incidencia en `IN_PROGRESS` sí se reasigna y vuelve a `ASSIGNED` (IN_PROGRESS→ASSIGNED): el técnico que la había empezado deja de poder resolverla y el nuevo la empieza con `:start` (spec [`lifecycle/018`](../../docs/specs/lifecycle/018-reasignar-en-curso/spec.md), cierra la D-L7).
6. ASSIGNED→REJECTED: una asignada se puede rechazar si nunca se resolvió. La asignación sigue activa (spec [`lifecycle/027`](../../docs/specs/lifecycle/027-rechazar-devolver-y-cerrar/spec.md)).
7. IN_PROGRESS→ASSIGNED con `:return`: el técnico que la empezó la devuelve a su departamento, con motivo (spec `lifecycle/027`).
8. Cerrar a mano (`:close`) exige decir qué se ha comprobado (spec `lifecycle/027`).

Toda transición no listada devuelve **409** con `code: INVALID_STATUS_TRANSITION`.

## Alcance por versión

- **`v0.1.0`** (primera versión, entregada; es la "v1" de las specs y ADR anteriores): según la propuesta v12, 23 de los 26 RF, acotados a lo urbano con datos de Málaga. Sin meteorología (RF23), sin dirección normalizada (RF04, deuda D-05 de `incidents`), sin similitud por texto (RF16) y sin informes (RF19).
- **`v1.0.0`** (entrega final): los 26 RF de `docs/rf.md`. RF04 sale del callejero municipal, sin geocodificador externo (#335); RF16 suma la similitud por texto (#334); RF19 va en #45; RF23 trae la meteorología de la AEMET con el servicio de datos externos (DD-002). Lo que el enunciado marca en rojo queda fuera (profesor, 2026-12-15): el actor analista, entrenar y evaluar modelos, el **RAG** y `KnowledgeDocument`. **RF20** (asistencia inteligente) y **RF25** (correlación histórica) se quedan en lo que ya hay, sin modelos. Fecha máxima de entrega: 10 de enero.
- **RF10:** prioridad manual o asistida por una sugerencia por categoría (spec `lifecycle/012`); la predicción sería el RF20.
- **RF14:** notificaciones dentro de la app y, si el usuario lo activa, también por correo (ADR-0013, spec `lifecycle/005`).

Requisitos con trampa:

- **RF04:** coordenadas + dirección normalizada + **precisión** de la localización (`accuracyMeters`).
- **RF05:** validar tipo y tamaño de los adjuntos.
- **RF10:** prioridad manual o asistida, **guardando siempre la justificación**.
- **RF16:** proximidad + tiempo + semántica (la similitud por texto llega en la `v1.0.0`, #334). Se sugiere; no se bloquea.
- **RF22:** si hay varios activos cercanos, se **presentan opciones**; no se asume uno.
- **RF26:** una fuente externa caída nunca impide crear la incidencia (ADR-0004).
