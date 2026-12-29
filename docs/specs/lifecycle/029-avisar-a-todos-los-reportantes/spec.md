---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF02, RF06, RF12, RF14]
autor: Jose Javier
fecha: 2026-12-28
---

# 029 · Avisar a todos los reportantes

Issue: [#385](https://github.com/josejavigb/urbanpulse-/issues/385) · Modelo: [ADR-0029](../../../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md) y spec [`incidents/018`](../../incidents/018-reportes-e-incidencia-operativa/spec.md)

## Objetivo

Que cada ciudadano siga su incidencia desde su propio reporte cuando el ayuntamiento la une con otras o la separa: recibe los avisos, la confirma o la reabre y ve su historial, sin saber quiénes son los demás.

Hoy `lifecycle` supone un solo reportante por incidencia y usa el id de la URL tal cual. Con dos reportes unidos:

- Solo se avisa a uno de los ciudadanos.
- El otro no puede confirmar ni reabrir, y ve el historial de una incidencia que ya no se tramita.
- Lo que uno escribe puede llegar al otro.

**En los ejemplos,** Ana tiene el reporte 101 y Luis el 102. Los dos están unidos en la incidencia 101. El *reporte* es lo que envió cada ciudadano, y la *incidencia*, lo que tramita el personal.

## Alcance

- Incluye:
  - Resolver el id en confirmar, reabrir, `available-actions` y los tres historiales.
  - Los avisos al ciudadano, uno por persona, y el aviso de la separación.
  - Rechazar la petición de información en una incidencia absorbida.
  - Que nada de un reportante llegue a otro por `lifecycle`.
  - Dos cambios pequeños en la fachada de `incidents` (ver "Impacto").
- Fuera de alcance:
  - El servicio de auditoría.
  - Las pantallas de unir y separar (#390) y el endpoint `:merge` de `search`.
  - Avisar al ciudadano de que su reporte se ha unido a otro.

## Decisiones de diseño

1. **El ciudadano entra con el id de su reporte, y `lifecycle` lo traduce con `currentIncidentIdOf`.** Para el personal es el mismo id, y una absorbida da 404.
2. **Para cambiar algo se resuelve, se bloquea y se vuelve a resolver.** Si entre medias el reporte ha pasado a otra incidencia, responde 409 `INCIDENT_LOCKED`, que la web ya muestra como "Otra persona ha cambiado la incidencia". No se reintenta solo: el ciudadano decidió viendo otra incidencia. Se aplica a confirmar, reabrir y pedir información.
3. **Confirmar y reabrir devuelven el reporte de quien lo pide.** Hoy devuelven la incidencia, con el título, el texto, la ubicación y el `reporterId` de otro ciudadano.
4. **Los avisos se reparten con `reportsOf`: uno por persona y evento.** Cada uno lleva el id y el título del reporte de quien lo recibe. Si una persona tiene dos reportes en la misma incidencia, recibe un aviso, con el enlace al de menor id.
5. **Repetir un evento no duplica avisos** (**Idempotent Consumer**). Ya lo garantiza la clave única (`event_key`, `recipient_id`), que no cambia.
6. **Quién es "la persona que reportó" lo dice el rol.** En el historial, un cambio hecho por un `CITIZEN` sale como `REPORTER`, sin nombre. Compararlo con los reportantes vigentes fallaría al separar: quien ya no está saldría como personal, y el operador vería su nombre.
7. **El motivo que escribe un ciudadano no se envía a otro** (**minimización de datos**). Es texto libre y puede llevar datos personales. Lo siguen viendo su autor y el personal.
8. **El aviso de la separación explica el cambio sin hablar de los demás** ni llevar el motivo del operador. Va solo a quien presentó el reporte separado.
9. **La incidencia separada empieza sin historial.** El DD-004 proponía una primera entrada con el motivo. No se crea: el evento no trae el motivo (D-38 de `incidents`), y un cambio de `REPORTED` a `REPORTED` es, en este módulo, una petición de información.

**Trade-offs**

| Decisión | Mejora | Coste |
|---|---|---|
| Resolver otra vez con la fila bloqueada | Nadie confirma ni reabre una incidencia que ya no es la de su reporte (**fiabilidad**) | Una consulta más en tres acciones (**rendimiento**) |
| Decidir por el rol quién es el reportante | Nadie ve el nombre de un ciudadano, tampoco tras separar (**seguridad**) | Una consulta por persona distinta de la página, también para el ciudadano (**rendimiento**) |
| Leer los reportantes al crear el aviso | Los eventos y las tablas no cambian (**mantenibilidad**) | Si se une o se separa justo antes, el aviso va a los reportantes de ese momento (D-L27) (**fiabilidad**) |

**Descartado**

| Alternativa | Por qué no |
|---|---|
| Guardar los destinatarios en el evento | Cambia un evento que usan otros módulos, para un caso de segundos |
| Reintentar solo si cambia la incidencia | Aplicaría la decisión a otra que el ciudadano no ha visto |
| Una tabla de destinatarios | `reportsOf` y la clave única ya lo resuelven |

## Los avisos, uno a uno

| Cuando | Quién lo recibe | Enlace y título |
|---|---|---|
| Cambia el estado | Todos los reportantes, menos quien hizo el cambio | Su reporte |
| Un operador pide información | Todos los reportantes | Su reporte |
| Se acerca el cierre automático | Todos los reportantes | Su reporte |
| Se separa un reporte | Quien lo presentó | Su reporte |
| Un ciudadano comenta tras una petición de información | El operador que la pidió, responda quien responda | La incidencia |
| Asignar, retirar, devolver y rechazar una asignada | El personal, como hasta ahora | La incidencia |

- **Correo:** cada destinatario lo recibe si lo tiene activado. Lleva el mismo texto que su aviso y, como hasta ahora, ningún enlace.
- **Texto de la separación:** «Tu incidencia «{título}» se tramita ahora por separado y vuelve a estar registrada. La revisaremos de nuevo.»

## Qué ve cada ciudadano de los demás

| Dato | Hoy | Con esta spec |
|---|---|---|
| Quién confirmó o reabrió, si fue otro reportante | "El personal", que es falso | "Persona que reportó", sin nombre |
| El motivo de otro reportante al reabrir | Lo ve | No llega |
| El `incidentId` de cada cambio del historial | El de la incidencia, que puede ser el reporte de otro | El de su reporte |
| El título en los avisos | El de la incidencia, que puede haber escrito otro | El de su reporte |
| La respuesta de confirmar y reabrir | Los datos de otro ciudadano | Los de su reporte |

Lo que escribe el personal (peticiones de información, notas de resolución y motivos de rechazo y cierre) lo ven todos los reportantes, como ya decide la spec `incidents/018`.

## Criterios de aceptación

**Resolver el id**

1. Dados Ana y Luis unidos en la 101, en `RESOLVED`, cuando Luis confirma o reabre desde el 102, entonces cambia la 101 y la respuesta trae su reporte (id 102, su título y su texto) con el estado nuevo. Ana también puede desde el 101.
2. Dada esa unión, cuando Luis pide `available-actions` o el historial de estados del 102, entonces recibe las acciones y los cambios de la 101.
3. Dado un reporte ajeno, cuando un ciudadano confirma, reabre o pide el historial o las acciones, entonces 404 `INCIDENT_NOT_FOUND`.
4. Dado el personal, cuando usa el id de una incidencia vigente, entonces los tres historiales y las acciones responden como antes. Con el de una absorbida, 404 `INCIDENT_NOT_FOUND`.
5. Dada una separación del 101 en curso, cuando Ana confirma o reabre a la vez y la separación termina antes, entonces recibe 409 `INCIDENT_LOCKED` y no cambia ninguna de las dos incidencias.
6. Dada una incidencia absorbida, cuando un operador pide información sobre ella, entonces 404 `INCIDENT_NOT_FOUND`, sin cambio, aviso ni auditoría. Igual si la unión termina mientras la petición espera el bloqueo.

**Avisos**

7. Dados Ana y Luis unidos, cuando el personal cambia el estado, entonces cada uno recibe un aviso con el id y el título de su propio reporte.
8. Dada esa unión, cuando confirma o reabre Luis, entonces Ana recibe el aviso del estado nuevo, sin decir quién lo hizo, y Luis ninguno. Si se cierra por plazo, lo reciben los dos.
9. Dada una petición de información, entonces la reciben los dos. Cuando cualquiera de ellos comenta, el operador que la hizo recibe un aviso. Si comenta el personal, no hay aviso.
10. Dada una incidencia resuelta a la que le quedan los días de aviso, entonces los dos reciben el aviso previo al cierre, una sola vez por resolución. Quien se une después lo recibe en la siguiente ejecución.
11. Dada una persona con dos reportes en la misma incidencia, entonces recibe un solo aviso por evento, con el enlace al de menor id.
12. Dado cualquiera de estos eventos entregado dos veces, entonces nadie tiene dos avisos ni dos correos.
13. Dado que solo Luis tiene activado el correo, entonces los dos reciben el aviso en la app y solo Luis el correo, con el título de su reporte.

**Separar**

14. Dado el reporte de Ana separado de la 101, entonces ella recibe un aviso con el texto de esta spec y el enlace al 101, y Luis ninguno. El aviso no lleva el motivo del operador ni menciona otros reportes.
15. Después de separar, cuando cambia el estado de la incidencia nueva, entonces solo se avisa a Ana. Cuando cambia la de origen, solo a Luis.
16. Después de separar, cuando Ana pide su historial, entonces solo ve los cambios de la incidencia nueva, que empieza sin ninguno.

**Privacidad**

17. Dado un cambio hecho por Luis, cuando Ana pide el historial, entonces el tipo es `REPORTER`, sin nombre, rol ni motivo, y el `incidentId` es el suyo. Luis lo ve como `SELF`, con su motivo.
18. Dado un cambio hecho por Ana antes de separarse, cuando el personal o Luis piden el historial de la de origen, entonces sale como `REPORTER`, sin nombre. El personal que ya veía el motivo lo sigue viendo.
19. Dados Ana y Luis con textos distintos, cuando se recorren las respuestas y los avisos de Ana en los criterios 1, 2, 7 a 9 y 17, entonces ninguno contiene el id de usuario, el título, el texto ni el motivo de Luis, y al revés.

## Contrato (ADR-0008)

No hay rutas, campos ni códigos de error nuevos. Cambian estos valores:

| Ruta | Cambio |
|---|---|
| `POST /incidents/{id}:confirm` y `:reopen` | El ciudadano recibe su reporte, no la incidencia. El operador, el detalle que ya conoce, con `reportCount` |
| `GET /incidents/{id}/status-changes` | `incidentId` es el de la petición |
| `GET /notifications` | Para el ciudadano, `incidentId` es el de su reporte |

## Eventos (ADR-0004)

- **Publica:** nada nuevo.
- **Consume:** `IncidentReportSplit`, de `incidents`. Clave del aviso: `IncidentReportSplit:{newIncidentId}`.

## Datos (ADR-0005)

Sin migración. Los avisos ya guardados siguen valiendo: el id de un reporte es el de la incidencia con la que nació.

## Impacto en otros módulos

- **`incidents` (@fernan92005):**
  - `currentIncidentIdOf` tiene que leer el reporte siempre de la base de datos. Hoy, la segunda llamada de una misma transacción devuelve el reporte que ya estaba en memoria, y volver a resolver no detecta nada.
  - `IncidentReport` gana `title`, para que el aviso no lleve el título de otro. Cambia el criterio 17 de la spec 018, que solo daba los dos ids. El título solo se envía a su autor.
- **`search` (@Javier-Hernando):** nada que cambiar. `:merge` puede entrar en cuanto esta spec esté en `develop`.
- **frontend:** sin cambios. Ya admite un cambio sin motivo, la etiqueta "Persona que reportó" y el 409.

## Deuda técnica

| Deuda | Al terminar |
|---|---|
| D-35 (`incidents`) | **Cerrada.** Esta spec cubre todo lo que enumera |
| D-L18 (`lifecycle`) | **Sigue abierta hasta que exista `:merge`.** Se actualiza: se resuelve uniendo, sin campo nuevo en el rechazo. Hasta entonces el operador solo puede rechazar con texto libre |
| D-L27 (`lifecycle`), nueva | **Abierta.** Los avisos y las respuestas siguen a la incidencia de ese momento. Si se une justo después de un cambio, el reportante de la absorbida puede no recibir ese aviso. Si había una petición de información pendiente en la absorbida, la respuesta no avisa al operador. El estado y el comentario sí se ven en el detalle |

## Supuestos

- `[CONFIRMADO]` Cualquier reportante vinculado puede confirmar o reabrir, y ve el historial completo de la incidencia vigente (spec `incidents/018`, preguntas 1 y 4).
- `[CONFIRMADO]` Solo un `CITIZEN` da de alta reportes, y cada usuario tiene un único rol.
- `[INFERIDO]` Que Ana vea "Persona que reportó" en algo que no hizo le deja deducir que hay otro reporte, pero no de quién es.

## Preguntas abiertas

Ninguna que impida empezar. Los dos cambios en `incidents` los revisa su dueño.
