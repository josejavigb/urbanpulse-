---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF12, RF14]
autor: Jose Javier
fecha: 2026-11-03
---

# 008 · Deudas D-L11, D-L12 y D-L15

Issue: #153 · Specs `lifecycle/003`, `005` y `006` · ADR-0013

## Objetivo

Cerrar tres deudas de `lifecycle` (`deuda-tecnica.md`):

- **D-L11.** El aviso al operador cuando el ciudadano responde puede perderse por una carrera.
- **D-L12.** El correo se envía en un solo intento y puede llegar dos veces si la aplicación cae.
- **D-L15.** El planificador tiene un solo hilo, compartido con `urbancontext`.

## Alcance

- Incluye: código y tests de `lifecycle`; una migración de `lifecycle`; propiedades en `application.yml`; y los documentos que cambian (ver "Impacto").
- Fuera de alcance: colas, bloqueos entre instancias y cambios en la API pública o en otros bloques.

## Criterios de aceptación

1. **D-L11.** Dado un comentario del dueño de la incidencia, cuando lo procesa el listener, entonces lee la incidencia con `IncidentService.findByIdForUpdate`, antes que cualquier otra lectura y dentro de su transacción.
2. **D-L11.** Dada una solicitud de información con el mismo `createdAt` que el comentario del dueño, cuando se procesa el comentario, entonces se avisa al operador que la pidió.
3. **D-L11.** Dado que la incidencia sigue bloqueada al agotarse la espera (409 `INCIDENT_LOCKED`), cuando corre el listener, entonces la excepción se propaga, la publicación del evento queda incompleta y se reenvía al arrancar, sin avisos duplicados.
4. **D-L15.** Dado el contexto de la aplicación, cuando arranca, entonces el planificador tiene 2 hilos y `AutoCloseTask` sigue programada con su cron.
5. **D-L12.** Dado un correo `PENDING`, cuando el servidor SMTP rechaza la conexión en los primeros intentos y la acepta antes del límite, entonces se envía una sola vez y queda en `SENT`.
6. **D-L12.** Dado un correo `PENDING`, cuando la conexión falla en todos los intentos (`urbanpulse.mail.max-attempts`, 3 por defecto), entonces queda en `FAILED` tras ese número de intentos.
7. **D-L12.** Dado un fallo que no es de conexión (el servidor pudo recibir el mensaje), cuando se envía, entonces no se reintenta y queda en `FAILED`.
8. **D-L12.** Dado un correo en `SENDING`, porque la aplicación cayó durante el envío, cuando el evento se reenvía, entonces no se envía de nuevo.

## Decisiones

1. **D-L11: lectura con bloqueo y comparación `<=`.**
   - `NotificationListener.on(CommentAdded)` cambia `findById` por `findByIdForUpdate`. La transacción nueva de `@ApplicationModuleListener` cumple el `MANDATORY` de ese método. Así, el listener espera a que confirme cualquier `:request-info`, `:validate` o cambio que tenga la fila bloqueada.
   - La consulta pasa a `findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc`, para que una solicitud y una respuesta en el mismo instante casen. Si hay empate, gana el id mayor.
   - El test que fijaba la comparación estricta de la spec 003 (decisión 3) **se invierte a propósito**. Esta spec sustituye esa decisión.
   - Ante 409 `INCIDENT_LOCKED`, no se captura la excepción. Se reintenta con el reenvío de la publicación al arrancar (`republish-outstanding-events-on-restart`), y la clave única `(event_key, recipient_id)` evita los duplicados. **Si se agota la espera del bloqueo, el aviso se retrasa hasta el siguiente arranque de la aplicación.**
2. **D-L15: pool de 2 hilos.**
   - `spring.task.scheduling.pool.size: 2` en `application.yml`. Es el planificador que Spring Boot ya autoconfigura, así que no hay bean nuevo ni tecnología nueva.
   - Una importación larga de `urbancontext` ya no retrasa el cierre automático.
   - Con varias instancias, la tarea sigue corriendo en cada una. Esto ya era inocuo (los cierres simultáneos dan 409, que se ignoran sin duplicar nada), y un bloqueo entre instancias sería infraestructura nueva. Queda anotado al cerrar la D-L15.
