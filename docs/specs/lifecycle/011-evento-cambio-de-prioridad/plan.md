# Plan · 011 · Evento de cambio de prioridad

Spec: [spec.md](spec.md) · Issue: **#257** (una sola PR, la #289, con spec, plan, código, tests y documentación, `Closes #257`) · Solo toca `lifecycle`: lo revisa Javi (P4), primer consumidor del evento

## Contexto

`PriorityService.setPriority` (spec 004) guarda el `PriorityChange` y publica `shared.AuditableAction`, pero ningún evento de dominio. Este plan añade el evento público `IncidentPriorityChanged` y lo publica en la misma transacción, después de guardar el cambio y junto a la auditoría. Sin endpoints, sin migraciones y sin dependencias nuevas en `pom.xml`.

## Hechos comprobados en `develop` (`2170239`)

- **`PriorityService.setPriority`** es `@Transactional`: `requireAnyRole(OPERATOR)` → `currentUserId()` → `incidentService.changePriority` (404 y los 409) → `priorityChangeRepository.save(PriorityChange.record(...))` → `publishEvent(AuditableAction.of(..., saved.getCreatedAt()))`. El evento nuevo usa el mismo `saved` y su `createdAt`.
- **Eventos de `lifecycle`:** `IncidentStatusChanged(incidentId, fromStatus, toStatus, actorId, occurredAt)` es un `record` en el paquete raíz, sin anotaciones. `IncidentPriorityChanged` sigue la misma forma.
- **`incidents.IncidentPriority`** es pública (paquete raíz de `incidents`): `ModularityTests` no cambia.
- **Tests que se amplían:**
  - `PriorityServiceTest` (Mockito) ya tiene los casos de los criterios 1 a 4 para la auditoría: `setPriority_withoutPreviousPriority_savesChangeThenAuditsIt`, `setPriority_fromMediumToUrgent_recordsBothAndAuditsTheChange`, `setPriority_withoutSessionOrRole_propagatesAndTouchesNothing` y `setPriority_whenTheIncidentRejectsTheChange_savesAndAuditsNothing`.
  - `PriorityIntegrationTest` (`@SpringBootTest`, Testcontainers, `@RecordApplicationEvents`) ya tiene el fallo forzado del guardado (`CHECK (false) NOT VALID` en `priority_changes`) y la auditoría solo de los cambios confirmados.
- **Consumidor de prueba:** `IncidentCreatedEventIntegrationTest` registra un listener de prueba con `@Import` y sin `@Transactional` en la clase. Awaitility ya se usa en los tests de listeners asíncronos (`AuditLogListenerIntegrationTest`).
- **README del módulo** (`docs/specs/lifecycle/README.md`, "Eventos (ADR-0004)"): tabla evento → quién lo publica → quién lo consume.

## Decisiones de este plan (a aprobar junto con él)

1. **Publicar después de la auditoría**, en `setPriority`: guardar → `AuditableAction` → `IncidentPriorityChanged`. El orden entre los dos eventos no importa a ningún consumidor; se fija para que el test `InOrder` lo compruebe y el evento salga siempre del `PriorityChange` ya guardado (decisión 2 de la spec).
2. **Tests del consumidor en una clase nueva**, `PriorityChangedEventIntegrationTest`, sin `@Transactional` y con un `@ApplicationModuleListener` de prueba importado solo ahí. `PriorityIntegrationTest` usa `@RecordApplicationEvents` y no necesita el listener; separar evita que el listener asíncrono de prueba se cuele en sus tests.
3. **"Después del commit" se comprueba en el propio listener:** al recibir el evento, lee con `JdbcTemplate` (otra conexión) la prioridad de la incidencia y la guarda junto al evento. Si la lee ya cambiada, el evento llegó tras el commit.

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde. En cada paso, primero el test (rojo) y después el código. En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (preparación).
- `git fetch origin && git merge origin/develop` en `feature/priority-changed-event`. Spec en `estado: aprobada` (hecho con este plan).
- Verificar: `./mvnw -B verify` como línea base: anotar el número de tests.
- [x] Hecho: 1635 tests, `BUILD SUCCESS`.

