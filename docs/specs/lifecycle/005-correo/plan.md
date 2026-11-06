# Plan · 005 · Notificaciones por correo

Nota: el envío descrito aquí es el de la primera versión; el actual (reserva `SENDING`, hasta 3 intentos) está en la [spec 008](../008-deuda-d-l11-d-l12-d-l15/spec.md).

Spec: [spec.md](spec.md) · Issue: **#105** (una sola PR con plan, código, tests y documentación, `Closes #105`) · ADR-0013

## Contexto

RF14 pide notificar por "canales configurables". Hoy solo existe el aviso en la app (spec 003). Este plan añade el correo como segundo canal, con una preferencia por usuario (desactivada por defecto), un solo intento de envío y el estado de entrega `PENDING`, `SENT` o `FAILED`. No toca `identity` ni `incidents`: el correo de un usuario lo da `identity.UserDirectory.emailOf` (spec `identity/009`). Dependencia nueva: `spring-boot-starter-mail` (ADR-0013), sin versión propia.

## Hechos comprobados en `develop`

- `NotificationListener` guarda cada aviso con `insertIfAbsent`, un `insert … on conflict (event_key, recipient_id) do nothing` nativo que devuelve 1 o 0, no el id.
- Los listeners `@ApplicationModuleListener` son asíncronos, van después del commit en su propia transacción, y el registro JDBC reenvía al arrancar las publicaciones incompletas.
- `UserDirectory.emailOf(Long)` devuelve el correo normalizado, o vacío si el usuario no existe; no lee el usuario actual.
- `NotificationResponse` no cambia.
- `pom.xml` no tiene actuator: el starter de correo no añade un health check que intente conectar.
- La última migración es `V202610301600`.

## Decisiones de este plan (a aprobar junto con él)

1. **El id para `NotificationCreated`:** si `insertIfAbsent` inserta y la entrega es `PENDING`, el listener lee la notificación por su clave única (`eventKey`, `recipientId`) y publica el evento con su id, dentro de su transacción.
2. **La preferencia se lee al crear la notificación**, para cualquier destinatario (ciudadano u operador).
3. **`EmailNotificationListener` solo actúa sobre `PENDING`:** sin correo en `identity` → `FAILED` sin enviar; envío correcto → `SENT`; cualquier excepción del envío → `FAILED`, sin relanzarla (si saliera, la publicación se reenviaría al arrancar y sería un segundo intento).
4. **Sin SMTP configurado la aplicación arranca:** `JavaMailSender` llega por `ObjectProvider`; sin él, la entrega queda en `FAILED`.
5. **Logs con el id de la notificación**, nunca la dirección ni el mensaje de la excepción.
6. **`PUT` que crea o actualiza la fila en una sola sentencia** (`on conflict (user_id) do update`): es idempotente y no da 500 si llegan dos peticiones a la vez.
7. **Configuración:** SMTP con `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME` y `SPRING_MAIL_PASSWORD` (propiedades estándar de Spring, sin valor vacío en `application.yml`); remitente `URBANPULSE_MAIL_FROM` (`no-reply@urbanpulse.dev`); perfil `dev` con Mailpit en `localhost:1025`. Tiempos de espera del SMTP en `application.yml` (`spring.mail.properties.mail.smtp.connectiontimeout`, `timeout` y `writetimeout`, 5000 ms cada uno), sin crear `spring.mail.host`.
8. **Tests:** `JavaMailSender` y `UserDirectory` con `@MockitoBean`, sin librerías nuevas. El envío real, con Mailpit en la prueba de humo.

## Pasos

Uno cada vez; cada paso deja el proyecto compilando y en verde, salvo `OpenApiContractTest` entre los pasos 2 y 6 (endpoints nuevos sin regenerar). En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (preparación).
- Rama `feature/lifecycle-email-notifications` desde `develop`.
- Este plan y la spec en `estado: aprobada`.
- Verificar: `./mvnw -B verify` como línea base: 1272 tests, en verde.
- [x] Hecho

