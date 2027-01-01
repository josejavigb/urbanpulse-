---
status: accepted
date: 2026-12-08
---

# Separar la auditoría en un servicio con su propia base de datos, alimentado desde el registro de eventos del monolito

Derivado del [DD-003](../../design-docs/DD-003-servicio-auditoria.md) (6.1, 6.2, 6.3, 7.3, 7.4 y 7.6), sobre la arquitectura común del [DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md), registrada en los [ADR-0022](0022-separar-auditoria-y-datos-externos-en-servicios.md), [ADR-0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md) y [ADR-0024](0024-firmar-los-tokens-con-rs256.md). El rol que lee la auditoría está en el [ADR-0021](0021-rol-auditor-de-solo-lectura.md).

## Contexto

- La segunda iteración pide un servicio de auditoría con **base de datos independiente** que recoja todos los estados y cambios de una incidencia y quién los hizo (F5, RF18, RF12), con un panel de análisis.
- Hoy la auditoría es la tabla `audit_logs` de `identity` (spec `identity/008`), en la base de datos del monolito. No guarda el alta de la incidencia, es solo una lista y solo la consulta el `ADMIN`.
- Atributos de calidad (DD-003, sección 4):
  - **RQ-1:** con el servicio parado se hacen N acciones; al arrancarlo hay exactamente N registros, y un evento repetido cuenta una sola vez, también en los resúmenes.
  - **RQ-2:** con el servicio caído, las acciones de los usuarios siguen funcionando (DD-001, RQ-02).
  - **RQ-3:** la base de datos rechaza modificar o borrar un registro.
  - **RQ-5:** el panel cumple el SLO de lecturas del DD-007, p95 ≤ 500 ms con 10.000 y 100.000 incidencias.
  - **RQ-6:** del ciudadano solo se guarda el id, y los textos libres se pueden borrar sin tocar el registro.
  - **RQ-7:** con el servicio en pie, un evento llega en menos de 1 minuto (`sli_outbox_oldest_age_seconds` < 60 s).
- Restricciones: lo que fija el DD-001 (HTTP desde el registro de eventos y formato común de eventos, [ADR-0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md); UUID de la incidencia; RS256, [ADR-0024](0024-firmar-los-tokens-con-rs256.md); sin Spring Security) y la solución más sencilla que cumpla (RC-2).

## Opciones consideradas

**Cómo llegan los datos (DD-003, 6.1)**

1. El monolito envía cada evento por HTTP desde su registro de eventos (*Transactional Outbox*, canal del DD-001).
2. El servicio lee directamente la base de datos del monolito. Rompe la base de datos independiente y ata el servicio a tablas ajenas.
3. El servicio pregunta cada poco al monolito qué ha cambiado. Más retraso y carga, y una API nueva en el monolito solo para esto.

**Qué guarda el servicio (DD-003, 6.2)**

1. Registro de solo añadir y tablas resumen actualizadas con cada evento.
2. El registro y vistas materializadas de PostgreSQL recalculadas cada pocos minutos. El panel va por detrás y cada recálculo recorre todo el registro.
3. Solo el registro, y el panel calcula al consultar. Lo más sencillo, pero cada petición recorre todo el registro.
4. Solo los datos preparados para el panel. Pierde el registro fiel, que es el objetivo de una auditoría.

**Cómo se sabe quién hizo cada acción (DD-003, 6.3)**

1. El evento lleva el nombre del personal; del ciudadano, solo el id.
2. El evento lleva el nombre de todos, ciudadanos incluidos. Más datos personales en una base de la que no se borra nada.
3. Ningún nombre: se piden a `identity` al consultar. Sin `identity` no hay nombres, y se ve el nombre de ahora, no el de entonces.

## Decisión

Opciones 1, 1 y 1.

- **Servicio y base de datos:** un proyecto Spring Boot aparte (`services/audit/`, DD-001 y [ADR-0022](0022-separar-auditoria-y-datos-externos-en-servicios.md)) en su propio contenedor, con su base de datos `audit` en su propio contenedor PostgreSQL (`audit-db`) y su propio Flyway. Solo el servicio lee y escribe esa base.
- **Ingesta (*Transactional Outbox* con *Polling Publisher*):** el monolito guarda el evento en el registro de eventos (ADR-0004) en la misma transacción que el cambio, lo envía después del commit a `POST /internal/v1/audit-events` (red interna y clave de servicio, DD-001 y [ADR-0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md)) y, si falla, el reenvío periódico lo vuelve a intentar. Ninguna acción del usuario espera al servicio (consistencia eventual).
- **Consumidor idempotente (*Idempotent Consumer*) por `eventId`:** el `eventId` es el del sobre común de [ADR-0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md); el evento se inserta solo si su `eventId` no existe; las tablas resumen se actualizan en la misma transacción y solo si la inserción fue nueva. Respuestas: `201` si es nuevo, `200` si ya estaba, `400` si está mal formado y `401` sin la clave de servicio.
  - *(26 de diciembre de 2026)* También responde `422`, si el JSON se lee pero algún dato no vale.
