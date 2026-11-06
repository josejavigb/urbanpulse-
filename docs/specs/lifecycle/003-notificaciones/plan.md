# Plan · 003 · Notificaciones en la app

Spec: [spec.md](spec.md) · Issue: **#32** (una sola PR con spec, plan y código, `Closes #32`)

## Contexto

RF14: avisar dentro de la app de los cambios relevantes de una incidencia sin que la acción que los provoca espere. Al ciudadano, cuando su incidencia cambia de estado o le piden información; al operador, cuando el ciudadano responde a lo que le pidió. La spec 003 está en `develop` (#87, revisada en la #99). Este plan la completa con dos cambios en la propia spec (paso 1) y la construye.

Este plan añade al módulo `lifecycle`:
- La entidad `Notification` y la tabla `notifications`, con una clave única por evento y destinatario.
- El evento `InformationRequested`, que publica "solicitar información".
- Tres listeners asíncronos, idempotentes: `IncidentStatusChanged`, `InformationRequested` y `CommentAdded`.
- `NotificationService` y 2 endpoints: listar mis notificaciones y marcar una como leída.

Y en `incidents` (P2): el evento `CommentAdded` y su publicación en `CommentService.add`. No hay dependencias nuevas en `pom.xml`.

## Hechos comprobados en `develop` (`7338e41`)

- **Infraestructura de eventos:**
  - `@EnableAsync` está activo para toda la aplicación desde `urbancontext/config/UrbanContextConfiguration` (#77).
  - `@ApplicationModuleListener` (asíncrono, después del commit y en su propia transacción) ya lo usan `identity/audit/AuditLogListener` y `urbancontext/events/IncidentUrbanContextListener`.
  - El registro JDBC de publicaciones (PR #82) no está: la #82 sigue abierta y en conflicto. Sin él, un evento cuyo listener falla no se reenvía (deuda D-L10, paso 1).
- **Idempotencia, precedente:** `AuditLogRepository.insertIfAbsent` hace `insert … on conflict (event_id) do nothing` en SQL nativo. Se copia esa forma.
- **Tests de listeners asíncronos:** `AuditLogListenerIntegrationTest` espera con Awaitility, ya disponible, y publica dentro de un `TransactionTemplate` para que el listener reciba el evento tras el commit.
- **`lifecycle`:**
  - `IncidentStatusChanged(incidentId, fromStatus, toStatus, actorId, occurredAt)` se publica en `StatusChangeService.apply`. `occurredAt` es el `createdAt` del `StatusChange`, truncado a microsegundos.
  - `StatusChangeService.requestInfo` guarda `REPORTED → REPORTED`, descarta lo que devuelve `save` y no publica nada. `StatusChangeServiceTest.requestInfo_inReported_…` comprueba `verifyNoInteractions(eventPublisher)`.
- **`incidents`:**
  - `IncidentService.findById` devuelve `IncidentResponse` (con `title` y `reporterId`) sin mirar el usuario actual: vale dentro de un listener.
  - `CommentService.add` no tiene `ApplicationEventPublisher`, y `CommentAdded` no existe.
  - D-02 sigue abierta: `IncidentService` no tiene ninguna lectura con bloqueo.
  - D-18 (solo el dueño comenta) y D-21 (no se avisa al operador) siguen abiertas.
- **`Incident.title`:** hasta 200 caracteres (`IncidentCreateRequest`). El motivo, hasta 2000.

## Decisiones de este plan (a aprobar junto con él)

1. **Clave de idempotencia (`event_key`), opción (a)**, derivada solo de campos del evento, así que un evento reenviado da siempre la misma clave:
   - `IncidentStatusChanged:<incidentId>:<toStatus>:<occurredAt>`;
   - `InformationRequested:<incidentId>:<occurredAt>`;
   - `CommentAdded:<commentId>`.

   `occurredAt` se escribe con `Instant.toString()`. Dos cambios de la misma incidencia al mismo estado en el mismo microsegundo compartirían clave; se acepta. Cierra la pregunta abierta de la spec (paso 1).
2. **Inserción idempotente en SQL nativo:** `NotificationRepository.insertIfAbsent` con `on conflict (event_key, recipient_id) do nothing`, como `AuditLogRepository`. Un evento repetido no duplica la notificación ni hace fallar el listener.
3. **Un solo componente de listeners**, `lifecycle/notification/NotificationListener`, con un método por evento. Es interno de `lifecycle`. Lee el título y el `reporterId` con `IncidentService.findById` y el actor del evento; nunca llama a `currentUserId()`.
4. **No se avisa a quien hace el cambio (decisión 2 de la spec):** si `actorId` del evento es el `reporterId`, no se crea nada. Vale para `IncidentStatusChanged` y para `InformationRequested`.
5. **Solicitud pendiente (decisión 3 de la spec):** el listener de `CommentAdded` solo actúa si `authorId == reporterId`. Busca el último `StatusChange` de la incidencia con `createdAt` **anterior** a `CommentAdded.createdAt` (consulta nueva en `StatusChangeRepository`). Si es `REPORTED → REPORTED`, avisa a su `actorId`.
6. **Mensajes redactados con una plantilla fija** en `lifecycle/notification/NotificationMessages`, con los estados en español ("validada", "rechazada", …). `message` hasta 2400 caracteres: título (200), motivo (2000) y el texto de la plantilla.
7. **`InformationRequested` en la raíz de `lifecycle`**, como `IncidentStatusChanged`. `requestInfo` lo publica en la misma transacción, con el `createdAt` del `StatusChange` guardado como `occurredAt`. Sigue sin publicar `IncidentStatusChanged`.
8. **`CommentAdded` en la raíz de `incidents`** y su publicación en `CommentService.add`, en la misma transacción. Es código de P2: lo hace P3 y lo revisa Fernando en la PR. Cierra la D-21.
9. **Marcar como leída es idempotente** (criterio 7): si ya lo estaba, responde 200 igual. Una notificación que no existe o es de otra persona da 404 `NOTIFICATION_NOT_FOUND`, igual en los dos casos.
10. **Lectura con bloqueo en `requestInfo`: petición pendiente a P2**, igual que en la spec 002 (decisión 13). Hasta que P2 cierre su D-02, `requestInfo` lee con `findById` sin bloqueo (deuda D-L9, paso 1). Superado: desde la spec 002 `requestInfo` lee con `IncidentService.findByIdForUpdate` (#114) y la D-L9 está cerrada.
11. **Sin reenvío hasta la #82:** esta spec no activa el registro JDBC por su cuenta (decisión 5 de la spec). Un listener que falla pierde el evento (deuda D-L10). El plan no prueba el reenvío tras reinicio. Superado: la #82 ya está en `develop` y la D-L10 está cerrada (spec 002).

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde, salvo `OpenApiContractTest` entre los pasos 6 y 7: la instantánea se regenera en el paso 7. En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (preparación).
- Rama `feature/in-app-notifications` desde `develop` actualizado.
- Verificar: `./mvnw -B verify` como línea base: anotar el número de tests.
- [x] Hecho

### 1. Spec, deuda y este plan (solo documentación)
- Ficheros:
  - `docs/specs/lifecycle/003-notificaciones/spec.md`:
    - Criterio 5: promete solo lo verificable hoy (lo confirmado no se revierte y un evento repetido no duplica la notificación). El reenvío tras reinicio queda pendiente de la #82 (D-L10).
    - Decisión 6 y "Preguntas abiertas": la clave queda con la opción (a) (decisión 1 de este plan) y la pregunta se cierra.
    - "Datos": `message` hasta 2400 caracteres y `event_key` hasta 120.
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L9 (sin bloqueo en `requestInfo`, hasta que P2 cierre su D-02) y D-L10 (sin reenvío de notificaciones hasta la #82, equivalente a la D-I2 de `identity`). D-L8 la usa ya la rama de la spec 002 (PR #100).
  - Este `plan.md`.
- Test que lo demuestra: ninguno (solo documentación).
- Verificar: solo documentación; sin tests.
- [x] Hecho

### 2. Migración, entidad y repositorio (primero el test)
- Ficheros:
  - **`db/migration/V202610291000__lifecycle_create_notifications.sql`:** `id`, `recipient_id`, `incident_id`, `message varchar(2400)`, `read boolean not null default false`, `event_key varchar(120)` y `created_at`. Con `notifications_pkey`, `notifications_event_key_recipient_id_key` e índice `notifications_recipient_created_idx`. Cabecera que explica por qué no hay FK (ADR-0003). Marca de tiempo posterior a la última migración de `develop`.
  - **`lifecycle/domain/Notification.java`:** entidad con la fábrica `Notification.create(recipientId, incidentId, message, eventKey, createdAt)` y `markRead()`.
  - **`lifecycle/domain/NotificationRepository.java`:** `insertIfAbsent` nativo; primera página y página siguiente por keyset con `Limit`, copiados de `CommentRepository`; `findByIdAndRecipientId`.
- Test que lo demuestra:
  - **`lifecycle/domain/NotificationTest`:** la fábrica guarda todos los campos, empieza con `read = false`, trunca `createdAt` a micros y no tiene setters públicos; `markRead()` deja `read = true` y es idempotente.
  - **En `DatabaseMigrationTest`:** `notifications` sin FK; la restricción `notifications_event_key_recipient_id_key`; el índice `(recipient_id, created_at DESC, id DESC)`; `read` con `false` por defecto.
  - **`lifecycle/domain/NotificationRepositoryIntegrationTest`** (Testcontainers):
    - `insertIfAbsent` dos veces con la misma clave y el mismo destinatario deja una fila y devuelve 0 la segunda vez; con otro destinatario, dos filas;
    - el listado por destinatario, del más reciente al más antiguo, con cursor y desempate por `id`;
    - `findByIdAndRecipientId`.
- Verificar: `./mvnw -Dtest='NotificationTest,NotificationRepositoryIntegrationTest,DatabaseMigrationTest,BackendApplicationTest' test`
- [x] Hecho

### 3. `InformationRequested` y `CommentAdded` (primero el test)
- Ficheros:
  - `lifecycle/InformationRequested.java`: `record(Long incidentId, Long actorId, String reason, Instant occurredAt)`.
  - `lifecycle/StatusChangeService.java`: `requestInfo` usa el `StatusChange` que devuelve `save` y publica `InformationRequested`.
  - `lifecycle/domain/StatusChangeRepository.java`: `findFirstByIncidentIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc`.
  - **`incidents/CommentAdded.java` (P2):** `record(Long incidentId, Long commentId, Long authorId, Instant createdAt)`, en el paquete raíz.
  - **`incidents/CommentService.java` (P2):** recibe `ApplicationEventPublisher` y publica `CommentAdded` tras guardar el comentario.
- Test que lo demuestra:
  - **`StatusChangeServiceTest`:** el test `requestInfo_inReported_…` deja de comprobar `verifyNoInteractions(eventPublisher)`. Comprueba que se publica un `InformationRequested` con el incidente, el actor, el motivo y el `createdAt` del `StatusChange` guardado, y **ningún** `IncidentStatusChanged`. No se debilita: lo exige la spec 003 (decisión 1). Fuera de `REPORTED` sigue sin publicar nada.
  - **`CommentServiceTest` (P2):** el constructor recibe `ApplicationEventPublisher`. Un test nuevo comprueba que `add` publica `CommentAdded` con el id del comentario guardado, su autor y su `createdAt`, y que en un estado final (409) no publica nada.
  - **`StatusChangeRepositoryIntegrationTest`:** la consulta nueva devuelve el último cambio anterior a un instante, y nada si no hay ninguno.
- Verificar: `./mvnw -Dtest='StatusChangeServiceTest,CommentServiceTest,StatusChangeRepositoryIntegrationTest,CommentIntegrationTest,ModularityTests' test`
- [x] Hecho

### 4. Listeners (primero el test)
- Ficheros:
  - `lifecycle/notification/NotificationListener.java`: un `@ApplicationModuleListener` por evento.
  - `lifecycle/notification/NotificationMessages.java`: las plantillas y los nombres de los estados en español.
  - `lifecycle/notification/EventKeys.java`: las tres claves de la decisión 1.
- Test que lo demuestra: `lifecycle/notification/NotificationListenerTest`, con Mockito (`IncidentService`, `StatusChangeRepository` y `NotificationRepository`):
  - **`IncidentStatusChanged`:** avisa al `reporterId` con el título y el estado nuevo, con la clave de la decisión 1; si el actor es el propio ciudadano (criterio 2), no inserta nada.
  - **`InformationRequested`:** avisa al ciudadano con el motivo (criterio 3).
  - **`CommentAdded`** (criterio 4):
    - si el último cambio anterior al comentario es `REPORTED → REPORTED`, avisa a su actor;
    - si es otro cambio, o no hay ninguno, no inserta nada;
    - si el autor no es el dueño, no inserta nada.
  - El mismo evento dos veces llama dos veces a `insertIfAbsent` con la misma clave y el mismo destinatario.
  - Tests añadidos durante el build (no estaban en el plan aprobado):
    - `lifecycle/notification/EventKeysTest`: las tres claves de la decisión 1 y que la más larga cabe en `event_key` (120).
    - `lifecycle/notification/NotificationMessagesTest`: cada valor de `IncidentStatus` tiene su plantilla, sin excepción.
    - `lifecycle/notification/NotificationListenerIntegrationTest` (Testcontainers y Awaitility, como `AuditLogListenerIntegrationTest`): el aviso llega tras el commit, un evento repetido deja una sola fila y una transacción deshecha no avisa. Sin aserciones de tiempo.
- Verificar: `./mvnw -Dtest='NotificationListenerTest,EventKeysTest,NotificationMessagesTest,NotificationListenerIntegrationTest,ModularityTests' test`
- [x] Hecho

### 5. Servicio de consulta (primero el test)
- Ficheros (raíz de `lifecycle`, API pública):
  - `NotificationResponse.java`: el record de la spec.
  - `NotificationNotFoundException.java`: extiende `DomainException` (404, `NOTIFICATION_NOT_FOUND`).
  - `NotificationService.java`: `findMine(pageSize, pageToken)` (`readOnly`) y `markRead(id)` (`@Transactional`). El usuario sale de `currentUserId()`; sin sesión, 401. No pide ningún rol: cualquier usuario autenticado ve las suyas.
- Test que lo demuestra: `lifecycle/NotificationServiceTest`, con Mockito:
  - `findMine`: primera página y página con token del usuario actual; un token ilegible da 400 antes de consultar.
  - `markRead`: la marca y devuelve la respuesta; si ya estaba leída, responde igual; si no existe o es de otra persona, 404 `NOTIFICATION_NOT_FOUND`.
- Verificar: `./mvnw -Dtest='NotificationServiceTest,ModularityTests' test`
- [x] Hecho

### 6. Controlador (primero el test)
- Ficheros: `lifecycle/web/NotificationController.java`.
- Test que lo demuestra: `lifecycle/web/NotificationControllerTest`, con `@WebMvcTest` y `@MockitoBean NotificationService`:
  - `GET /api/v1/notifications`: 200 con `CursorPage`; por defecto pasa 20 y `null`; `pageSize` 0 o 101 da 422 sin llamar al servicio; 400 `INVALID_PAGE_TOKEN`; 401.
  - `POST /api/v1/notifications/{id}:read`: 200 con `NotificationResponse`; 404 `NOTIFICATION_NOT_FOUND`; 401.
- Verificar: `./mvnw -Dtest='NotificationControllerTest,ModularityTests' test`
- [x] Hecho

### 7. Integración de punta a punta e instantánea OpenAPI
- Ficheros: solo los tests de este paso.
- Test que lo demuestra: `lifecycle/NotificationIntegrationTest`, con `@SpringBootTest`, `@AutoConfigureMockMvc`, Testcontainers y Awaitility, sin `@Transactional`. Usa el helper `asUser(id, Role)` de `StatusChangeIntegrationTest`, con `requireAnyRole(any(Role[].class))`.
  - **Criterio 1:** un operador valida y la notificación del ciudadano aparece después, esperada con Awaitility. Sin aserciones de tiempo: se comprueba que el listener corre en un hilo distinto al de la petición, anotándolo con un `@MockitoSpyBean` de `NotificationRepository`.
  - **Criterio 2:** el ciudadano reabre su propia incidencia y no recibe nada.
  - **Criterio 3:** solicitar información crea la notificación con el motivo.
  - **Criterio 4:** el dueño comenta tras una solicitud y avisa al operador; un comentario sin solicitud pendiente no avisa.
  - **Criterio 5** (el reformulado en el paso 1):
    - con una `CHECK (false)` temporal en `notifications`, que se quita en un `finally`, la acción responde 200 y el cambio de estado queda confirmado;
    - publicar el mismo evento dos veces deja una sola notificación.
  - **Criterios 6 y 7:** por HTTP, cada usuario solo ve las suyas; marcar dos veces responde igual; la de otro da 404.
- Instantánea OpenAPI: traer `develop` a la rama y `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`. Solo deben aparecer los 2 endpoints y los esquemas `NotificationResponse` y `CursorPageNotificationResponse`. Va en su propio commit.
- Verificar: `./mvnw -Dtest='NotificationIntegrationTest,OpenApiContractTest' test`
- [x] Hecho

### 8. Deuda y CHANGELOG
- Ficheros:
  - `docs/specs/incidents/deuda-tecnica.md`: la D-21 pasa a cerrada (`CommentAdded`, spec `lifecycle/003`). Es de P2: lo revisa Fernando.
  - `docs/specs/lifecycle/deuda-tecnica.md`: comprobar que D-L9 y D-L10 coinciden con lo construido.
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`: notificaciones en la app (RF14), los 2 endpoints, los eventos `InformationRequested` y `CommentAdded` y la migración `notifications`.
- Test que lo demuestra: ninguno (solo documentación).
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 934, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (línea base en `develop`: 860).
- [x] Prueba manual con el perfil `dev`: el operador valida una incidencia del ciudadano; el ciudadano ve la notificación en `GET /api/v1/notifications` y la marca como leída. Hecha por Jose Javier el 2026-10-29 con el perfil `dev`.
- [x] Subagente `spec-verifier` con la ruta de la spec, y `/code-review` sobre el diff.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (cambio real de estado: avisa al ciudadano, sin esperar) → `NotificationListenerTest.onStatusChanged_byStaff_notifiesTheReporterWithTitleAndNewStatus`, `NotificationIntegrationTest.criterion1_statusChangedByOperator_notifiesTheReporterFromAnotherThread`
  - Criterio 2 (el ciudadano reabre la suya: sin aviso) → `NotificationListenerTest.onStatusChanged_byTheReporterItself_notifiesNobody`, `NotificationIntegrationTest.criterion2_citizenReopensOwnIncident_isNotNotified`
  - Criterio 3 (solicitar información: `InformationRequested` y aviso con el motivo) → `StatusChangeServiceTest.requestInfo_inReported_savesSameStatusAndPublishesOnlyInformationRequested`, `NotificationListenerTest.onInformationRequested_notifiesTheReporterWithTheReason`, `NotificationIntegrationTest.criterion3_requestInfo_notifiesTheReporterWithTheReason`
  - Criterio 4 (el dueño comenta con una solicitud pendiente: avisa al operador) → `CommentServiceTest.add_onOwnIncident_publishesCommentAddedWithTheSavedComment`, `NotificationListenerTest.onCommentAdded_byOwnerWithPendingRequest_notifiesTheOperatorWhoAsked`, `NotificationIntegrationTest.criterion4_ownerRepliesToPendingRequest_notifiesTheOperatorWhoAsked`, `NotificationIntegrationTest.criterion4_commentWithoutPendingRequest_notifiesNobody`
  - Criterio 5 (lo confirmado no se revierte y un evento repetido no duplica) → `NotificationRepositoryIntegrationTest.insertIfAbsent_sameKeyAndRecipientTwice_insertsOnceWithoutFailing`, `NotificationIntegrationTest.criterion5_whenTheNotificationFails_theConfirmedChangeIsKept`, `NotificationIntegrationTest.criterion5_sameEventTwice_leavesOneNotification`. El mecanismo de reenvío (`UrbanContextRestartIntegrationTest`) y la idempotencia (`insertIfAbsent`) se prueban por separado; sin test de extremo a extremo.
  - Criterio 6 (mis notificaciones, de la más reciente a la más antigua) → `NotificationRepositoryIntegrationTest.findFirstPageAndAfter_withSeveralNotifications_returnNewestFirst`, `NotificationControllerTest.listMine_withDefaults_passesPageSize20AndNullToken`, `NotificationIntegrationTest.criterion6_myNotifications_onlyMineNewestFirstAcrossPages`
  - Criterio 7 (marcar como leída, idempotente; 404 si no es suya) → `NotificationServiceTest.markRead_alreadyRead_answersTheSame`, `NotificationServiceTest.markRead_missingOrOthersNotification_throws404`, `NotificationControllerTest.markRead_ownNotification_returns200WithIt`, `NotificationIntegrationTest.criterion7_markRead_isIdempotentAndOthersGive404`
- [x] `docs/api/openapi.json` regenerado (paso 7).
- [x] `workspace.dsl` y ADR: `workspace.dsl` ya tiene el componente `lifecycle` y su relación de notificaciones, y ningún ADR cambia; no aplica.
- [x] La spec pasa a `estado: implementada`, en su propio commit.

## ¿Qué haría fallar esto?

- Riesgo 1: un evento repetido duplica la notificación (`insertIfAbsent` con la clave única) → se detecta con los tests de repositorio e integración.
- Riesgo 2: la acción espera a la notificación o se revierte si esta falla (`@ApplicationModuleListener` corre después del commit y en otro hilo) → se detecta con los criterios 1 y 5 en integración.
- Riesgo 3: un listener llama a `currentUserId()`, y daría siempre 401 → se detecta con los tests del listener, que no configuran ningún usuario actual.
- Riesgo 4: se avisa a quien hizo el cambio → se detecta con el criterio 2.
- Riesgo 5: "solicitar información" publica `IncidentStatusChanged` → se detecta con `StatusChangeServiceTest` y `StatusChangeIntegrationTest.realTransition_publishesEvent_andRequestInfoDoesNot`.
- Riesgo 6: `lifecycle` usa clases internas de `incidents` → se detecta con `ModularityTests`.
- Riesgo 7: la migración no pasa `validate` → se detecta con `BackendApplicationTest` en el paso 2.

## Riesgos y notas

- **Cambios en `incidents` (P2), los revisa Fernando en la PR:** `CommentAdded` en el paquete raíz, `CommentService` con `ApplicationEventPublisher` y su publicación en `add`, `CommentServiceTest` con el constructor nuevo, y la D-21 cerrada.
- **Test cambiado:** `StatusChangeServiceTest.requestInfo_inReported_…` comprueba ahora que se publica `InformationRequested` y no `IncidentStatusChanged`, en lugar de que no se publica nada. Se dice en la descripción de la PR.
- **Petición pendiente a P2:** una lectura con bloqueo (por ejemplo, `IncidentService.findByIdForUpdate`) para `requestInfo`, la misma que la spec 002 pide para la reasignación (D-L9).
- **Sin reenvío hasta la #82:** si un listener falla, el evento se pierde (D-L10). Cuando entre la #82, los listeners ya son idempotentes.
- **Hilo de los listeners:** `@EnableAsync` lo activa la configuración de P5. Si P5 la mueve o la quita, los listeners pasarían a correr en el hilo de la petición; lo detecta el criterio 1.
- **Se puede repartir en commits:** paso 1 (docs), 2, 3, 4, 5 y 6, 7 (integración e instantánea) y 8, todos en la misma PR con `Closes #32`.
