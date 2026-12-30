---
estado: borrador
modulo: urbancontext
rf: [RF21, RF22, RF23, RF24, RF26]
autor: Juanjo
fecha: 2026-12-26
---

# 014 · Entrega durable del contexto e identidad tras unión/separación

Refs #243/#197, DD-002, ADR-0023/0024/0029 aceptados y spec incidents/018.
Segunda y última spec nueva prevista tras 012: agrupa recepción idempotente,
respuesta/foto, autenticación, integración del monolito y distritos. Borrador
para revisión; no autoriza modificar contratos compartidos.

## Objetivo y alcance

Resolver el contexto de nuevas altas sin bloquearlas ni perder la foto original
al unir/separar reportes. Los proveedores se consultan por 013 en segundo plano;
la resolución usa su base propia. Reutiliza el registro de publicaciones y el
cliente común, sin otro runner, broker o mecanismo de reintentos paralelo.

Fuera: RF04, relleno retrospectivo de incidencias anteriores y cambios en las
reglas de unión, permisos, avisos o historial de otros bloques. No se eliminan
contextos ya existentes al posponer el relleno; se conserva ausencia explícita
en los que no tengan foto. La deuda se registra en D-UC5.

## Identidad confirmada por Fernando en #243 (27/12)

- La foto permanece vinculada al id original de incidencia, que coincide con
  el id del reporte. No se mueve ni reescribe al unir.
- El detalle operativo unido muestra la foto de la incidencia superviviente.
- Al separar, la operativa nueva muestra la foto del reporte separado; el
  evento propuesto `IncidentReportSplit` lleva reportId/newIncidentId/newUuid.
  P5 guarda newIncidentId → reportId aunque aún no exista la foto; la resuelve
  al leer. No consulta tablas ni repositorios de incidents para esa referencia.
  Si no existe foto, representa ausencia: nunca hereda la del superviviente.
- Los Long son referencias **internas del monolito**. No salen en el sobre
  externo ni se crea un UUID de reporte: la identidad entre servicios sigue
  siendo la UUID operativa y la identidad durable del evento (ADR-0023).
- F-A/F-B y su punto/instante/procedencia/selección histórica no se colapsan
  mediante idOf(uuid absorbida). La nueva operativa necesita su UUID para
  auditoría, separada del origen inmutable de la foto.

[CONFIRMADO] Fernando ha resuelto referencia tras split, foto ausente, eventos
desordenados y conservación de la foto degradada sin cambios esta entrega.
Javier confirma que search no consume fotos y acepta esa decisión. No se vuelve
a pedir ese acuerdo. Fotos F-A/F-B son las instantáneas de cada reporte original,
con sus propios punto/instante/procedencia y selección histórica, no dos fuentes
intercambiables. Actualizarlas retroactivamente queda aplazado como D-UC6.
Los eventos de #407 están integrados en develop117c0dc9 (head revisado e5cd66ee):
IncidentsMerged(survivorId/survivorUuid,absorbedId/absorbedUuid,actorId,occurredAt)
y IncidentReportSplit(originId/originUuid,newIncidentId/newUuid,reportId,
reporterId,actorId,occurredAt). Son eventos internos del monolito, no el sobre
HTTP externo. Split NO publica IncidentCreated. P5 revisó el contrato y ejecutó
41 tests de P2/modularidad, sin afirmar implementado el consumidor de 014.
Se persistirá referencia aunque llegue antes que la foto. No usar idOf(UUID
absorbida), que redirige, para reidentificar historia. La corrección de D-39
fue verificada/aprobada desde P5 con29tests de unión/split y26 de auditoría UI.
El complemento lifecycle/D-35 sigue siendo tarea de P3 antes del endpoint de
unión de search. Los eventos ya están disponibles; eso no implementa por sí
solo el consumidor014 ni cierra su aprobación/contratos pendientes.

## Contrato definitivo propuesto para aprobación

