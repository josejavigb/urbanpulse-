# Plan · 006 · Cierre automático de incidencias resueltas

Spec: [spec.md](spec.md) · Issue: **#104** (una sola PR con plan, código, tests y documentación, `Closes #104`) · Depende de la #119 (spec `lifecycle/002`): se apila sobre ella

> **Nota (2026-12-27):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) quita los dos estados del texto de la auditoría. El del cierre por plazo lleva solo el motivo.

## Contexto

RF12: una incidencia resuelta se cierra sola si nadie la reabre en N días, y el cierre queda en el historial como una acción del sistema. La spec 006 pasa a `aprobada` con este plan. No toca `incidents` ni `identity`, no añade endpoints y no añade dependencias a `pom.xml`.

## Hechos comprobados (rama de la #119, `55c4b94`)

- `StatusChangeService.apply` lee `currentUserId()`, y después `changeStatus`, guarda el `StatusChange` y publica `IncidentStatusChanged` y la auditoría, todo en la misma transacción.
- `IncidentService.changeStatus` no usa el usuario actual: sirve desde una tarea. `REOPENED → CLOSED` no está permitido.
- `status_changes.actor_id` es `not null`, y el índice `(incident_id, created_at desc, id desc)` ya existe.
- `IncidentStatusChanged.actorId` y `StatusChangeResponse.actorId` son `Long`, y el esquema OpenAPI no los marca como obligatorios: admiten `null` sin cambiar el contrato.
- `NotificationListener` compara el actor con `Objects.equals`: con actor nulo, avisa al ciudadano.
- `AuditableAction` y `audit_logs.actor_id` admiten un actor nulo ("acción del sistema").
- `@EnableScheduling` y `@EnableAsync` ya están en `urbancontext.config.UrbanContextConfiguration`, con el bean `Clock` `urbanContextClock`.
- Las migraciones de la #119 y la #120 llegan hasta `V202610301510`.

## Decisiones de este plan (a aprobar junto con él)

