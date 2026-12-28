---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF09, RF11, RF12, RF14, RF18]
autor: Jose Javier
fecha: 2026-12-27
---

# 027 · Rechazar una asignada, devolver y cerrar con motivo

Issue: [#400](https://github.com/josejavigb/urbanpulse-/issues/400) · Depende de la spec [`lifecycle/023`](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md)

## Objetivo

Que una incidencia pueda salir de cada estado por el camino que le corresponde, y que quien la reportó sepa por qué se cierra.

Hoy pasan cuatro cosas:

- **Una asignada que no procede solo puede acabar como resuelta.** El ciudadano recibe un aviso falso y el panel la cuenta como resuelta.
- **El técnico que no puede seguir no tiene salida.** Depende de que un operador la reasigne.
- **El operador cierra sin explicar nada.**
- **La tarjeta del ciudadano confunde.** Pregunta "¿Sigue igual?" y su botón principal es "Sí, está resuelta": quien contesta que sí la cierra para siempre.

Además, el texto de la auditoría repite en inglés un cambio de estado que ya va en sus propios campos.

## Alcance

- Incluye:
  - Rechazar una incidencia asignada, si nunca se ha resuelto.
  - `:return`: el técnico que la empezó la devuelve con un motivo.
  - `:close` con motivo obligatorio.
  - Los textos de la tarjeta del ciudadano, de rechazada y cerrada, y de quién leerá cada campo.
  - El texto de la auditoría sin los estados, y `/audit-logs` con los dos estados en español.
- Fuera de alcance:
  - Los demás avisos nuevos: paradas, reaperturas y comentarios.
  - Rechazar una reabierta o cerrarla sin resolver: el técnico la comprueba, la resuelve y el operador la cierra explicándolo.
  - Elegir un tipo de rechazo: el motivo ya lo explica.
  - Regenerar los datos de volumen.

## Transiciones

Los ocho estados se quedan. A las diez transiciones de `IncidentStatus` se añade una, `ASSIGNED → REJECTED`. Cambian estas acciones:

| Acción | Desde → hacia | Quién | Motivo | Condición |
|---|---|---|---|---|
| `REJECT` | `ASSIGNED → REJECTED` (nueva) | Operador | Obligatorio | Nunca se ha resuelto |
| `RETURN` (nueva) | `IN_PROGRESS → ASSIGNED` (ya existe) | El técnico que la empezó | Obligatorio | Solo desde en curso |
| `CLOSE` | `RESOLVED → CLOSED` (ya existe) | Operador | Pasa a obligatorio | Las de hoy |

Confirmar y el cierre por plazo no cambian.

## Qué puede hacer cada rol

Sustituye a las tablas de la spec 023. En **negrita**, lo que cambia. "Aporta" quiere decir que puede comentar y adjuntar.

**Ciudadano (la suya), operador y administrador**

| Estado | Ciudadano | Operador | Administrador |
|---|---|---|---|
| `REPORTED` | Ninguna · aporta | `VALIDATE`, `REJECT`, `REQUEST_INFO`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `VALIDATED` | Ninguna · aporta | `REJECT`, `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `ASSIGNED`, nunca resuelta | Ninguna · aporta | **`REJECT`**, `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `ASSIGNED`, resuelta alguna vez | Ninguna · aporta | `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `IN_PROGRESS` | Ninguna · aporta | `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `RESOLVED` | `REOPEN`, `CONFIRM` · aporta | `CLOSE` (**con motivo**), `REOPEN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `REOPENED` | Ninguna · aporta | `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `REJECTED` y `CLOSED` | Ninguna · no aporta | Ninguna · no aporta | Ninguna · no aporta |

**Técnico.** Depende también de la asignación activa:

| Estado | Asignación activa | Acciones | Aporta |
|---|---|---|---|
| `REPORTED` o `VALIDATED` | No tiene | 404 | 404 |
| `ASSIGNED` | A su departamento, sin elegir a nadie. **También la que él devolvió** | `START` | No |
| `ASSIGNED` | A él o a su equipo | `START` | Sí |
| `ASSIGNED` | A otro técnico o equipo de su departamento | Ninguna | No |
| `IN_PROGRESS` | La empezó él | `RESOLVE`, **`RETURN`** | Sí |
| `IN_PROGRESS` | La empezó otro | Ninguna | No |
| `RESOLVED` o `REOPENED` | La empezó él | Ninguna | Sí |
| `RESOLVED` o `REOPENED` | La empezó otro | Ninguna | No |
| `REJECTED` | No tiene: se rechazó antes de asignarla | 404 | 404 |
| **`REJECTED`** | **Cualquiera de su departamento: se rechazó ya asignada** | **Ninguna** | **No** |
| `CLOSED` | Cualquiera de su departamento | Ninguna | No |
| Cualquiera | De un departamento que no es suyo, aunque la empezara él | 404 | 404 |

## Quién ve el motivo y quién recibe el aviso

**El motivo, en el historial.** El administrador ve lo mismo que el operador, y el auditor lo lee en la auditoría.

| Acción | Ciudadano | Técnico | Operador | Nombre de quien lo hizo, al técnico |
|---|---|---|---|---|
| Rechazar una asignada | Sí | Sí | Sí | No |
| Devolver | No | Sí | Sí | Sí |
| Cerrar | Sí | Sí | Sí | No |

`StatusHistoryService` no cambia: decide por el estado de destino, y estas tres acciones llegan a estados que ya tienen su regla.

**Los avisos.** Ninguno lleva el motivo, que se lee en el detalle. Llega también el correo a quien lo tenga activado.

| Acción | Ciudadano | Personal |
|---|---|---|
| Rechazar una asignada | Sí, "está rechazada", como hoy | **Nuevo:** quien la tenía asignada. El técnico elegido; si no, cada miembro del equipo; si no, cada técnico del departamento |
| Devolver | Sí, "está asignada", como al reasignar en curso | **Nuevo:** el operador que la asignó. Ni el departamento ni quien la devuelve |
| Cerrar | Sí, "está cerrada", como hoy | Nadie |

## Decisiones de diseño

**Rechazar una asignada**

1. **`IncidentStatus` admite la transición y `ActionRules` pone la condición.** `incidents` no conoce el historial. `ActionRules` mira en `status_changes` si alguna vez llegó a `RESOLVED`. Si llegó, el botón no sale y la petición responde 409 `INVALID_STATUS_TRANSITION`.
2. **La asignación sigue activa**, como al resolver y al cerrar. Si se terminara, el técnico recibiría 404 al abrir su aviso y el panel perdería el departamento.

**Devolver**

3. **Termina la asignación activa y crea otra**, en la misma transacción. La nueva es del mismo departamento, sin técnico ni equipo, y conserva a `assignedBy`. Así queda guardado quién la empezó, y los avisos siguientes siguen llegando al operador.
4. **Solo desde en curso.** `ASSIGNED` también se alcanza desde validada y reabierta, así que mirar solo la tabla de transiciones dejaría a un técnico saltarse al operador. `ActionRules` exige `IN_PROGRESS`.
5. **No publica `IncidentAssigned`**, porque avisaría a todo el departamento. El panel no lo necesita: el departamento es el mismo, y el estado le llega con `IncidentStatusChanged`.
6. **Quien la devuelve puede volver a empezarla**, como cualquiera del departamento.
7. **Con un comentario o un archivo sin guardar, la web no deja devolver.** Pide guardarlo o descartarlo, como ya hace al resolver: después ya no podría enviarlo.

**Cerrar y confirmar**

8. **`:close` usa el mismo cuerpo que las demás acciones con motivo.** La etiqueta es "Qué has comprobado", y el formulario avisa: "Al cerrarla ya no se podrá reabrir".
9. **La tarjeta del ciudadano pregunta "¿Se ha arreglado?"**, con "Sí, está arreglada" y "No, reabrir". Al confirmar, en lugar de "¿Seguro?", lee "Se cerrará y ya no podrás reabrirla".
10. **En rechazada y cerrada, el ciudadano lee que puede crear otro aviso**, con el enlace.
11. **Debajo de cada campo se dice quién lo leerá:**

| Texto | Dónde |
|---|---|
| "Lo verá quien la reportó" | Pedir información, rechazar, resolver, cerrar, reabrir (operador) y los comentarios del personal |
| "Solo lo ve el personal" | Validar, asignar, devolver y cambiar la prioridad |
| "Lo verá el personal" | Reabrir y comentar, cuando escribe el ciudadano |

> Desde la spec [`frontend/023`](../../frontend/023-unir-y-separar-reportes/spec.md) (decisión 6), el primer texto es "Lo verán todas las personas que la hayan reportado": una incidencia puede venir de varios reportes.

**Auditoría**

12. **El texto deja de llevar los estados.** Queda "Departamento: 3. Motivo: …", o vacío si no hay nada que contar, como al empezar.
13. **`/audit-logs` enseña los estados con sus campos**, "Resuelta → Cerrada". El servidor manda el código, y la web lo traduce con las etiquetas que ya usa. Un código que no conoce se enseña tal cual.
14. **Devolver se audita como `INCIDENT_RETURNED`.** Con `INCIDENT_ASSIGNED` no se distinguiría de una reasignación.

**Las entradas antiguas no se modifican.** Se ven así:

| Entrada | Estados en español | Texto |
|---|---|---|
| Nueva | Sí | Solo el departamento, el motivo y lo demás |
| Con los campos de estado, anterior a este cambio | Sí | Repite los estados en inglés: "RESOLVED → CLOSED. Motivo: …" |
| Anterior a que existieran esos campos, o de los datos de volumen | No | Los estados, solo en inglés dentro del texto |
| Pedir información o reasignar sin empezar, nueva | No, porque el estado no cambia | El departamento y el motivo |

La web no recorta el texto antiguo: la auditoría enseña lo que se guardó.

## Si dos personas actúan a la vez

Cada acción bloquea la fila de la incidencia y comprueba después (**fiabilidad**). La primera se aplica y la segunda decide con el estado nuevo. Si la espera se agota, 409 `INCIDENT_LOCKED`.

| A la vez | Si gana la primera | Si gana la segunda |
|---|---|---|
| Rechazar y empezar | Rechazada. Empezar, 409 | En curso. Rechazar, 409 |
| Rechazar y reasignar | Rechazada. Reasignar, 409 | Reasignada, y después **rechazada**: las dos valen |
| Devolver y resolver, en dos pestañas | Asignada. Resolver, 409 | Resuelta. Devolver, 409 |
| Devolver y reasignar | Asignada al departamento, y después **reasignada**: las dos valen | Reasignada. Devolver, 409; si llega más tarde y ya es de otro departamento, 404 |
| Devolver dos veces | Se devuelve una vez. La segunda, 409 | Igual |
| Cerrar, y que el ciudadano reabra o confirme | Cerrada. La otra, 409 | Reabierta o cerrada. Cerrar, 409 |

**Se acepta:** un operador asigna y otro rechaza con la pantalla atrasada. El rechazo vale. El técnico y el ciudadano reciben el aviso.

## Justificación del diseño

| Decisión | Mejora | Coste |
|---|---|---|
| Rechazar solo si nunca se resolvió | Una resuelta no acaba contada como rechazada (**fiabilidad**) | Una consulta más en asignada, por el índice que ya existe (**rendimiento**) |
| Devolver crea otra asignación | Se conserva quién la empezó (**fiabilidad**) | Una fila más por devolución (**coste**) |
| La condición, en `ActionRules` | El botón y el permiso no se separan (**mantenibilidad**) | La regla de rechazar está en dos sitios: la transición y la condición |
| Avisos con eventos propios | `search` no recibe datos que no usa (**mantenibilidad**) | Dos eventos internos más |
| Los estados, en sus campos | Se traducen sin leer un texto (**mantenibilidad**) | Dos campos más en la respuesta |

**Descartado:**

| Alternativa | Por qué no |
|---|---|
| Terminar la asignación al rechazar | El técnico no podría abrir la incidencia de su aviso |
| Borrar el técnico de la asignación al devolver | Se perdería quién la empezó |
| Un código de error propio para "ya se resolvió" | El botón no sale, así que solo llega con la pantalla atrasada. La web ya ofrece "Actualizar incidencia" con el 409 actual |
| Motivo opcional al cerrar | El ciudadano seguiría sin saber qué se comprobó |
| Traducir los estados en el servidor | La web ya tiene las etiquetas |

## Criterios de aceptación

Cada criterio tiene al menos un test.

**Rechazar una asignada**

1. Dada una asignada que nunca se resolvió, cuando el operador la rechaza con motivo, entonces responde 200, pasa a `REJECTED` y la asignación sigue activa.
2. Dada una asignada que se resolvió alguna vez, entonces `available-actions` no trae `REJECT`. Si llega la petición, 409 `INVALID_STATUS_TRANSITION`, y no cambia nada.
3. Dada una en curso, resuelta o reabierta, cuando se rechaza, entonces 409.
4. Dada una rechazada ya asignada, entonces los técnicos del departamento la abren y ven el motivo, sin acciones y sin poder aportar.
5. Dada una rechazada ya asignada, entonces recibe un aviso quien la tenía: el técnico elegido, cada miembro del equipo o cada técnico del departamento. El ciudadano recibe el suyo. Con el evento repetido, ninguno se duplica.
6. Dada una rechazada antes de asignarla, entonces solo recibe aviso el ciudadano.

**Devolver**

7. Dada una en curso, cuando la devuelve con motivo quien la empezó, entonces responde 200 y pasa a `ASSIGNED`. La asignación anterior termina con su técnico. La nueva es del mismo departamento, sin técnico ni equipo, con el mismo `assignedBy`.
8. Dada una asignada, resuelta, reabierta, cerrada o rechazada que el técnico puede ver, cuando la devuelve, entonces 409. Si no puede verla, como una validada, 404.
9. Dado otro técnico del departamento, entonces 403. De otro departamento, 404. Otro rol, 403. Sin sesión, 401. Sin motivo, 422.
10. Dada una devuelta, entonces recibe un aviso el operador que la asignó, y ninguno los técnicos. Con el evento repetido, no se duplica.
11. Dada una devuelta dos veces, entonces el segundo aviso llega al mismo operador.
12. Dada una devuelta, entonces quien la devolvió no puede aportar ni resolver, y puede volver a empezarla.
13. Dada una devuelta, entonces el historial enseña el motivo a técnico, operador y administrador, y no al ciudadano.

**Cerrar**

14. Dada una resuelta, cuando el operador la cierra con motivo, entonces pasa a `CLOSED` y el ciudadano lee el motivo.
15. Dado un cierre con el motivo vacío, entonces 422 `VALIDATION_ERROR`. Sin cuerpo, 400 `MALFORMED_REQUEST`. No cambia nada.
16. Dados la confirmación del ciudadano y el cierre por plazo, entonces funcionan como antes.

**A la vez**

17. Dada cada fila de "Si dos personas actúan a la vez", entonces el resultado es el de la tabla y queda una sola asignación activa.

**Reglas y auditoría**

18. Dada cada fila de las dos tablas de acciones, entonces `available-actions` devuelve exactamente esas acciones, y el servidor acepta esas y ninguna más.
19. Dada cualquier acción nueva del ciclo de vida, entonces el texto de la auditoría no lleva los estados, y sus campos sí, si el estado cambia.
20. Dado `GET /audit-logs`, entonces cada entrada trae `fromStatus` y `toStatus`, nulos si no los tiene.
21. Dadas las entradas de la tabla de antiguas y nuevas, entonces la pantalla las enseña como dice la tabla.
22. Dada una devolución, entonces la auditoría guarda `INCIDENT_RETURNED`, y la pantalla pone "Incidencia devuelta".

**Panel y datos**

23. Dada una rechazada ya asignada, entonces `incident_facts` la tiene como `REJECTED` y conserva el departamento. Dada una devuelta, como `ASSIGNED` y con el mismo departamento.
24. Dado `verify.sql`, entonces acepta un rechazo de una asignada y una devolución hecha por un técnico, y sigue rechazando que un técnico asigne una validada.
25. Dado el script de la demo, entonces todos sus cierres llevan motivo.

**Web**

26. Dado un técnico que puede devolver, entonces ve "Devolver" en su ficha. Con un comentario o un archivo sin guardar, se le pide guardarlo o descartarlo, y no se envía nada.
27. Dado el formulario de cerrar, entonces pide qué se ha comprobado y avisa de que ya no se podrá reabrir.
28. Dada la tarjeta del ciudadano, entonces pregunta "¿Se ha arreglado?", con "Sí, está arreglada" y "No, reabrir".
29. Dado un ciudadano en una rechazada o cerrada, entonces lee que puede crear otro aviso. El personal no lo ve.
30. Dado cada campo de la decisión 11, entonces debajo pone quién lo leerá.
31. Dado un ciudadano que pulsa "Sí, está arreglada", entonces lee "Se cerrará y ya no podrás reabrirla" antes de confirmar. Si cancela, no se envía nada.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:return` (nueva) | `TECHNICIAN` que la empezó | `StatusChangeRequest` | 200 `IncidentResponse` | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION` o `INCIDENT_LOCKED`, 422 `VALIDATION_ERROR` |
| POST | `/api/v1/incidents/{id}:close` | `OPERATOR` | Antes, sin cuerpo. Ahora, `StatusChangeRequest` | Igual | Se añade 422 `VALIDATION_ERROR` |
| POST | `/api/v1/incidents/{id}:reject` | `OPERATOR` | Igual | Igual | Iguales. Ahora vale también desde `ASSIGNED` |
| GET | `/api/v1/incidents/{id}/available-actions` | Igual | Igual | `actions` puede traer `RETURN` | Iguales |
| GET | `/api/v1/audit-logs` | Igual | Igual | Se añaden `fromStatus` y `toStatus` | Iguales |

```java
record StatusChangeRequest(String reason) {}   // ya existe: obligatorio, hasta 2000 caracteres

record AuditLogEntryResponse(Long id, Instant occurredAt, Long actorId, String actorName, String action,
                             String resourceType, Long resourceId, String detail,
                             String fromStatus, String toStatus) {}   // nulos si el estado no cambia
```

`fromStatus` y `toStatus` son texto: `identity` no puede depender de `incidents`.

**Por qué sigue en v1.** Lo único que rompe el contrato es el motivo obligatorio de `:close`. Lo demás se añade. El único cliente de esa ruta, además del script de la demo, es la web del mismo repositorio, y los tres cambian en la misma PR. Una v2 obligaría a mantener dos cierres, y uno de ellos seguiría sin explicar nada. Una pestaña abierta desde antes del despliegue recibe 400 al cerrar, y funciona al recargar.

## Eventos (ADR-0004)

- Publica `IncidentStatusChanged` y `AuditableAction`, sin cambios de forma, en las tres acciones.
- Publica dos eventos internos nuevos, en `lifecycle.notification`, junto a `AssignmentWithdrawn`:

```java
record AssignedIncidentRejected(Long incidentId, Long departmentId, Long designatedTechnicianId,
                                Long designatedTeamId, Instant occurredAt) {}
record IncidentReturned(Long incidentId, Long assignedBy, Instant occurredAt) {}
```

- Los consume `NotificationListener`. Cada uno tiene su clave de evento, así que repetirlo no duplica el aviso (**Idempotent Consumer**).

## Datos (ADR-0005)

Sin migración. Los estados son los mismos, `status_changes.reason` ya existe y `audit_logs` ya tiene las dos columnas.

## Impacto en otros módulos

| Bloque | Qué cambia | Quién lo revisa |
|---|---|---|
| `incidents` | `IncidentStatus`: `ASSIGNED` admite `REJECTED`. `IncidentStatusTest` pasa de 10 a 11 transiciones. Un caso de `IncidentServiceTest` usa justo esa como ejemplo de prohibida, y necesita otra | @fernan92005 |
| `incidents`, datos | `VolumeDataIntegrationTest` cierra sin motivo, y comprueba las reglas nuevas de `verify.sql` | @fernan92005 |
| `search`, panel de operación | Ningún código. Un test comprueba el criterio 23 | @Javier-Hernando |
| `identity`, auditoría | `AuditLogEntryResponse`, `AuditLogPage` y `adminMessages.ts` | @IgnacioUMA |
| `frontend`, base | `TextField` admite un texto de ayuda debajo del campo | @IgnacioUMA |
| `frontend`, detalle de la incidencia | La ficha de intervención, los comentarios y el aviso de rechazada o cerrada | @juanjosolerg |

**Qué se nota en el panel de operación:**

- Una asignada que se rechaza sale de "en resolución" y cuenta como rechazada, con su departamento. Ya no cuenta como resuelta.
- Una devuelta sigue en "en resolución".
- Las fechas de resolución y cierre no cambian: una rechazada nunca se ha resuelto.
- El filtro por departamento de la bandeja ya incluye las rechazadas con asignación activa.

**En los scripts:**

| Fichero | Cambio |
|---|---|
| `scripts/demo-data` | El cierre lleva motivo, con sus textos |
| `scripts/volume-data/sql/verify.sql` | Regla 1: acepta `ASSIGNED → REJECTED` e `IN_PROGRESS → ASSIGNED`, que ya faltaba. Regla 5: de `IN_PROGRESS` a `ASSIGNED` puede pasarla también un técnico |
| `scripts/volume-data/sql/60-audit-logs.sql` | Solo el comentario: sus textos llevan los estados en inglés, como las entradas antiguas |

Los datos de volumen no se regeneran: siguen cumpliendo las reglas. `scripts/audit-compare` y el servicio de auditoría no cambian. El servicio admite cualquier código de acción, y las dos copias guardan el mismo texto.

## Qué deja de valer de otras specs

Cada spec lleva una nota con fecha que enlaza a esta. Su texto no se cambia.

| Spec | Qué decía | Ahora |
|---|---|---|
| [001](../001-cambios-de-estado/spec.md) | Decisión 3 y tabla de transiciones: se rechaza solo desde `REPORTED` y `VALIDATED` | También desde `ASSIGNED`, si nunca se resolvió |
| [001](../001-cambios-de-estado/spec.md) | Decisión 8a: entre empezar y resolver no hay otra acción | Existe `:return` |
| [001](../001-cambios-de-estado/spec.md) | Tabla y contrato: `:close` no lleva motivo | Es obligatorio |
| [002](../002-asignacion/plan.md) (plan) | La tabla de textos de la auditoría empieza por los dos estados | Van solo en sus campos |
| [006](../006-cierre-por-plazo/plan.md) (plan) | El texto de la auditoría del cierre por plazo empieza por los estados | Solo el motivo |
| [016](../016-confirmacion-del-ciudadano/spec.md) | Decisión 7: el texto de la auditoría lleva los estados | Solo el motivo |
| [016](../016-confirmacion-del-ciudadano/spec.md) | Decisión 9 y criterio 13: "¿Sigue igual?", "Sí, está resuelta" y "¿Seguro?" | "¿Se ha arreglado?", "Sí, está arreglada", "No, reabrir" y "Se cerrará y ya no podrás reabrirla" |
| [016](../016-confirmacion-del-ciudadano/spec.md) | Contrato: `:close` sin cuerpo | Lleva motivo |
| [018](../018-reasignar-en-curso/spec.md) | Fuera de alcance: que el técnico la devuelva | Existe `:return` |
| [018](../018-reasignar-en-curso/spec.md) | Decisión 2: solo `:assign` lleva a `ASSIGNED` | También `:return`, solo desde en curso |
| [018](../018-reasignar-en-curso/spec.md) | Decisión 9 y criterio 19: el estado de origen va en el texto de la auditoría | Va en `fromStatus` |
| [020](../020-servicio-auditoria-minimo/spec.md) | El ejemplo de texto empieza por los dos estados | Van solo en sus campos |
| [023](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) | Las dos tablas de acciones | Las de esta spec |
| [023](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) | Una rechazada es siempre 404 para el técnico | La ve, si se rechazó ya asignada a su departamento |
| [incidents/002](../../incidents/002-api-cambio-estado/spec.md) | Tabla y criterio 1: las transiciones permitidas | Una más, `ASSIGNED → REJECTED` |
| [frontend/002](../../frontend/002-acciones-del-personal/spec.md) | Decisión 5 y criterio 2: cerrar pide "¿Seguro?", sin motivo | Pide el motivo |
| [frontend/008](../../frontend/008-pantallas-de-administracion/spec.md) | Una entrada de la auditoría enseña la acción, el recurso, la persona y el texto | También los dos estados, si los tiene |
| [frontend/015](../../frontend/015-ficha-de-intervencion-tecnica/spec.md) | La ficha solo permite resolver | También devolver |

## Deuda

Se abre **D-L26**: repetir una asignación porque se perdió la respuesta deja dos filas y dos avisos. Se acepta porque la última asignación es la correcta. Se resuelve con `Idempotency-Key` ([ADR-0026](../../../architecture/adrs/0026-repetir-operaciones-con-idempotency-key.md)).

## Supuestos

- `[CONFIRMADO]` Las reglas de rechazar, devolver, cerrar y confirmar están decididas.
- `[CONFIRMADO]` "Quien la tenía asignada" son los mismos que recibieron el aviso de la asignación, también si fue a todo el departamento.
- `[CONFIRMADO]` Al devolver, el ciudadano recibe el aviso de "asignada", como al reasignar en curso.
- `[CONFIRMADO]` "Lo verá el personal", para lo que escribe el ciudadano: "Lo verá quien la reportó" no tendría sentido para él.

## Preguntas abiertas

Ninguna que bloquee el plan.