3. **D-L12: reintentos con límite, sin cola y sin duplicados.**
   - **Reserva antes de enviar.** Un `UPDATE ... SET email_status = 'SENDING' WHERE id = ? AND email_status = 'PENDING'` se confirma en su propia transacción (`REQUIRES_NEW`) antes de enviar. Si no actualiza ninguna fila, otro proceso ya lo tiene o ya está decidido, y no se envía. Un reenvío del evento, o un envío concurrente, nunca envía dos veces.
   - **Solo se reintentan los fallos de conexión.** Se reintenta cuando la cadena de causas contiene `java.net.ConnectException` (el servidor rechazó la conexión; Angus Mail lo envuelve en `MailConnectException`), porque el mensaje no llegó al servidor. Se mira solo esa clase del JDK para no depender en compilación de `angus-mail`, que es una dependencia de ejecución. Un timeout al conectar no se reintenta, por prudencia. Cualquier otro fallo (un timeout de lectura, un rechazo o un error tras el `DATA`) va a `FAILED` sin reintentar, porque el correo podría haber llegado.
   - **Límite y espera:** `urbanpulse.mail.max-attempts` (3) y `urbanpulse.mail.retry-delay` (2 s), en el mismo hilo asíncrono del listener. Sin cola ni tabla nueva (ADR-0013).
   - **Sin transacción ni conexión durante los intentos.** El listener del correo deja `@ApplicationModuleListener`, que abre una transacción para todo el método, y pasa a `@Async` + `@TransactionalEventListener` sin transacción propia. El registro de publicaciones sigue marcando el evento como completado. Solo hay dos transacciones cortas: la reserva (con la lectura de la notificación) y el resultado (`SENT` o `FAILED`). El bucle de intentos y las esperas van fuera de ellas.
   - Las transiciones `markEmailSent`/`markEmailFailed` de `Notification` se aceptan desde `PENDING` o `SENDING`. Una entrega ya decidida no cambia.
   - **Limitación nueva.** Si la aplicación cae, o hay un error inesperado, entre la reserva y el resultado, el correo se queda en `SENDING` y no se envía nunca: como mucho se pierde un correo, nunca se duplica. El aviso en la app sigue siendo la garantía. Se registra como D-L20.

     > Actualizada por la #260 (D-L20): al reservar se guarda el instante (`email_claimed_at`), y una tarea periódica pasa a `FAILED`, sin reenviarlos, los correos que llevan en `SENDING` más de `urbanpulse.mail.sending-timeout` (10 min). Un correo atascado ya no se queda en `SENDING` para siempre, y sigue sin duplicarse.
   - La migración `V202611031200__lifecycle_add_sending_email_status.sql` amplía el `check` de `email_status` con `SENDING`. `email_status` no sale en la API, así que el contrato no cambia.

## Impacto en otros módulos

- **Ficheros compartidos:**
  - `application.yml`: `spring.task.scheduling.pool.size` y `urbanpulse.mail.max-attempts`/`retry-delay`.
  - `AGENTS.md`: la frase "un solo intento" de la sección de correo.
- **`urbancontext`:** sus tareas usan el mismo planificador, que ahora tiene 2 hilos. No se toca su código.
- **Docs:**
  - `docs/deployment.md`;
  - `docs/specs/lifecycle/README.md`;
  - ADR-0013 **no se toca**: un ADR `accepted` no se reescribe (skill `adr`), y este ya dice que los reintentos son deuda de `lifecycle` y que se añaden antes de plantear una cola. La decisión de fondo (SMTP sin cola) no cambia;
  - `deuda-tecnica.md`: se cierran D-L11, D-L12 y D-L15 y se abre D-L20;
  - nota "Actualizada por la spec 008" en las specs `lifecycle/003` (comparación del comentario y lectura con bloqueo), `lifecycle/005` (reintentos y `SENDING`) y `lifecycle/006` (hilo único del planificador, línea 100).
- Sin cambios en la API, en `docs/api/openapi.json` ni en el frontend.

## Supuestos

- `[CONFIRMADO]` `@ApplicationModuleListener` abre una transacción nueva, asíncrona y tras el commit, así que `findByIdForUpdate` (`MANDATORY`) funciona dentro.
- `[CONFIRMADO]` `angus-mail` 2.0.5 está en el classpath de ejecución (no en el de compilación). Su `MailConnectException` lleva el `ConnectException` en la cadena de causas, y el test lo prueba con la clase real.
- `[INFERIDO]` Con `@Async` + `@TransactionalEventListener`, el registro de Spring Modulith sigue marcando el evento como completado. Lo verifican `criterion4_sameEventTwice_sendsOnce` y `criterion6_failedIsNotRetriedOnAnotherEventOrRepublication`.
- `[INFERIDO]` Spring Boot 4.0.5 mantiene `spring.task.scheduling.pool.size`. Lo verifica el test del criterio 4.

## Preguntas abiertas

Ninguna.
