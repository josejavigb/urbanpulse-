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

## Identidad propuesta por Fernando en #391

- La foto permanece vinculada al id original de incidencia, que coincide con
  el id del reporte. No se mueve ni reescribe al unir.
- El detalle operativo unido muestra la foto de la incidencia superviviente.
- Al separar, la operativa nueva muestra la foto del reporte separado; el
  evento propuesto `IncidentReportSplit` lleva reportId/newIncidentId/newUuid.
  P5 no consulta tablas ni repositorios de incidents para resolver esa referencia.
- Los Long son referencias **internas del monolito**. No salen en el sobre
  externo ni se crea un UUID de reporte: la identidad entre servicios sigue
  siendo la UUID operativa y la identidad durable del evento (ADR-0023).
- F-A/F-B y su punto/instante/procedencia/selección histórica no se colapsan
  mediante idOf(uuid absorbida). La nueva operativa necesita su UUID para
  auditoría, separada del origen inmutable de la foto.

[CONFIRMADO] Es la propuesta de Fernando y P5 la considera compatible como
base de discusión. [PENDIENTE] Nacho/Javier deben confirmar el contrato de
lectura/selección, ausencia y desorden antes de darla por acuerdo compartido.
Los eventos de unión/separación aún corresponden a la siguiente entrega de P2;
no se simula su disponibilidad por estar integrado el modelo inicial #353.

## Contrato propuesto, todavía no aprobado

| Método | Ruta | Acceso | Petición | Respuesta / errores |
|---|---|---|---|---|
| POST | `/internal/v1/context-resolutions` | clave de servicio, red interna | EventEnvelope de contexto, sin actor personal ni Long | 201 nuevo / 200 repetido, resultado reproducible; 400 sintaxis, 401/403 clave, 409 reutilización incompatible, 422 validación, 5xx transitorio |
| GET | `/internal/v1/districts` | clave de servicio, red interna | pageSize 1–100 y pageToken | página por id externo y versión; 400 cursor, 422 límites; sincronización fuera de una petición de usuario |

Las rutas proceden de la propuesta del DD-002; los DTO/códigos de dominio y la
política de versionado deben cerrarse antes del plan y del OpenAPI. Para POST
se conserva 201/200 de ADR-0023, sin aceptar por accidente el 200/200 del ejemplo
histórico de DD-002. El X-Request-ID no forma parte de la identidad de entrega.

**Decisión concreta para Nacho/Fernando:** `ServiceDeliveryClient.deliver` solo
devuelve el estado de entrega, no el cuerpo de resolución. El monolito necesita
el resultado para guardar la foto en su transacción. Se propone ampliar el
cliente común para leer una respuesta tipada conservando clasificación de
errores, circuito, reintentos y failed_events. No se implementa ni se copia un
cliente alternativo sin su aprobación. Un callback requeriría su propio diseño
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
   Tests de orden y de la política de revisión que acuerde el equipo.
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

## Datos e impacto

Base externa: migraciones nuevas de recibos/resultados con eventId único y
huella, identidad UUID, versión y contenido reproducible; retención por acordar.
Monolito: referencia interna separada del origen de la foto si resulta necesaria,
con migración **nueva** de P5, nunca alterando migraciones ya integradas.

P5 mantiene el consumidor/proyección/selección y sus pruebas. Nacho revisa el
cliente común, sincronización y operación; Fernando, contrato/eventos de P2;
Javier, detalle y consumo distritos; José, coexistencia con auditoría. Cualquier
cambio compartido se declarará por fichero en el plan. No cambiar sus módulos
de producción sin acuerdo, ni usar repositorios internos.

## Preguntas que impiden pasar a plan

1. **Nacho/Javier/Fernando:** confirmar referencia tras split y qué selección
   se muestra/edita; foto inexistente debe seguir ausente y no heredar la del
   superviviente. Resolver eventos desordenados sin reescribir el origen.
2. **Nacho/Fernando:** aprobar la adaptación mínima del cliente para respuesta,
   identidad persistida al crear el trabajo y DTO/tipo/versión común; confirmar
   retención de recibos frente al horizonte de reentrega.
3. **Nacho/Javier:** copia mínima id/nombre/versión de distritos, paginación y
   sincronización; confirmar extracción sin romper ADR-0015 ni 0/1/N.
4. **Equipo:** foto inicial degradada inmutable o revisión explícita separada,
   sin sobrescribir selección; acordar la semántica antes de implementar.

El aplazamiento del relleno es conformidad de P5 con la propuesta de Fernando
para despliegue con datos nuevos; no cambia esa deuda en una funcionalidad
completada ni permite borrar datos existentes. Se pide ratificación en revisión.
