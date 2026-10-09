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
| Usuario | `User` | Roles: `CITIZEN`, `OPERATOR`, `TECHNICIAN`, `ADMIN` (`ANALYST` más adelante) |
| Categoría / Departamento | `Category` / `Department` | Catálogos que gestiona el administrador |
| Registro de auditoría | `AuditLog` | Acciones administrativas y decisiones asistidas |

## Ciclo de vida de `Incident` (RF12)

```
REPORTED ──▶ VALIDATED ──▶ ASSIGNED ──▶ IN_PROGRESS ──▶ RESOLVED ──▶ CLOSED
   │                                                       │
   └──▶ REJECTED                                           └──▶ REOPENED
```

Transiciones que define el enunciado: REPORTED→VALIDATED, REPORTED→REJECTED, VALIDATED→ASSIGNED, ASSIGNED→IN_PROGRESS, IN_PROGRESS→RESOLVED, RESOLVED→CLOSED, RESOLVED→REOPENED.

**Huecos que debe cerrar P3 en su spec** (y no dejar a criterio de la IA):

1. REOPENED no tiene salida en el diagrama. Lo razonable es REOPENED→ASSIGNED.
2. RF09 permite "solicitar información", pero no existe un estado para ello. Hay que decidir entre una marca sobre REPORTED o un estado nuevo.
3. ¿Se puede rechazar una incidencia ya validada si resulta ser duplicada? Ojo: `docs/rf.md` dice que REJECTED sale "tras REPORTED o VALIDATED", pero el diagrama del enunciado solo dibuja REPORTED→REJECTED. Hay que decidirlo y unificar ambos documentos.
4. CLOSED "por plazo" implica una tarea programada.

Toda transición no listada devuelve **409** con `code: INVALID_STATUS_TRANSITION`.

## Requisitos de la v1 (propuesta v12)

Según la propuesta v12 se cubren 23 de los 26, y quedan fuera **RF20** (asistencia con un modelo entrenado), **RF25** (correlación histórica) y **RAG**. Además, el equipo acotó la v1 a lo urbano con datos de Málaga:

- **RF08 (mapa):** fuera.
- **RF10:** solo prioridad manual; la asistida es predicción.
- **RF14:** notificaciones solo dentro de la app, sin correo.
- **RF23:** solo fuentes de Málaga, sin meteorología.
- **RF04:** sin geocodificador externo.

Requisitos con trampa:

- **RF04:** coordenadas + dirección normalizada + **precisión** de la localización (`accuracyMeters`).
- **RF05:** validar tipo y tamaño de los adjuntos.
- **RF10:** prioridad manual o asistida, **guardando siempre la justificación**.
- **RF16:** proximidad + tiempo (+ semántica, que no entra en la v1). Se sugiere; no se bloquea.
- **RF22:** si hay varios activos cercanos, se **presentan opciones**; no se asume uno.
- **RF26:** una fuente externa caída nunca impide crear la incidencia (ADR-0004).