### 1. Migraciones y entidades (primero el test)
- Ficheros: `db/migration/V202610301700__lifecycle_create_notification_preferences.sql`, `db/migration/V202610301710__lifecycle_add_notification_email_status.sql`, `lifecycle/domain/NotificationPreference.java`, `lifecycle/domain/NotificationPreferenceRepository.java`, `lifecycle/domain/EmailStatus.java`, `lifecycle/domain/Notification.java` y `lifecycle/domain/NotificationRepository.java`.
- Test que lo demuestra:
  - `lifecycle/domain/NotificationTest`: nace sin entrega (`emailStatus` nulo); `requestEmail()` la pone en `PENDING`; `markEmailSent()` y `markEmailFailed()` solo desde `PENDING`.
  - `DatabaseMigrationTest`:
    - `notification_preferences` sin FK, solo con columnas obligatorias, `user_id` único y `email_enabled` a `false` por defecto;
    - la `CHECK` de `notifications.email_status` admite los valores de `EmailStatus` y `null`, y rechaza otro.
  - `lifecycle/domain/NotificationPreferenceRepositoryIntegrationTest`: la sentencia de crear o actualizar crea la fila, la cambia y es idempotente; `findByUserId` vacío sin fila.
  - `lifecycle/domain/NotificationRepositoryIntegrationTest`: `insertIfAbsent` guarda `email_status` (nulo o `PENDING`); `findByEventKeyAndRecipientId`.
- Verificar: `./mvnw -Dtest='NotificationTest,DatabaseMigrationTest,NotificationPreferenceRepositoryIntegrationTest,NotificationRepositoryIntegrationTest,BackendApplicationTest' test`
- [x] Hecho

### 2. Preferencia y endpoints (primero el test)
- Ficheros: `lifecycle/NotificationPreferenceService.java`, `lifecycle/NotificationPreferenceResponse.java`, `lifecycle/web/NotificationPreferenceController.java` y `lifecycle/web/NotificationPreferenceRequest.java`.
- Test que lo demuestra:
  - `lifecycle/NotificationPreferenceServiceTest`: sin fila, `false`; con fila, su valor; el `PUT` crea o actualiza la fila del usuario actual y devuelve el valor; sin sesión, el 401 de `currentUserId()` sin tocar el repositorio.
  - `lifecycle/web/NotificationPreferenceControllerTest` (`@WebMvcTest`): `GET` 200; `PUT` 200 con el mismo cuerpo; `PUT` con `{}` o `{"emailEnabled": null}` → 422 `VALIDATION_ERROR` sin llamar al servicio; JSON ilegible → 400 `MALFORMED_REQUEST`.
  - `lifecycle/web/NotificationPreferenceControllerAuthenticationTest` (`CurrentUserService` real): `GET` y `PUT` sin token → 401 `UNAUTHENTICATED`, y el `PUT` no guarda nada.
- Verificar: `./mvnw -Dtest='NotificationPreferenceServiceTest,NotificationPreferenceControllerTest,NotificationPreferenceControllerAuthenticationTest,ModularityTests' test`
- [x] Hecho

### 3. Listener de la spec 003 y evento `NotificationCreated` (primero el test)
- Ficheros: `lifecycle/notification/NotificationCreated.java` y `lifecycle/notification/NotificationListener.java`.
- Test que lo demuestra: `lifecycle/notification/NotificationListenerTest`:
  - con la preferencia activada, guarda la notificación en `PENDING` y publica `NotificationCreated` con su id;
  - si `insertIfAbsent` no inserta (evento repetido), no publica nada (criterio 4);
  - con la preferencia desactivada o sin fila, `email_status` nulo y sin evento (criterio 2);
  - vale también para el aviso al operador (comentario del dueño).
- Verificar: `./mvnw -Dtest='NotificationListenerTest,NotificationListenerIntegrationTest,NotificationIntegrationTest,ModularityTests' test`
- [x] Hecho

