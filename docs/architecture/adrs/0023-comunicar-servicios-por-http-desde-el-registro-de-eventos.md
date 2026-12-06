---
status: proposed
date: 2026-12-06
---

# Comunicar el monolito con los servicios por HTTP desde el registro de eventos, con un sobre común

Derivado del [DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (6.1, 7.2, 7.4 y 7.5). Amplía [0004](0004-eventos-de-dominio-en-proceso.md): el registro de eventos sigue siendo el de Spring Modulith, y ahora también envía eventos a otros procesos.

## Contexto

- Con los servicios de ADR-0022, lo que pasa en el monolito tiene que llegar a la auditoría (RF18, RF12) y a los datos externos (el contexto de cada incidencia nueva).
- Atributos de calidad medibles (DD-001, secciones 4 y 10):
  - **RF-02 y RQ-02:** con la auditoría parada se hacen N acciones; al volver hay exactamente N registros (`eventId` distintos = N), y ninguna petición del usuario falla.
  - **RQ-03:** con los datos externos parados, crear una incidencia responde `201` y el contexto se completa al volver.
  - **SLO propuesto (DD-007):** con el receptor en pie, un evento llega en menos de 60 s aunque falle el primer envío.
- Hoy el registro de eventos (ADR-0004) guarda cada publicación en la misma transacción que el cambio, pero las incompletas solo se reenvían al arrancar.
- La incidencia se identifica entre servicios por su UUID ([ADR-0018](0018-uuid-estable-de-la-incidencia-junto-al-id-numerico.md), propuesto).

## Opciones consideradas

1. HTTP síncrono dentro de la petición del usuario. Lo más sencillo, pero si el servicio está caído la acción falla o se pierde el registro.
2. Un broker (RabbitMQ, Kafka…). Garantiza la entrega, pero es una pieza más que desplegar y vigilar, y nadie del equipo la ha usado en el proyecto.
3. **HTTP enviado desde el registro de eventos** (*Transactional Outbox* con *Polling Publisher*), para lo que no puede perderse; HTTP directo para las consultas del frontend.
4. gRPC para las llamadas internas. Las llamadas son pocas y pequeñas, el frontend necesita REST de todas formas y no quita la dependencia síncrona.

## Decisión

Opción 3.

- ***Transactional Outbox*:** el evento se guarda en el registro de Spring Modulith (`event_publication`, ADR-0004) en la misma transacción que el cambio. No hay tabla nueva.
- ***Polling Publisher*:** un listener lo envía por HTTP después del commit. Si falla, la publicación queda incompleta y un **reenvío periódico** vuelve a enviar las que llevan más de 30 s sin completarse, cada 15 s (los dos valores son configurables). Los reintentos dentro de cada envío y el corte de circuito son de ADR-0025.
- **HTTP directo** solo para las consultas que hace el frontend a cada servicio (por ejemplo, el panel de auditoría). Ninguna petición de un usuario espera a otro servicio propio.
- **Sobre común** de todo evento que sale del monolito:

  ```json
  { "eventId": "6f1c…", "type": "INCIDENT_VALIDATED", "version": 1, "occurredAt": "2026-11-18T10:15:30Z",
    "incidentUuid": "0b8e…", "actor": { "id": 42, "role": "OPERATOR", "name": "Laura Gómez" }, "data": { } }
  ```

  - `eventId`: UUID que genera el monolito al crear el evento; es la clave de idempotencia.
  - `type`: el código de `AuditableAction` (`INCIDENT_VALIDATED`…), o uno nuevo con el mismo formato para lo que no es auditoría (`INCIDENT_CREATED`). El receptor ignora los tipos que no conoce.
  - `version`: sube con un cambio incompatible en `data`. El contenido de `data` lo define el DD de cada receptor.
  - `actor`: nulo en las acciones del sistema (spec `lifecycle/006`). `name` es opcional y lo decide el DD del receptor (el DD-003, solo para el personal).
  - `incidentUuid`: nulo si la acción no es sobre una incidencia. **Lo rellena el módulo que publica el evento** (`incidents`, `lifecycle`…), que puede leerlo de `incidents`. El envío a la auditoría sale de `identity`, que no puede llamar a `incidents` (ADR-0003), así que `AuditableAction` gana el campo `incidentUuid`.
- **Entre servicios, la incidencia se identifica solo por su UUID.** El `Long` no sale nunca del monolito.
- ***Idempotent Consumer*:** todo receptor descarta duplicados por `eventId` y responde `201` si es nuevo y `200` si ya lo tenía. La entrega es al menos una vez y sin orden garantizado: el receptor ordena por `occurredAt`, no por la hora de llegada.
- **Respuestas del receptor:**
  - `400` o `422`: el evento no es válido. El monolito lo guarda en una **tabla de eventos fallidos**, idempotente por `eventId` y en su propia transacción, y solo entonces completa la publicación. Si guardarlo falla, la publicación sigue incompleta. En el log solo van `eventId`, `type` y el código.
  - `401` o `403`: la clave de servicio está mal configurada. La publicación queda incompleta (nada va a la tabla de fallidos) y salta una alerta (DD-007).
  - Error de red, `408`, `429` o 5xx: transitorio, se reintenta (ADR-0025).
- **Rutas internas:** bajo `/internal/v1/...`, solo en la red interna de Docker (en AWS, la red privada). Cada llamada lleva una **clave de servicio** en una cabecera, leída de una variable de entorno distinta por servicio.
- **`X-Request-ID`** se propaga en cada llamada entre servicios (DD-007).
- **Retención en el monolito (RGPD):** las publicaciones entregadas se borran al completarse (`spring.modulith.events.completion-mode=delete`). Los eventos fallidos se borran al reenviarse con éxito, o a los 30 días.

## Consecuencias

- (+) Ningún registro se pierde y ningún usuario espera a otro servicio, sin piezas nuevas.
- (+) Un solo formato de evento para todos los receptores.
- (−) Entrega al menos una vez y sin orden: cada receptor tiene que ser idempotente y tolerar el desorden.
- (−) Lo que sale del monolito llega con unos segundos de retraso (consistencia eventual), y más si el receptor está caído.
- (−) Hay que programar el reenvío periódico, la tabla de eventos fallidos y su limpieza.
- Criterio para revisar la decisión: si hubiera varios consumidores del mismo evento en procesos distintos, o si la medición del DD-007 muestra que el registro JDBC no cumple el SLO de 60 s con la carga del experimento 4, se propone un broker con un ADR nuevo.

## Verificación

- **H-1 (prueba de concepto, Nacho):** si el listener que envía por HTTP lanza una excepción, la publicación queda incompleta y el reenvío periódico la completa.
- Las pruebas de integración del DD-001 (sección 10) para RQ-02: receptor caído y de vuelta, receptor que responde `400` (a la tabla de fallidos), `400` con fallo al guardar (sigue incompleta) y `401` (incompleta y alerta).
- En cada receptor, un evento enviado dos veces deja un solo registro.
- `sli_outbox_oldest_age_seconds` < 60 s con el receptor en pie (DD-007).