### 1. El evento y su publicación en `PriorityService` (primero el test)
- Ficheros:
  - `lifecycle/IncidentPriorityChanged.java` (nuevo, paquete raíz, con el Javadoc del contrato de la spec).
  - `lifecycle/PriorityService.java`: `setPriority` publica `new IncidentPriorityChanged(incidentId, saved.getOldPriority(), saved.getNewPriority(), actorId, saved.getCreatedAt())` después del `AuditableAction`.
  - `lifecycle/PriorityServiceTest.java`.
- Test que lo demuestra, en `PriorityServiceTest` (Mockito, `ArgumentCaptor` sobre `publishEvent`):
  - criterio 1: sin prioridad → `HIGH` publica un `IncidentPriorityChanged` con el id, `oldPriority` nula, `HIGH`, el `actorId` y `occurredAt` igual al `createdAt` del `PriorityChange` guardado; `InOrder` guardar → auditoría → evento;
  - criterio 2: `MEDIUM → URGENT` lleva `oldPriority = MEDIUM` y `newPriority = URGENT`;
  - criterio 6 (parte unitaria): el `AuditableAction` y el evento llevan el mismo actor y el mismo instante;
  - criterio 3: `PriorityUnchangedException` (409) → `never().publishEvent(any(IncidentPriorityChanged.class))`;
  - criterio 4: 401, 403, 404 y 409 `INCIDENT_NOT_ACCEPTING_PRIORITY` → ningún `IncidentPriorityChanged` (se amplían los parametrizados que ya existen).
- Verificar: `./mvnw -Dtest='PriorityServiceTest,ModularityTests' test`
- [x] Hecho

### 2. Publicación contra PostgreSQL (primero el test)
- Ficheros: `lifecycle/PriorityIntegrationTest.java` (solo tests).
- Test que lo demuestra, con `ApplicationEvents` (`@RecordApplicationEvents`, ya en la clase):
  - criterios 1 y 2 por HTTP: un `IncidentPriorityChanged` con los datos de la fila de `priority_changes` (`occurredAt = created_at`);
  - criterio 3: 409 `PRIORITY_UNCHANGED` y ningún `IncidentPriorityChanged`;
  - criterio 4 (parte de integración): 422 sin motivo y ningún `IncidentPriorityChanged`;
  - criterio 6: en un cambio confirmado se publican un `IncidentPriorityChanged` y un `AuditableAction` `INCIDENT_PRIORITY_CHANGED` con el mismo `actorId` y el mismo instante (se amplía `setPriority_onlyAuditsTheChangesThatAreConfirmed`).
- Verificar: `./mvnw -Dtest=PriorityIntegrationTest test`
- [x] Hecho

### 3. Consumidor de prueba con `@ApplicationModuleListener` (primero el test)
- Ficheros: `lifecycle/PriorityChangedEventIntegrationTest.java` (nuevo, solo test), con el listener de prueba como clase anidada importada con `@Import` (decisión 2 del plan).
- Test que lo demuestra (`@SpringBootTest`, Testcontainers, sin `@Transactional`, `CurrentUserService` con `@MockitoBean` como `OPERATOR`, Awaitility):
  - criterio 7: un cambio confirmado llega al listener **una vez** (`await().atMost(...)` hasta 1 y `during(2 s)` sigue en 1), y la prioridad que el listener lee con `JdbcTemplate` al recibirlo ya es la nueva (decisión 3 del plan); su fila en `event_publication` queda con `completion_date`;
  - criterio 5: con el `CHECK (false) NOT VALID` temporal en `priority_changes` (mismo truco que `PriorityIntegrationTest`), `setPriority` falla, la prioridad no cambia, el listener no recibe nada durante 2 s y no queda ninguna fila de `IncidentPriorityChanged` en `event_publication`. La restricción se quita en un `finally`.
- Verificar: `./mvnw -Dtest='PriorityChangedEventIntegrationTest,ModularityTests' test`
- [x] Hecho

### 4. Documentación de cierre
- Ficheros:
  - `docs/specs/lifecycle/README.md`: fila de `IncidentPriorityChanged` en "Eventos (ADR-0004)" (lo publica `setPriority` en cada cambio real; lo consumirá `search` según el ADR-0019).
  - `CHANGELOG.md`: `Added` en `[Unreleased]`.
  - La spec pasa a `estado: implementada` y este plan queda con los pasos marcados.
