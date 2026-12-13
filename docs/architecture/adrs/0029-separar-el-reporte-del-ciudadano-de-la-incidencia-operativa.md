---
status: proposed
date: 2026-12-13
---

# Separar el reporte del ciudadano de la incidencia operativa

Deriva del [DD-004](../../design-docs/DD-004-incidencias-normalizadas.md) (alternativa A con D, validado el 2026-12-01). Spec [incidents/018](../../specs/incidents/018-reportes-e-incidencia-operativa/spec.md), issue #197.

## Contexto

- **Situación actual.** Cada alta crea una fila de `incidents` con un solo `reporter_id`. En esa fila conviven lo que es del ciudadano (texto, punto, fotos y comentarios) y lo que es del trabajo (estado, prioridad y asignación). Confirmar un candidato a duplicado ([search/005](../../specs/search/005-gestion-candidatos-duplicados/spec.md)) solo cambia el candidato y oculta el punto del mapa. No une historial, evidencias ni avisos (DD-004, §2).
- **Lo que piden F3 y RF16:** tramitar una sola avería cuando la comunican varios ciudadanos, sin que ninguno pierda su reporte ni vea el de otro (RQ-01).
- **Atributos medibles** (DD-004, §4 y §10):
  - con dos reportes unidos, el panel cuenta 2 reportes y 1 incidencia, y cada ciudadano recibe 1 aviso por cambio de estado;
  - un ciudadano que pide la foto o el comentario de otro reporte recibe 404, también después de unir;
  - la migración no cambia ninguna URL, cursor ni UUID: `GET /incidents/{id}` sigue respondiendo a su dueño con el mismo id;
  - repetir una unión o una separación no duplica cambios, avisos ni auditoría.

## Opciones consideradas

1. **Reporte propio y una incidencia operativa con varios reportes** (DD-004, alternativa A).
2. **Mantener las incidencias y enlazar una principal** (DD-004, B). Migra menos, pero mezcla los datos de una persona con el estado común, crea cadenas de principales y complica los permisos y el historial.
3. **Unir automáticamente por la puntuación del candidato** (DD-004, C). Descartada: la puntuación solo mide distancia, y la cercanía no prueba que sea la misma avería. Unir es decisión del operador (D).

## Decisión

Opción 1, y la unión la decide siempre un operador.

**Modelo (P2, `incidents`)**

- **`incidents` pasa a ser la incidencia operativa.** Conserva `id`, `uuid` (ADR-0018), estado y prioridad. También conserva los datos de referencia del reporte con el que nació: título, descripción, categoría, punto y dirección. Unir o separar no los sobrescribe. `reporter_id` queda como el reportante de referencia y deja de dar acceso.
- **Tabla nueva `reports`.** Hay un reporte por alta, con `reporter_id`, texto, categoría, punto, `location_source`, `accuracy_meters`, `normalized_address`, `created_at` e `incident_id` (la incidencia operativa vigente).
- **El id de un reporte es el de la incidencia con la que nació y no cambia nunca.** Así `/incidents/{id}` sigue siendo la URL del ciudadano después de unir o separar.
- **`attachments` y `comments` ganan `report_id`.** Va lleno en lo que aporta un ciudadano desde su reporte y nulo en lo que aporta el personal. `incident_id` sigue siendo la incidencia vigente: se actualiza en la misma transacción que mueve el reporte.
- **Una incidencia absorbida no se borra.** Guarda `merged_into_id` y deja de salir en la bandeja, el mapa y los candidatos. Si se absorbe X, las que apuntaban a X pasan a apuntar a la superviviente, así que siempre hay un solo salto. `idOf(uuid)` de una absorbida devuelve la superviviente.

**Unir y separar**