| Método | Ruta | Acceso | Petición | Respuesta / errores |
|---|---|---|---|---|
| POST | `/internal/v1/context-resolutions` | clave de servicio, red interna | EventEnvelope de contexto, sin actor personal ni Long | 201 nuevo / 200 repetido, resultado reproducible; 400 sintaxis, 401/403 clave, 409 reutilización incompatible, 422 validación, 5xx transitorio |
| GET | `/internal/v1/districts` | clave de servicio, red interna | pageSize 1–100 y pageToken | página por id externo y versión; 400 cursor, 422 límites; sincronización fuera de una petición de usuario |

Las rutas proceden de DD-002; DTO «Respuesta de resolución» versión1 y recibos
sin purga, confirmados por Fernando. El plan traduce esos datos a records
sin ampliar su contenido. Para POST
se conserva 201/200 de ADR-0023, sin aceptar por accidente el 200/200 del ejemplo
histórico de DD-002. El X-Request-ID no forma parte de la identidad de entrega.

**Conforme por Fernando y Nacho (28/12, revisión de #402):** `ServiceDeliveryClient.deliver` solo
devuelve el estado de entrega, no el cuerpo de resolución. El monolito necesita
el resultado para guardar la foto en su transacción. Se propone ampliar el
cliente común con un **método nuevo** (`deliverAndRead`, ya integrado en #417)
para leer una respuesta tipada. `deliver` no cambia: auditoría y sus consumidores
conservan firma/comportamiento. El nuevo método reutiliza clasificación de
errores, circuito, reintentos y failed_events. Nacho implementa la ampliación
en su módulo/spec; P5 no modifica shared.delivery. Condiciones confirmadas:
2xx cuyo cuerpo no puede leerse se conserva en failed_events, sin reintento
infinito, y límite máximo de respuesta. DTO/versión y valor del límite se
quedan fijados en DD-002v1/256KiB; el cliente común es genérico para
no depender de clases P5. Un callback requeriría su propio diseño
de entrega durable y no se da por existente.

La instantánea externa declarará únicamente rutas implementadas. Las rutas
actuales del monolito siguen con permisos reales y RS256; la clave interna no
habilita acceso a una API pública de usuario. La verificación RS256 solo se
incorpora al servicio si el contrato aprobado introduce tal API, no por recibir
eventos internos con clave de servicio.

## Criterios de aceptación y pruebas previstas

1. Dada un alta confirmada, cuando cae el servicio antes/durante/después de
   resolver, entonces el alta no espera y la publicación se recupera sin otra
   foto ni selección perdida. Tests PostgreSQL/outbox y pérdida de respuesta.
2. Dado eventId y contenido idénticos, cuando se repite incluso en paralelo,
   entonces se devuelve la respuesta persistida sin recalcular con fuentes
   nuevas. Otro contenido con el mismo eventId se rechaza; tests de huella,
   transacción, reinicio y concurrencia.
3. Dadas F-A y F-B, cuando se une y se separa un reporte, entonces se conservan
   sus fotos originales y el detalle operativo usa la referencia acordada.
   Tests con UUID distinta de la nueva operativa, selección histórica, foto
   ausente, eventos desordenados y reentrega; no leer bases ajenas.
4. Dada una foto ya aceptada, cuando llegan nuevas fuentes o un resultado
   tardío, entonces no se sobrescribe silenciosamente ni se altera la selección.
   Tests de orden e inmutabilidad: actualizar fotos degradadas queda aplazado
   como D-UC6. Una referencia cuyo origen aún no llegó puede resolverse después;
   eso no autoriza reescribir una foto ya aceptada.
5. Dado el catálogo de distritos versionado, cuando se sincroniza/reinicia o
   cae el servicio, entonces search conserva conjuntos 0/1/N y su fachada
   acotada; tests de paginación, sustitución coherente y última copia válida.
6. Dada una clave incorrecta o una ruta codificada/equivalente, cuando se intenta
   la entrega, entonces se deniega sin filtración. Tests con el patrón corregido
   de #387; 401/403 permanecen pendientes y alertan, no se pierden en failed_events.
7. Dado el despliegue final, cuando se valida #389, entonces health/métricas,
   pendientes/edad de entregas y recuperación reflejan todos los servicios
   realmente activos; no se obtiene outbox cero desactivando consumidores.
8. Dada una incidencia antigua sin contexto, cuando se despliega este incremento,
   entonces no se inicia un relleno no aprobado ni se inventa una foto histórica;
   el contrato de lectura representa la ausencia.

## Distritos: respuesta confirmada de Javier

P5 publicará en el monolito un evento público al cambiar el conjunto de distritos:
`incidentId`, conjunto completo `districtIds` y `occurredAt`. Vacío significa sin
distrito. Nombre propuesto `IncidentDistrictsChanged`; DTO/nombre exacto se
cerrarán en el plan sin alterar esa semántica. El consumidor de Javier usa
`IncidentFactWriter.districts`, reemplaza el conjunto solo por un evento más
nuevo y tolera repetidos/desorden; P5 no modifica sus tablas ni cierra su D-S3.
El instante representa el cambio de la proyección, no la fecha de ingesta del
proveedor. Tests: 0/1/N, conjunto vacío, repetición y orden inverso.

Search elimina la operativa absorbida con `IncidentsMerged` y da de alta la
separada con `IncidentReportSplit`, sin distrito hasta ese evento. Su relleno
sigue usando `filterIncidentIdsByDistrict`; no necesita leer tablas de P5.
La paginación/copia mínima del catálogo externo aún requiere conformidad de
Nacho; esta respuesta de Javier cierra el contrato de notificación, no inventa
el transporte ni da por implementadas las fachadas remotas.

## Datos e impacto

Base externa: migraciones nuevas de recibos/resultados con eventId único y
huella, identidad UUID, versión y contenido reproducible; sin purga automática
de recibos, por confirmación de Fernando en #402.
Monolito: referencia interna separada del origen de la foto si resulta necesaria,
con migración **nueva** de P5, nunca alterando migraciones ya integradas.

P5 mantiene el consumidor/proyección/selección y sus pruebas. Nacho revisa el
cliente común, sincronización y operación; Fernando, contrato/eventos de P2;
Javier, detalle y consumo distritos; José, coexistencia con auditoría. Cualquier
cambio compartido se declarará por fichero en el plan. No cambiar sus módulos
de producción sin acuerdo, ni usar repositorios internos.

## Acuerdos confirmados y aprobación previa al plan

Actualización30/12: #417 está integrada; se utiliza `deliverAndRead`/`DeliveryReply<T>`
sin otro transporte. P5 confirma **256KiB** como límite defensivo inicial
(sin geometrías completas ni binarios, candidatos≤20). No es un límite del
catálogo municipal. Un2xx ilegible/excesivo va a failed_events sin reintento
infinito; el consumidor deberá validar también campos obligatorios del DTO.
El replay genérico usa deliver y descarta la respuesta: **no recupera la foto
local**. Fernando acepta expresamente esa degradación para esta entrega en
su último comentario de #402; se registra como D-UC7. No se afirma recuperación
de foto mediante replay genérico. P5 no añade transporte/callback ni escribe
desde el reenviador común. La recuperación de fallos transitorios/commit por
el consumidor tipado y la entrega al menos una vez sí siguen siendo obligatorias.

1. **Confirmado por Fernando:** DTO de la sección «Respuesta de resolución» de
   DD-002, `contextSchemaVersion=1`; recibos sin purga automática. El contenido procede de la sección
   «Respuesta de resolución» de DD-002: UUID, versión, punto/instante originales,
   fechas/procedencia/calidad, territorios, candidatos acotados y weather opcional;
   sin Long internos. El plan detallará los records/tipos anidados sin ampliar
   ese contenido ni cambiar el sobre común unilateralmente.
2. **Confirmado por Fernando:** copia mínima paginada id/nombre/versión y sincronización de
   distritos antes de retirar datos locales, conservando ADR-0015 y 0/1/N.
   Javier ya confirmó el evento de conjunto completo descrito arriba.
3. **Aprobación humana pendiente:** spec completa y plan adjunto antes de build.
   No se vuelven a preguntar los acuerdos anteriores. El plan es propuesta
   no ejecutable todavía, sin modificar shared.delivery ni módulos ajenos.

Relleno retrospectivo aplazado (D-UC5) y revisión de fotos degradadas aplazada
(D-UC6), por decisión de Fernando compatible con P5. No son preguntas abiertas
ni funcionalidades completadas. Se conservan todos los datos existentes.