### 4. Envío y configuración (primero el test)
- Ficheros: `pom.xml` (`spring-boot-starter-mail`), `lifecycle/notification/EmailNotificationListener.java`, `application.yml` (`urbanpulse.mail.from` y los tiempos de espera del SMTP), `application-dev.yml` (Mailpit) y `docker-compose.yml` (Mailpit).
- Test que lo demuestra: `lifecycle/notification/EmailNotificationListenerTest` (Mockito, `OutputCaptureExtension`):
  - `PENDING` con correo → `SimpleMailMessage` con `from`, `to`, el asunto fijo y el mensaje → `SENT` (criterio 1);
  - el envío lanza → `FAILED`, sin relanzar (criterio 3);
  - sin correo en `identity` → `FAILED` sin llamar a `JavaMailSender`;
  - sin `JavaMailSender` configurado → `FAILED`;
  - en `SENT`, `FAILED` o sin entrega, o si la notificación no existe → no hace nada (criterios 4 y 6);
  - los logs llevan el id y nunca la dirección.
- Verificar: `./mvnw -Dtest='EmailNotificationListenerTest,ModularityTests,BackendApplicationTest' test`
- [x] Hecho

### 5. Integración de punta a punta
- Ficheros: solo los tests de este paso.
- Test que lo demuestra: `lifecycle/EmailNotificationIntegrationTest` (Testcontainers, `@MockitoBean` de `JavaMailSender`, `UserDirectory` y `CurrentUserService`, Awaitility):
  - criterio 1: con la preferencia activada por `PUT`, el operador pide información → un correo con el asunto y el mensaje, y `email_status = SENT`;
  - criterio 2: sin preferencia o desactivada → ningún envío y `email_status` nulo;
  - criterio 3: `JavaMailSender` lanza → `FAILED`, la notificación sigue en `GET /api/v1/notifications` y el estado de la incidencia está confirmado;
  - criterio 4: el mismo evento dos veces → una notificación y un envío;
  - criterio 5: `GET` (false), `PUT` true (200) y `GET` (true), y solo la suya: otro usuario sigue en false;
  - criterio 6: con una notificación en `FAILED`, otro evento de la misma incidencia y un `NotificationCreated` repetido de esa notificación (lo que reenvía el registro al arrancar) no la vuelven a intentar: un solo envío para ella y sigue en `FAILED`.
- Criterio 7: `ModularityTests`.
- Verificar: `./mvnw -Dtest='EmailNotificationIntegrationTest,ModularityTests' test`
- [x] Hecho

### 6. Instantánea OpenAPI
- Ficheros: `docs/api/openapi.json`.
- Test que lo demuestra: `OpenApiContractTest`.
- `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`. Solo deben aparecer `GET` y `PUT /api/v1/notification-preferences` y los esquemas `NotificationPreferenceRequest` y `NotificationPreferenceResponse`.
- Verificar: `./mvnw -Dtest=OpenApiContractTest test`
- [x] Hecho

### 7. Documentación de cierre
- Ficheros:
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L12 y D-L13.
  - `docs/deployment.md`: Mailpit (puertos 1025 y 8025), las variables del correo y los tiempos de espera del SMTP.
  - `AGENTS.md`, "Estado de implantación": una línea.
  - `CHANGELOG.md` (`Added`).