- **Registro de solo añadir:** `audit_events`, con la misma protección que hoy tiene `audit_logs`: la base de datos rechaza `UPDATE` y `DELETE`. Es la fuente de verdad.
- **Tablas resumen como modelo de lectura de CQRS:** `activity_by_day`, `incident_state_periods` y `staff_activity_by_day`, reconstruibles desde el registro en cualquier momento. Los resúmenes usan `occurredAt`, no la hora de llegada; un cambio de estado que llega desordenado recalcula los periodos de esa incidencia. La mediana y el p90 se calculan al consultar sobre los periodos, con el intervalo acotado a un año. **Que las tablas resumen sean más rápidas que calcular al consultar es una hipótesis** que se comprueba al medir el RQ-5.
  - *(26 de diciembre de 2026)* Los periodos se recalculan con cada cambio de estado, no solo si llega desordenado ([spec `lifecycle/024`](../../specs/lifecycle/024-consultas-de-auditoria/spec.md)).
- **Nombre del personal en el evento (*Event-Carried State Transfer*):** el evento lleva id, rol y nombre del personal; del ciudadano, solo el id; en las acciones del sistema, ningún actor.
- **Textos libres aparte:** el motivo de un rechazo, una reapertura, una petición de información o una unión o separación va en `audit_event_texts`, que se puede borrar. El registro guarda solo su huella: SHA-256 del texto con una sal aleatoria por evento, guardada junto al texto. Al borrar el texto se borra la sal.
- **Sin Resilience4j:** el servicio solo recibe y no llama a nadie (DD-001, 7.4). La resiliencia de la entrega (*Retry* y *Circuit Breaker*) está en el monolito, que es quien llama.
- **Operación:** comprobación de salud y métricas según el DD-007; SLO y alertas del DD-007 (evento pendiente más antiguo, eventos fallidos y *Circuit Breaker* abierto). Configuración y secretos por variables de entorno.
- **Transición:** se sigue el orden del DD-001. Durante un tiempo se guarda en los dos sitios; después el panel lee del servicio; se copia `audit_logs` una vez con su `event_id` y se retira con una migración nueva. Con esto queda sustituida la parte de auditoría de la spec `identity/008`. ADR-0004 y ADR-0008 siguen vigentes.

## Consecuencias

- (+) La auditoría queda separada: ni se pierde ni se altera, y el panel funciona aunque el monolito esté caído.
- (+) Ninguna acción del usuario falla ni espera porque el servicio esté caído o lento: los eventos esperan en el monolito y llegan al volver.
- (+) El registro conserva fielmente quién hizo qué en su momento, sin depender de `identity` al consultar.
- (+) Los datos personales de los textos libres se pueden borrar sin tocar el registro.
- (−) Un contenedor más, con su base de datos, y un traspaso desde `identity`.
- (−) Entrega al menos una vez y sin orden garantizado: hay que descartar repetidos y tolerar el desorden en los resúmenes.
- (−) Más código por cada indicador, y nombres del personal en una segunda base de datos.
- (−) El panel va por detrás del monolito mientras haya eventos pendientes (consistencia eventual).
- Criterio para revisar la decisión: si al medir el RQ-5 las tablas resumen no son claramente más rápidas que calcular sobre el registro (opción 3 de 6.2) con la misma carga, se simplifica a la opción 3 con un ADR nuevo que cite la medición. Si la mediana y el p90 al consultar no cumplen el p95 ≤ 500 ms, se pasa a tramos de duración sumables (R-5 del DD-003).
  - *(27 de diciembre de 2026)* No cumplen con cuatro consultas a la vez. Antes que los tramos se prueba una caché de 60 s, que mantiene las cifras exactas ([ADR-0032](0032-guardar-en-cache-el-tiempo-en-cada-estado.md)). Los tramos quedan para si no basta.

## Verificación

- **RQ-1:** prueba de integración que envía dos veces el mismo evento (un registro y los resúmenes sin cambios), otra con cambios de estado fuera de orden (mismos periodos que en orden) y la prueba de parar el contenedor con N acciones (exactamente N registros nuevos).
- **Reconstrucción:** vaciar las tablas resumen y reconstruirlas da los mismos resultados.
- **RQ-3:** prueba de integración que intenta modificar o borrar un registro desde SQL y la base de datos lo rechaza.
- **RQ-6:** borrar el texto libre de un evento deja intacto el registro y los resúmenes.
- **RQ-5:** k6 sobre las rutas del panel con 10.000 y 100.000 incidencias, con `EXPLAIN ANALYZE` de cada índice propuesto y comparación con el cálculo al consultar.
- **RQ-7:** `sli_outbox_oldest_age_seconds` < 60 s con el servicio en pie (DD-007).
- **C4:** el servicio de auditoría y `audit-db` como contenedores en `workspace.dsl`. Todavía no están dibujados: se añaden con la actualización del C4 de la segunda iteración (DD-001).