1. **`apply` recibe el actor** en lugar de leerlo. Las acciones manuales le pasan `currentUserId()` en el mismo punto que hoy, así que su comportamiento no cambia.
2. **`closeResolvedByDeadline(incidentId, resolvedBefore, deadlineDays)`** en `StatusChangeService` (el instante de corte `resolvedBefore` se añadió con la decisión 10): sin rol ni usuario actual, actor `null` y el motivo `Cierre automático por plazo: N días resuelta sin reabrir`. Solo lo llama la tarea: `AutoCloseTask` está en el paquete raíz de `lifecycle` y el método es package-private, así que ningún otro módulo puede cerrar incidencias sin rol (sugerencia de revisión de la #124).
3. **La auditoría reutiliza `LifecycleAudit`:** `INCIDENT_CLOSED`, actor `null` y el detalle `RESOLVED → CLOSED. Motivo: Cierre automático por plazo: …`.
4. **Una transacción por incidencia:** la tarea `AutoCloseTask` no es transaccional y llama al servicio a través del proxy de Spring, una vez por candidata. El evento y la auditoría se publican dentro de esa transacción.
5. **Errores:** un 409 (`INVALID_STATUS_TRANSITION` o `INCIDENT_LOCKED`) se registra y se ignora; cualquier otro fallo se registra con el id de la incidencia, y la tarea sigue con las demás.
6. **Selección** con una consulta de `StatusChangeRepository` que devuelve solo los ids: último `StatusChange` hacia `RESOLVED` y anterior a `ahora − N días`. Sin índice nuevo: el `not exists` usa el que ya existe.
7. **Configuración propia** `lifecycle.config.LifecycleConfiguration`: `@EnableScheduling`, `@EnableAsync` y un `Clock` `lifecycleClock`, sin depender de `urbancontext`. El bean lleva `defaultCandidate = false` y solo se inyecta con `@Qualifier("lifecycleClock")`: el registro de publicaciones de Spring Modulith pide un `Clock` sin calificador, y con dos candidatos la aplicación no arrancaba. Así sigue recibiendo `urbanContextClock`, como antes.
8. **Propiedades:** `urbanpulse.lifecycle.auto-close-days` (`URBANPULSE_AUTO_CLOSE_DAYS`, 7) y `urbanpulse.lifecycle.auto-close-cron` (`URBANPULSE_AUTO_CLOSE_CRON`, `0 0 3 * * *`; `-` la desactiva).
9. **`DatabaseMigrationTest`:** el test de columnas obligatorias de `status_changes` deja de incluir `actor_id`, porque la spec lo cambia a propósito.
10. **El plazo se vuelve a comprobar dentro de la transacción del cierre** (sugerencia de revisión de la #124). Las candidatas se eligen antes del bucle: si mientras tanto alguien reabre la incidencia y la vuelve a resolver, su plazo empieza de nuevo. `closeResolvedByDeadline` recibe el mismo instante de corte que la selección, toma primero el bloqueo de fila (`IncidentService.findByIdForUpdate`) y comprueba con `StatusChangeRepository.isLastChangeOf` que el último cambio sigue siendo un `RESOLVED` anterior al corte. Esa consulta comparte la condición JPQL con la selección, así que el criterio no se duplica. Si ya no se cumple, no cierra y la tarea lo registra en `info` con el id. `changeStatus` no vuelve a esperar, porque el bloqueo ya es de esta transacción. Con esto, una incidencia que un operador ya ha cerrado se descarta antes del 409; el 409 queda para `INCIDENT_LOCKED`.

## Pasos

Uno cada vez; cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (preparación).
- Rama `feature/lifecycle-auto-close` desde `feature/lifecycle-assignment` (#119).
- Este plan y la spec en `estado: aprobada`.
- Verificar: `./mvnw -B verify` como línea base: 1136 tests, en verde.
- [x] Hecho

### 1. Migración y entidad (primero el test)
- Ficheros: `db/migration/V202610301600__lifecycle_allow_system_actor.sql` y `lifecycle/domain/StatusChange.java` (`actorId` sin `nullable = false`).
- Test que lo demuestra:
  - `lifecycle/domain/StatusChangeTest`: `record` con actor `null` guarda el resto de campos.
  - `DatabaseMigrationTest`: `statusChanges_afterMigrations_haveOnlyReasonAndActorNullable` (adapta el existente).
- Verificar: `./mvnw -Dtest='StatusChangeTest,DatabaseMigrationTest,BackendApplicationTest' test`
- [x] Hecho

### 2. Servicio y selección (primero el test)
- Ficheros: `lifecycle/StatusChangeService.java`, `lifecycle/domain/StatusChangeRepository.java`, y el javadoc de `lifecycle/IncidentStatusChanged.java` y `lifecycle/StatusChangeResponse.java`.
- Test que lo demuestra:
  - `lifecycle/StatusChangeServiceTest`:
    - `closeResolvedByDeadline` cierra sin tocar `CurrentUserService`, guarda `RESOLVED → CLOSED` con actor nulo y el motivo, y publica `IncidentStatusChanged` con actor nulo;
    - la auditoría es `INCIDENT_CLOSED`, con actor nulo y el detalle del cierre automático, después de guardar;
    - un 409 de `changeStatus` se propaga sin guardar ni publicar.
  - `lifecycle/domain/StatusChangeRepositoryIntegrationTest`:
    - entra la incidencia cuyo último cambio es `RESOLVED` anterior al instante;
    - no entra si es posterior;
    - no entra si después se reabrió o se cerró;
    - con dos cambios en el mismo instante, decide el `id`.
  - `lifecycle/notification/NotificationListenerTest`: un `IncidentStatusChanged` con actor nulo avisa al dueño.
- Verificar: `./mvnw -Dtest='StatusChangeServiceTest,StatusChangeRepositoryIntegrationTest,NotificationListenerTest,StatusChangeIntegrationTest,ModularityTests' test`
- [x] Hecho

### 3. Configuración y tarea programada (primero el test)
- Ficheros: `lifecycle/config/LifecycleConfiguration.java`, `lifecycle/AutoCloseTask.java` y `application.yml`.
- Test que lo demuestra: `lifecycle/AutoCloseTaskTest` (Mockito, `Clock` fijo):
  - pide las candidatas con `RESOLVED` y `ahora − 7 días`, y con 3 días si la propiedad vale 3 (criterio 10);
  - cierra cada candidata con el plazo y devuelve cuántas cerró;
  - un 409 `INVALID_STATUS_TRANSITION` o `INCIDENT_LOCKED` se ignora y sigue con las demás (criterio 5);
  - otro fallo queda en el log con el id y sigue con las demás (criterio 6);
  - sin candidatas, no llama al servicio;
  - un plazo negativo se rechaza al crear la tarea.
- Verificar: `./mvnw -Dtest='AutoCloseTaskTest,ModularityTests,BackendApplicationTest' test`
- [x] Hecho

### 4. Integración de punta a punta
- Ficheros: solo los tests de este paso.
- Test que lo demuestra (Testcontainers; la incidencia se pone en `RESOLVED` con un `UPDATE` y su `StatusChange` `IN_PROGRESS → RESOLVED` se inserta con la fecha de hace N días; el cron se desactiva en los tests con `urbanpulse.lifecycle.auto-close-cron=-`, porque la tarea la llaman ellos):
  - `lifecycle/AutoCloseIntegrationTest`:
    - criterio 1: resuelta hace 8 días → `CLOSED`, `StatusChange` `RESOLVED → CLOSED` con `actor_id` nulo y `IncidentStatusChanged` con actor nulo;
    - criterio 2: resuelta hace 6 días → no cambia;
    - criterio 3: resuelta y reabierta → no cambia;
    - criterio 4: con un comentario del ciudadano después de resolver → se cierra;
    - criterio 5: una candidata que el operador ya cerró (selección simulada con un espía del repositorio) → 409 ignorado, y la otra se cierra;
    - criterio 6: una candidata que falla con otro error (id inexistente, 404) → queda en el log con su id, y la otra se cierra;
    - criterio 7: el ciudadano tiene el aviso del cierre en `GET /api/v1/notifications`;
    - criterio 8: `GET /api/v1/incidents/{id}/status-changes` muestra el último cambio con `actorId` nulo, al personal y al dueño;
    - criterio 9: dos ejecuciones seguidas → un solo `RESOLVED → CLOSED`, un aviso y una auditoría;
    - auditoría: `audit_logs` tiene `INCIDENT_CLOSED` con `actor_id` nulo y el detalle del cierre automático;
    - transacción: con una `CHECK (false) NOT VALID` temporal en `status_changes`, la incidencia sigue en `RESOLVED` y no quedan ni la publicación en `event_publication` ni la auditoría.
  - `lifecycle/AutoCloseDeadlinePropertyIntegrationTest` (`auto-close-days=2`), criterio 10: resuelta hace 3 días → se cierra; hace 1 día → no.
  - Que el resto del ciclo de vida no cambia lo demuestran `StatusChangeServiceTest`, `StatusChangeIntegrationTest` e `IncidentLifecycleControllerTest`, sin tocarlos.
- Verificar: `./mvnw -Dtest='AutoCloseIntegrationTest,AutoCloseDeadlinePropertyIntegrationTest' test`
- [x] Hecho

### 5. Documentación de cierre
- Ficheros:
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L15 y D-L16.
  - `docs/deployment.md`: las dos variables nuevas en la tabla de configuración.
  - `AGENTS.md`, "Estado de implantación": una línea sobre las acciones del sistema (actor nulo).
  - `CHANGELOG.md` (`Added`).
- Test que lo demuestra: ninguno (solo documentación).
- La spec pasa a `estado: implementada` y este plan queda con los pasos marcados.
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: 1167 tests, 0 fallos (línea base 1136), con `ModularityTests` y `OpenApiContractTest` en verde.
- [x] `docs/api/openapi.json` sin cambios (si `OpenApiContractTest` dijera otra cosa, se regenera).
- [x] Subagente `spec-verifier` con la ruta de la spec: listo; se desactiva el cron en los tests para que no corra a la vez que ellos.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (resuelta hace más de N días → `CLOSED`, `StatusChange` con actor nulo, evento) → `StatusChangeServiceTest.closeResolvedByDeadline_savesTheDeadlineReasonAndPublishesEventWithNullActor`, `StatusChangeRepositoryIntegrationTest.findIncidentIdsWhoseLastChangeIs_resolvedBeforeTheInstant_returnsIt`, `AutoCloseIntegrationTest.closeExpired_resolvedLongerThanTheDeadline_closesWithSystemActorAndPublishesEvent`
  - Criterio 2 (resuelta hace menos de N días → no cambia) → `StatusChangeRepositoryIntegrationTest.findIncidentIdsWhoseLastChangeIs_resolvedAtOrAfterTheInstant_skipsIt`, `AutoCloseIntegrationTest.closeExpired_resolvedWithinTheDeadline_keepsItResolved`
  - Criterio 3 (reabierta después → no se cierra) → `StatusChangeRepositoryIntegrationTest.findIncidentIdsWhoseLastChangeIs_reopenedOrClosedAfterResolving_skipsIt`, `AutoCloseIntegrationTest.closeExpired_reopenedAfterResolving_keepsItReopened`
  - Criterio 4 (un comentario no reinicia el plazo) → `AutoCloseIntegrationTest.closeExpired_withCitizenCommentAfterResolving_closesAnyway`
  - Criterio 5 (409 → se ignora y sigue) → `AutoCloseTaskTest.closeExpired_withInvalidTransition_ignoresItAndGoesOn`, `AutoCloseTaskTest.closeExpired_withLockedIncident_ignoresItAndGoesOn`, `AutoCloseIntegrationTest.closeExpired_whenAnOperatorClosedItFirst_skipsItAndClosesTheRest`, `AutoCloseIntegrationTest.closeExpired_whenAnotherTransactionHoldsTheIncident_ignoresThe409AndClosesTheRest`
  - Criterio 6 (otro fallo → log con el id y sigue) → `AutoCloseTaskTest.closeExpired_withAnotherFailure_logsTheIncidentIdAndGoesOn`, `AutoCloseIntegrationTest.closeExpired_whenOneFails_logsItsIdAndClosesTheRest`
  - Criterio 7 (el ciudadano recibe el aviso) → `NotificationListenerTest.onStatusChanged_bySystem_notifiesTheReporter`, `AutoCloseIntegrationTest.closeExpired_notifiesTheCitizen`
  - Criterio 8 (historial con `actorId` nulo) → `AutoCloseIntegrationTest.closeExpired_historyShowsNullActorToStaffAndOwner`
  - Criterio 9 (dos ejecuciones → un solo cierre) → `AutoCloseIntegrationTest.closeExpired_twice_closesOnlyOnce`
  - Criterio 10 (la propiedad cambia el plazo) → `AutoCloseTaskTest.closeExpired_withAnotherDeadline_movesTheCutoff`, `AutoCloseDeadlinePropertyIntegrationTest.closeExpired_withTwoDays_closesAfterThreeAndKeepsAfterOne`
  - Criterio 11 (reabierta y vuelta a resolver durante la ejecución → no se cierra; revisión de la #124, decisión 10) → `AutoCloseIntegrationTest.closeExpired_whenReopenedAndResolvedAgainDuringTheRun_doesNotCloseIt` (`@Tag("regression")`), `StatusChangeServiceTest.closeResolvedByDeadline_whenItNoLongerMeetsTheDeadline_returnsFalseAndChangesNothing`, `AutoCloseTaskTest.closeExpired_whenTheCandidateNoLongerMeetsTheDeadline_logsItAndDoesNotCountIt`, `StatusChangeRepositoryIntegrationTest.isLastChangeOf_withTheSameCriterionAsTheSelection_answersForOneIncident`
- [x] `workspace.dsl` y ADR: `lifecycle` ya está en `workspace.dsl` y ningún ADR cambia; no aplica.

## ¿Qué haría fallar esto?

- Riesgo 1: cerrar una incidencia reabierta (la selección mira el último cambio, y `REOPENED → CLOSED` no está permitido) → se detecta con el criterio 3.
- Riesgo 2: cerrar dos veces (la segunda vez la incidencia ya no es candidata, y si lo fuera, daría 409) → se detecta con el criterio 9.
- Riesgo 3: un fallo detiene la tarea (una transacción por incidencia y un `catch` por candidata) → se detecta con los criterios 5 y 6.
- Riesgo 4: queda un evento o una auditoría sin cierre (se publican dentro de la transacción) → se detecta con el test de la `CHECK (false)`.
- Riesgo 5: una acción manual queda sin actor (solo `closeResolvedByDeadline` pasa `null`) → se detecta con los tests existentes, que siguen comprobando el actor.
- Riesgo 6: `lifecycle` depende de `urbancontext` → se detecta con `ModularityTests`.

## Riesgos y notas

- **Dependía de la #119:** hasta que se fusionó, este PR mostraba también sus cambios y quedó en borrador.
- **Ficheros compartidos con la #119 y la #120:** `CHANGELOG.md` y `DatabaseMigrationTest.java`. Conflictos triviales.
- **Una sola instancia (D-L15):** con varias, la tarea correría en cada una; el 409 evita el doble cierre.