- Test que lo demuestra: ninguno (solo documentación).
- La spec pasa a `estado: implementada` y este plan queda con los pasos marcados.
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: 1323 tests, 0 fallos (línea base 1272), con `ModularityTests` y `OpenApiContractTest`.
- [x] Subagente `spec-verifier` con la ruta de la spec: listo; solo pidió reordenar la tabla de variables de `docs/deployment.md`.
- [x] Prueba de humo con Mailpit: 9 de 9 (tabla en la PR). El cuerpo del correo coincide con el `message` de `GET /api/v1/notifications`.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (preferencia activada → correo con asunto y mensaje, `SENT`) → `NotificationListenerTest.onStatusChanged_withEmailEnabled_storesPendingAndPublishesNotificationCreated`, `EmailNotificationListenerTest.on_pendingWithEmail_sendsPlainTextMessageAndMarksSent`, `EmailNotificationIntegrationTest.criterion1_withEmailEnabled_sendsOneMailAndMarksSent`
  - Criterio 2 (desactivada o sin fila → sin correo, `email_status` nulo) → `NotificationListenerTest.onStatusChanged_withEmailDisabledOrNoPreference_storesNoEmailAndPublishesNothing`, `EmailNotificationIntegrationTest.criterion2_withoutPreferenceOrDisabled_sendsNothingAndKeepsNull`
  - Criterio 3 (el envío falla → `FAILED`; notificación y acción se mantienen) → `EmailNotificationListenerTest.on_whenSendingFails_marksFailedWithoutRethrowing`, `EmailNotificationIntegrationTest.criterion3_whenSendingFails_marksFailedAndKeepsNotificationAndAction`
  - Criterio 4 (evento repetido → un solo correo) → `NotificationListenerTest.onStatusChanged_withEmailEnabledButAlreadyStored_publishesNothing`, `EmailNotificationListenerTest.on_notPending_doesNothing`, `EmailNotificationIntegrationTest.criterion4_sameEventTwice_sendsOnce`
  - Criterio 5 (`GET`/`PUT` de la preferencia, solo la suya, 401 y 422) → `NotificationPreferenceServiceTest.findMine_withoutRow_returnsDisabled`, `NotificationPreferenceServiceTest.updateMine_upsertsTheCurrentUserAndReturnsTheValue`, `NotificationPreferenceControllerTest.put_withoutEmailEnabled_returns422WithoutCallingTheService`, `NotificationPreferenceControllerAuthenticationTest.get_withoutToken_returns401`, `NotificationPreferenceControllerAuthenticationTest.put_withoutToken_returns401AndSavesNothing`, `NotificationPreferenceRepositoryIntegrationTest.upsert_sameValueTwice_keepsOneRow`, `EmailNotificationIntegrationTest.criterion5_preferenceGetPutGet_onlyForTheCurrentUser`
  - Criterio 6 (`FAILED` no se reintenta, ni con otro evento ni al reiniciar) → `EmailNotificationListenerTest.on_notPending_doesNothing`, `EmailNotificationIntegrationTest.criterion6_failedIsNotRetriedOnAnotherEventOrRepublication`
  - Criterio 7 (`lifecycle` solo usa la raíz de `identity`) → `ModularityTests.modules_currentStructure_respectBoundaries`

- [x] `docs/api/openapi.json` regenerado (paso 6): solo añade `GET`/`PUT /api/v1/notification-preferences` y sus dos esquemas. Los métodos del controlador se llaman `getMyPreference` y `updateMyPreference` para no quitarle el `operationId` `findMine` a `GET /api/v1/incidents`.
- [x] `workspace.dsl` y ADR: los actualizó la #122 (ADR-0013 aceptado); no aplica.

## ¿Qué haría fallar esto?

- Riesgo 1: un correo duplicado (`NotificationCreated` solo se publica si `insertIfAbsent` inserta, y el envío solo actúa sobre `PENDING`) → se detecta con el criterio 4.
- Riesgo 2: un segundo intento (el listener de envío nunca relanza; un `FAILED` o `SENT` no se vuelve a tocar) → se detecta con el criterio 6.
- Riesgo 3: el fallo del correo revierte la acción (el envío va en otro listener, después del commit) → se detecta con el criterio 3.
- Riesgo 4: la dirección aparece en los logs → se detecta con `EmailNotificationListenerTest`.
- Riesgo 5: la app no arranca sin SMTP (`ObjectProvider`) → se detecta con `BackendApplicationTest` sin `spring.mail.host`.
- Riesgo 6: `lifecycle` usa clases internas de `identity` → se detecta con `ModularityTests`.

## Riesgos y notas

- **Un SMTP que no responde:** sin tiempos de espera, JavaMail espera indefinidamente y deja colgado el hilo del listener con su transacción abierta. Por eso `application.yml` fija `connectiontimeout`, `timeout` y `writetimeout` a 5000 ms: pasado ese tiempo el envío falla y la entrega queda en `FAILED`.
- **Ventana entre enviar y confirmar:** si el SMTP acepta el correo y la transacción del listener no llega a confirmar (caída justo entonces), la notificación sigue en `PENDING` y el registro la reenviaría al arrancar: un segundo correo. Es muy improbable y entra en D-L12.
- **Conflictos esperables:** `CHANGELOG.md`, `AGENTS.md` y `docs/api/openapi.json` con cualquier PR que entre antes. Triviales.
