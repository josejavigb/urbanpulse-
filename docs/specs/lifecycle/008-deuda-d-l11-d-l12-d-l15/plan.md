# Plan · 008 · Deudas D-L11, D-L12 y D-L15

Spec: [spec.md](spec.md)

## Pasos

### 1. D-L11: comentario con la incidencia bloqueada

- Ficheros:
  - `lifecycle/notification/NotificationListener.java` y `lifecycle/domain/StatusChangeRepository.java` (`...CreatedAtLessThanEqual...`, que sustituye a la consulta estricta);
  - `NotificationListenerTest`: los stubs pasan a `findByIdForUpdate`, y se añaden `onCommentAdded_readsIncidentWithRowLock` y `onCommentAdded_whenIncidentLocked_propagates`;
  - `StatusChangeRepositoryIntegrationTest`: el test del mismo instante se invierte (decisión 1);
  - fila D-L11 de `deuda-tecnica.md`, `README.md` de lifecycle y nota en la spec 003.
- Test que lo demuestra: criterios 1 a 3 en `NotificationListenerTest`, `StatusChangeRepositoryIntegrationTest` y `NotificationIntegrationTest` (criterio 4 de la spec 003, sin cambios).
- Verificar: `./mvnw -Dtest='NotificationListenerTest,StatusChangeRepositoryIntegrationTest,NotificationIntegrationTest' test`
- Commit: `fix(lifecycle): read the incident with a row lock when a comment arrives`
- [x] Hecho

### 2. D-L15: planificador con 2 hilos

- Ficheros: `application.yml`; `AutoCloseDeadlinePropertyIntegrationTest` (nuevo método `scheduler_hasTwoThreads`); fila D-L15 y nota en la spec 006 (el `README.md` de lifecycle no menciona el planificador).
- Test que lo demuestra: criterio 4.
- Verificar: `./mvnw -Dtest=AutoCloseDeadlinePropertyIntegrationTest test`
- Commit: `fix(lifecycle): run scheduled tasks on a two-thread pool`
- [x] Hecho

### 3. D-L12: reintentos con límite y sin duplicados

- Ficheros:
  - código: `lifecycle/domain/EmailStatus.java` (`SENDING`), `NotificationRepository.java` (`claimEmail`), `lifecycle/notification/EmailNotificationListener.java` (`@Async` + `@TransactionalEventListener`; reserva y resultado con `TransactionTemplate`; bucle de intentos fuera de transacción; clasificación del fallo) y `Notification.java` (transiciones desde `PENDING` o `SENDING`);
  - migración: `V202611031200__lifecycle_add_sending_email_status.sql`;
  - configuración: `application.yml`;
  - tests: `EmailNotificationListenerTest` (el constructor recibe las dependencias nuevas, y se añaden los criterios 5 a 8), `NotificationTest` (transiciones desde `SENDING`) y `EmailNotificationIntegrationTest` (criterios 5 y 8 con la base real);
  - docs: `AGENTS.md`, `docs/deployment.md`, `README.md` de lifecycle, nota en la spec 005 (ADR-0013 no se toca, ver "Impacto" en la spec) y `deuda-tecnica.md` (se cierra D-L12 y se abre D-L20).
- Test que lo demuestra: criterios 5 a 8. `criterion6_failedIsNotRetriedOnAnotherEventOrRepublication` y el resto siguen en verde.
- Verificar: `./mvnw -Dtest='EmailNotificationListenerTest,EmailNotificationIntegrationTest,NotificationTest,NotificationRepositoryIntegrationTest,DatabaseMigrationTest' test`
- Commit: `fix(lifecycle): retry failed mail connections without sending twice`
- [x] Hecho

## Verificación final

- [ ] `git fetch origin` y `git merge origin/develop`; si hay conflictos en `CHANGELOG.md` o `deuda-tecnica.md`, se conservan las dos partes
- [ ] `./mvnw -B verify` en verde, una sola vez (pega aquí el resumen)
- [ ] Cada criterio tiene su test: 1 y 3 → `NotificationListenerTest`; 2 → `StatusChangeRepositoryIntegrationTest` y `NotificationListenerTest`; 4 → `AutoCloseDeadlinePropertyIntegrationTest`; 5 a 8 → `EmailNotificationListenerTest` y `EmailNotificationIntegrationTest`
  - Criterio 1: sin test de extremo a extremo; el test comprueba con mocks que se lee con bloqueo de fila.
  - Criterio 3: el mecanismo de reenvío (`UrbanContextRestartIntegrationTest`) y la idempotencia (`insertIfAbsent`) se prueban por separado; sin test de extremo a extremo.
- [ ] `docs/api/openapi.json` sin cambios (`OpenApiContractTest` en verde)
- [ ] `CHANGELOG.md` `[Unreleased]`, spec en `estado: implementada`

## ¿Qué haría fallar esto?

- Un reintento tras un fallo ambiguo duplica el correo → solo se reintenta si la cadena de causas lleva `ConnectException` (criterio 7).
- Un reenvío del evento durante el envío duplica el correo → reserva `SENDING` confirmada antes de enviar (criterio 8).
- El listener de comentarios se bloquea demasiado → espera máxima de 3 s (`urbanpulse.incidents.lock-timeout`); tras ella, 409 y reenvío al arrancar (criterio 3).
- Spring Boot 4 ignora la propiedad del pool → criterio 4.

## Riesgos y notas

- D-L20: un correo en `SENDING` tras una caída no se envía nunca (como mucho se pierde uno, nunca se duplica).
- El bucle de reintentos de D-L12 no debe abrir una transacción por intento ni retener una conexión mientras espera. Solo hay dos transacciones cortas, la reserva y el resultado, y el listener no tiene transacción propia.
- Si D-L12 no se completa por cualquier motivo, se quitan de la spec sus criterios (5 a 8) y su decisión (3) en la misma PR, y se avisa. No se deja a medias.