- Test que lo demuestra: ninguno (solo documentación).
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde (pega aquí el resumen de la salida y compáralo con la línea base del paso 0).

  ```
  [INFO] Tests run: 1696, Failures: 0, Errors: 0, Skipped: 0
  [INFO] BUILD SUCCESS
  ```

  Línea base del paso 0: 1635. Esta rama añade 7 tests; el resto los trae `develop`, integrado antes de la verificación (UUID de la incidencia y almacenamiento de adjuntos).
- [x] Subagente `spec-verifier` con la ruta de la spec y `/code-review` sobre el diff.
  - `/code-review`: el test del criterio 5 con `CHECK (false)` falla dentro de `save`, antes de publicar, así que no demuestra que el evento solo llegue tras el commit. Se mantiene y se añade `setPriority_publishedButRolledBack_reachesNoListener`: deshace la transacción desde fuera después de publicar, y comprueba que el evento se publicó pero no llegó al listener ni dejó fila en `event_publication`. También, `PriorityServiceTest` vuelve a exigir exactamente las dos publicaciones de un cambio confirmado.
  - `spec-verifier`: listo, todos los criterios con su test y sin problemas de fronteras.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (sin prioridad → `HIGH`) → `PriorityServiceTest` (paso 1) y `PriorityIntegrationTest` (paso 2)
  - Criterio 2 (`MEDIUM → URGENT`) → `PriorityServiceTest` y `PriorityIntegrationTest`
  - Criterio 3 (misma prioridad, 409) → `PriorityServiceTest` y `PriorityIntegrationTest`
  - Criterio 4 (401, 403, 404, 409, 422) → `PriorityServiceTest` (401, 403, 404, 409) y `PriorityIntegrationTest` (422)
  - Criterio 5 (transacción deshecha) → `PriorityChangedEventIntegrationTest` (fallo del guardado y rollback después de publicar)
  - Criterio 6 (mismo actor e instante que la auditoría) → `PriorityServiceTest` y `PriorityIntegrationTest`
  - Criterio 7 (una vez, después del commit) → `PriorityChangedEventIntegrationTest`
- [x] `ModularityTests` en verde: el evento está en el paquete raíz y solo usa `incidents.IncidentPriority`.
- [x] `docs/api/openapi.json` sin cambios (`OpenApiContractTest` en verde): no cambia el contrato.
- [x] `workspace.dsl` y ADR: sin cambios en esta PR. La dependencia `search → lifecycle` por este evento ya la recoge el ADR-0019 (aceptado en la #297), con `AGENTS.md` y `workspace.dsl` al día.

## ¿Qué haría fallar esto?

- Publicar el evento con `Instant.now()` en vez del `createdAt` guardado: el evento y la auditoría tendrían instantes distintos (el `PriorityChange` trunca a microsegundos) → lo detectan los criterios 1 y 6 en los pasos 1 y 2.
- Publicar antes de `save`, o fuera de la transacción: un fallo del guardado dejaría el evento enviado → lo detecta el criterio 5 (paso 3) y el `InOrder` del paso 1.
- El listener de prueba es asíncrono: un `assert` inmediato daría falsos rojos o verdes → Awaitility con `atMost` para lo que debe llegar y `during` para lo que no debe llegar ni repetirse.
- El `CHECK (false) NOT VALID` que no se quita contaminaría los demás tests que comparten contenedor → se quita en un `finally`, como en `PriorityIntegrationTest`.
- Un consumidor que no sea idempotente recibiría duplicados en un reinicio (entrega al menos una vez, decisión 6 de la spec) → no es de esta PR: lo cubre el proyector de `search` (DD-006 7.4).

## Riesgos y notas

- El ADR-0019 (aceptado en la #297) ya deja a `search` escuchar el evento; el proyector es de su spec. Publicarlo no crea ninguna dependencia nueva y `ModularityTests` no cambia.
- El evento se guarda en `event_publication` solo si hay algún listener registrado. Hasta que exista el proyector de `search`, en producción no deja filas; en el test del paso 3 sí, por el listener de prueba.
- Sin deuda técnica nueva.
