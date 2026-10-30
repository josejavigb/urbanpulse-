---
status: accepted
date: 2026-10-03
---

# Comunicar módulos mediante eventos de dominio en proceso

## Contexto

- **RF26 (degradación controlada):** crear una incidencia no puede fallar ni esperar porque una fuente externa (datos abiertos, clima…) esté caída o lenta.
- **RF14:** las notificaciones se derivan de los cambios de estado. **RF16:** los duplicados se calculan tras la creación.
- La propuesta v12 ya indica que P2 "publica evento de creación" y que P3 notifica "vía evento de cambio de estado".
- El enunciado prohíbe introducir un broker (Kafka, RabbitMQ…) sin un problema medido que lo justifique.
- Si `incidents` llamara directamente a `urbancontext` y `search`, dependería de sus consumidores y heredaría sus fallos.

## Opciones consideradas

1. Llamadas síncronas directas entre servicios de módulos.
2. Eventos de aplicación en proceso (Spring `ApplicationEvent`) con el registro de publicaciones de Spring Modulith.
3. Broker de mensajería externo (Kafka, RabbitMQ o, en AWS, SQS/SNS).

## Decisión

Opción 2.

- Los eventos son `record` inmutables, nombrados en pasado y ubicados en el paquete raíz del módulo que los publica. Por ejemplo, `incidents.IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt)` y `lifecycle.IncidentStatusChanged(...)`.
- Los consumidores usan `@ApplicationModuleListener`: se ejecutan de forma asíncrona, **después del commit** y en su propia transacción.
- Se activa el registro de publicaciones JDBC de Spring Modulith (`spring-modulith-starter-jdbc`). Si un listener falla, el evento queda pendiente y puede reintentarse.
- **Si no se adopta Spring Modulith (ADR-0003)**, el equivalente con Spring puro es `@TransactionalEventListener(phase = AFTER_COMMIT)` + `@Async`, sin registro de reintentos. La decisión de usar eventos no depende de ADR-0003.

Flujo de creación:

1. `POST /api/v1/incidents`: `incidents` guarda la incidencia, publica `IncidentCreated`, hace commit y responde **201**.
2. En segundo plano:
   - `urbancontext` enriquece (barrio, activo, clima). Si la fuente falla, guarda la observación con calidad degradada y no lanza ningún error al usuario.
   - `search` calcula los candidatos a duplicado.

## Consecuencias

- (+) `incidents` no conoce a sus consumidores. Un fallo externo nunca afecta al 201 (RF26 por diseño).
- (+) Pasar a SQS/SNS en AWS solo cambiaría el transporte, no el modelo de eventos.
- (−) La consistencia es eventual: justo después de crear, el contexto y los duplicados aún no están. La interfaz debe mostrar "calculando…" o refrescar.
- (−) Un flujo asíncrono cuesta más de depurar: los logs llevan `requestId` e `incidentId`.
- (−) Los tests de módulo usan `Scenario` de Spring Modulith para esperar y comprobar eventos.

## Verificación

- Test de integración de `incidents`: con la fuente externa simulada caída, `POST /incidents` responde 201 y se publica `IncidentCreated`.
- Test de `urbancontext`: al recibir el evento con la fuente caída, se guarda una `ExternalObservation` con calidad degradada.

## Aceptación

Aceptado el 2026-10-30 (issue #12): está implantado tal cual.

- `@ApplicationModuleListener` es asíncrono con `@EnableAsync` (PR #77) y el registro JDBC de publicaciones reenvía al arrancar las pendientes (PR #82). La entrega es al menos una vez, así que todos los consumidores son idempotentes.
- Eventos en uso: `IncidentCreated`, `IncidentStatusChanged`, `InformationRequested`, `CommentAdded` y el evento común de auditoría `shared.AuditableAction` (spec `identity/008`).
- El clima del flujo de creación queda fuera de la v1: el servicio meteorológico sigue con el tag `Futuro` en `workspace.dsl`.