- **Quién inicia la unión.** `search`, desde un candidato pendiente: confirma el candidato y llama a `IncidentService.merge` en la misma transacción. `incidents` no conoce `search` (ADR-0003): no hay dependencia nueva, porque `search → incidents` ya existe.
- **Qué se puede absorber.** Solo una incidencia en `REPORTED` o `VALIDATED`. La superviviente tiene que estar abierta y conserva su estado, su asignación y su historial. Se bloquean las dos filas en orden de id, como en [incidents/007](../../specs/incidents/007-bloqueos/spec.md).
- **Separar** es `POST /incidents/{id}:split`, en `incidents`. Crea una incidencia nueva en `REPORTED`, sin técnico, con UUID propio y los datos de referencia del reporte separado. La de origen conserva al menos un reporte.
- **Rol e idempotencia.** Las dos acciones son del `OPERATOR` y exigen `Idempotency-Key` ([ADR-0026](0026-repetir-operaciones-con-idempotency-key.md)).

**Eventos, autoría y permisos**

- **`IncidentCreated` no cambia:** cada alta sigue creando una incidencia operativa.
- **Eventos nuevos** en el paquete raíz: `IncidentsMerged` e `IncidentReportSplit`, publicados en la transacción, con los ids y los UUID de las dos incidencias. Van con `AuditableAction` `INCIDENT_MERGED` e `INCIDENT_SPLIT`, sin el texto del motivo.
- **La autoría es del reporte.** El ciudadano lee y aporta solo desde su reporte; para aportar necesita `CITIZEN` ([incidents/017](../../specs/incidents/017-alta-auditada-y-medida/spec.md)). Ve lo que aporta el personal en su incidencia, pero nunca lo de otro reporte.
- **El acceso del personal sigue siendo por incidencia operativa** (specs [008](../../specs/incidents/008-acceso-personal/spec.md) y [011](../../specs/incidents/011-acceso-por-asignacion/spec.md)).
- **La fachada gana `reporterIdsOf(incidentId)`,** para que `lifecycle` avise a todos los reportantes vinculados y les deje confirmar o reabrir.

**UUID y dirección normalizada**

- **El UUID es de la incidencia operativa** (ADR-0018). Los reportes no tienen UUID, porque no salen del monolito.
- **La dirección normalizada es del reporte:** de su punto y de su fecha. La incidencia muestra la de su reporte de referencia. El ADR-0030 la escribirá por id de reporte, y al unir nunca reescribirá la de otro.

**Migración** (ADR-0005)

- **Una sola migración.** Crea un reporte por incidencia, con su mismo id, autor, texto, punto, dirección y fecha. Rellena `report_id` en los adjuntos y comentarios cuyo autor es el reportante. No se borra ni se renombra ninguna columna.
- **Candidatos ya confirmados.** Los `CONFIRMED` que existen no se unen solos (DD-004, §9): quedan para que los revise una persona.

## Consecuencias

- (+) Cada ciudadano conserva su reporte, sus fotos y su URL, y el personal tramita una sola avería.
- (+) Unir es reversible (con separar) y auditable desde los dos UUID.
- (+) No hay módulos ni dependencias nuevas.
- (−) Una tabla más, y datos de referencia copiados en la incidencia.
- (−) `lifecycle`, `search`, `urbancontext` y el panel tienen que adaptarse: avisos a varios reportantes, candidatos obsoletos y recuentos.
- (−) El id de `/incidents/{id}` significa dos cosas: el reporte para el ciudadano y la incidencia operativa para el personal. Coinciden hasta la primera unión o separación.
- **Criterio para revisar:**
  - si filtrar las absorbidas hace que la bandeja o el mapa superen su p95 del DD-007;
  - si unir llega a necesitar más filas que las dos bloqueadas.

## Verificación

- **Migración**, con Testcontainers: después de migrar, cada incidencia tiene un reporte con su mismo id y autor, y ningún adjunto ni comentario del reportante queda sin `report_id`.
- **Integración:**
  - unir y separar: bloqueo, idempotencia, y 409 si la absorbida ya está asignada;
  - acceso: 404 a la foto de otro reporte después de unir.
- **Arquitectura y contrato:** `ModularityTests` sin cambios, porque `incidents` no depende de `search`. `OpenApiContractTest` solo con campos y acciones añadidos.
- **C4:** se añade la llamada `search → incidents` para unir, con el tag `Futuro` hasta que esté implementada.

Se pide la revisión de José (P3), Javi (P4), Juanjo (P5, por el ADR-0030) y Nacho (DD-001 y ADR-0026).
