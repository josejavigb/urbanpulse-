# Plan · incidents/002 · API de cambio de estado para lifecycle

Spec: [spec.md](spec.md) · Issue: #18 (`Closes #18`) · Rama: `feature/incidents-status-api`

## Contexto

`lifecycle` (P3) tiene que cambiar el estado de las incidencias (validar, rechazar, resolver…), pero `status` pertenece a `Incident` (P2), y ADR-0003 prohíbe que otro módulo toque su entidad o su repositorio. Esta spec añade a la fachada `IncidentService` una operación `changeStatus` que comprueba la tabla de transiciones de `lifecycle/001`, actualiza `updatedAt` y devuelve el estado anterior. Así P3 puede guardar su `StatusChange` sin leer la incidencia dos veces. No hay endpoints nuevos ni cambios en la tabla.

## Hechos comprobados

- **Base (spec 001, ya en la rama):**
  - `IncidentStatus` es un enum sin lógica.
  - `Incident` solo se crea con `report(...)`, no tiene setters y sus fechas son `Instant` truncados a micros. Ya no tiene `@PreUpdate`.
  - `IncidentService` tiene `create` y `findById`, y un `toResponse` privado.
  - `IncidentNotFoundException` tiene `code()` y un `@ResponseStatus(NOT_FOUND)` provisional.
  - Hay 42 tests en verde. No existe el paquete `lifecycle`.
- **El test `IncidentTest.publicMethods_inspectedByReflection_includeNoMutators`** prohíbe cualquier método público que reciba un `IncidentStatus`. **Decidido contigo:** se ajusta al criterio 8 de la 002 (paso 2).
- **`lifecycle/001`:**
  - Su tabla tiene 10 filas. La de la 002 tiene 9, porque excluye `REPORTED → REPORTED` ("solicitar información" no llama a `changeStatus`, decisión 2).
  - Su apartado "Impacto" (L88-92) dice "P2: ninguno".
  - **La PR #23, que la aprueba, sigue abierta** y solo cambia la L2. **Decidido contigo:** seguimos, corregimos el supuesto 1 de la 002 y lo anotamos en la PR.
- **`backend-module/references/examples.md` L33-50:** su tabla de ejemplo está desactualizada (le falta `VALIDATED → REJECTED` y dice "pendiente" en `REOPENED → ASSIGNED`).

## Pasos

Uno a uno y en orden. Cada paso deja el proyecto compilando y en verde. En Windows, los comandos son `mvnw.cmd`.

### 0. Preparación (yo)
- Ejecutar `./mvnw -B verify` como línea base.
- Guardar este plan en `docs/specs/incidents/002-api-cambio-estado/plan.md`.
- Spec 002:
  - Pasar a `estado: aprobada`.
  - Supuesto 1: cambiar `[CONFIRMADO] … (aprobada en el PR #23)` por `[INFERIDO] … (aprobación pendiente de fusionar en el PR #23; la tabla no cambia)`.
- **Lo ejecuta:** yo.
- [x] Hecho (línea base: 42 tests en verde)

### 1. Tabla de transiciones en `IncidentStatus` (primero el test)
- **Test primero:** `incidents/IncidentStatusTest` (unitario, sin Spring), criterio 1.
  - `canTransitionTo_forEveryPair_matchesSpecTable`: `@ParameterizedTest` con `@MethodSource`, que genera las 64 parejas de `values() × values()`. El valor esperado sale de un `Set` con las 9 parejas de la spec escritas **literalmente en el test**, no leídas del enum.
  - `canTransitionTo_acrossAllPairs_allowsExactlyNine`: cuenta los `true` y deben ser 9.
- **Ficheros:** `incidents/IncidentStatus.java`. Añadir `public boolean canTransitionTo(IncidentStatus target)` con un `switch` exhaustivo sobre `this`; `REJECTED, CLOSED -> false`. Javadoc breve: tabla de `lifecycle/001`, sin `REPORTED → REPORTED`.
- **Verificar:** `./mvnw -Dtest=IncidentStatusTest test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 2. Excepción y método de dominio en `Incident` (primero el test)
- **Tests primero en `incidents/domain/IncidentTest`:**
  - `changeStatus_fromReportedToValidated_updatesStatusAndUpdatedAt` (criterio 2): se crea en t0, se cambia en t1 > t0; `status = VALIDATED`, `updatedAt = t1`, `createdAt = t0`.
  - `changeStatus_withNanosecondInstant_truncatesUpdatedAtToMicroseconds` (supuesto 4).
  - `changeStatus_fromResolvedToInProgress_throwsAndKeepsState` (criterio 3): `code() == "INVALID_STATUS_TRANSITION"`; `status` y `updatedAt` no cambian.
  - `changeStatus_fromFinalState_throws` (criterio 4): `@ParameterizedTest` sobre {`CLOSED`, `REJECTED`} × los 8 destinos.
  - Para llegar a `RESOLVED`, `CLOSED` o `REJECTED`, un helper privado `incidentIn(path...)` recorre transiciones válidas con `changeStatus`. Así no hacen falta setters para los tests.
  - **Ajuste del test existente** `publicMethods_inspectedByReflection_includeNoMutators` (criterio 8): se mantiene "ningún `set*`", y la segunda aserción pasa a "los únicos métodos públicos que reciben `IncidentStatus` se llaman `changeStatus`".
- **Ficheros:**
  - Nuevo: `incidents/InvalidStatusTransitionException.java` (paquete raíz: P3 la propaga).
    - Constructor `(IncidentStatus from, IncidentStatus to)`, con un mensaje que incluye los dos estados, y `code()`.
    - `@ResponseStatus(HttpStatus.CONFLICT)` provisional, con el mismo comentario que `IncidentNotFoundException`.
  - `incidents/domain/Incident.java`: `public void changeStatus(IncidentStatus target, Instant changedAt)`.
    - Si `!status.canTransitionTo(target)`, lanza la excepción **antes de tocar nada**.
    - Si no, `status = target` y `updatedAt = changedAt.truncatedTo(MICROS)`.
    - Javadoc breve.
- **Verificar:** `./mvnw -Dtest=IncidentTest test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 3. Fachada: `IncidentService.changeStatus` (primero el test)
- **Tests primero en `incidents/IncidentServiceTest`** (repositorio simulado con Mockito):
  - `changeStatus_withUnknownId_throwsIncidentNotFound` (criterio 5).
  - `changeStatus_fromReportedToValidated_returnsPreviousStatusAndUpdatedIncident`: `fromStatus = REPORTED`, `incident().status() = VALIDATED`.
  - `changeStatus_withInvalidTransition_throwsInvalidStatusTransition`.
- **Ficheros:**
  - Nuevo: `incidents/IncidentStatusTransition.java`: `public record IncidentStatusTransition(IncidentStatus fromStatus, IncidentResponse incident) {}`, con un Javadoc de una línea.
  - `incidents/IncidentService.java`: `@Transactional public IncidentStatusTransition changeStatus(Long incidentId, IncidentStatus target)`, con el Javadoc del contrato de la spec.
    - Hace `findById` en el repositorio y, si no existe, lanza `IncidentNotFoundException`.
    - Guarda `from`, llama a `incident.changeStatus(target, Instant.now())` y devuelve `new IncidentStatusTransition(from, toResponse(incident))`.
    - No hace `save` explícito: la entidad está gestionada y se persiste al hacer commit (lo comprueba el paso 4).
- **Verificar:** `./mvnw -Dtest=IncidentServiceTest test`
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 4. Integración con PostgreSQL
- **Test:** `incidents/IncidentStatusChangeIntegrationTest`, con `@SpringBootTest` e `@Import(TestcontainersConfiguration.class)`. Es la misma configuración que `BackendApplicationTest`, así que reutiliza su contexto en caché. Llama a `IncidentService` directamente, porque no hay endpoint.
  - `changeStatus_fromReportedToValidated_persistsNewStatus` (criterio 6): `create` → `changeStatus(id, VALIDATED)` devuelve `fromStatus = REPORTED` y `status = VALIDATED`. Después, `findById(id).status() == VALIDATED`, y `updatedAt` coincide con el devuelto, lo que prueba el truncado.
  - `changeStatus_withInvalidTransition_persistsNothing` (criterio 7): `create` → `changeStatus(id, CLOSED)` lanza la excepción. `findById` sigue dando `REPORTED`, con el mismo `updatedAt` que tras el `create`.
- **Ficheros:** solo el test.
- **Verificar:** `./mvnw -Dtest=IncidentStatusChangeIntegrationTest test` (con Docker).
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 5. Documentación
- **Ficheros:**
  - `docs/specs/lifecycle/001-cambios-de-estado/spec.md`: **solo** el bullet "P2 (incidents)" de "Impacto en otros módulos". Debe decir:
    - `lifecycle` usa `IncidentService.changeStatus(incidentId, target)`, que comprueba la transición y devuelve `IncidentStatusTransition(fromStatus, incident)`.
    - Lanza `IncidentNotFoundException` o `InvalidStatusTransitionException` (409 cuando exista el manejador de P1).
    - `lifecycle` no modifica `Incident` ni usa su repositorio, y "solicitar información" no llama a `changeStatus` (spec `incidents/002`).
  - `CHANGELOG.md` → `[Unreleased]` → `### Added`: "`IncidentService.changeStatus` para `lifecycle`: cambia el estado de una incidencia según la tabla de transiciones (`IncidentStatus.canTransitionTo`) y lanza `InvalidStatusTransitionException` (`INVALID_STATUS_TRANSITION`) si no está permitida".
  - `.agents/skills/backend-module/references/examples.md` L33-50: sustituir el ejemplo por la forma implementada, el `switch` con la tabla vigente. Después, ejecutar `sync-claude.ps1`.
- **Verificar:**
  - `git diff docs/specs/lifecycle` solo toca ese bullet.
  - `diff -r .agents/skills .claude/skills` sin diferencias en `backend-module`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### Fase C
1. `./mvnw -B verify` completo.
2. `spec-verifier` (`opus`).
3. Corregir lo CRÍTICO y lo IMPORTANTE, y lo MENOR si son pocas líneas. Después, volver a ejecutar `verify`.
4. Spec → `estado: implementada`.
5. Informe final.

## Criterio → test

| Criterio | Test(s) |
|---|---|
| 1 · 64 combinaciones, 9 `true` | `IncidentStatusTest.canTransitionTo_forEveryPair_matchesSpecTable`, `…_acrossAllPairs_allowsExactlyNine` |
| 2 · `REPORTED → VALIDATED`, `updatedAt` ≥, `createdAt` igual | `IncidentTest.changeStatus_fromReportedToValidated_updatesStatusAndUpdatedAt` |
| 3 · `RESOLVED → IN_PROGRESS` lanza la excepción con su código; estado y `updatedAt` intactos | `IncidentTest.changeStatus_fromResolvedToInProgress_throwsAndKeepsState`, `IncidentServiceTest.changeStatus_withInvalidTransition_…` |
| 4 · `CLOSED` / `REJECTED` → cualquiera lanza la excepción | `IncidentTest.changeStatus_fromFinalState_throws` (16 casos) |
| 5 · id inexistente → `IncidentNotFoundException` | `IncidentServiceTest.changeStatus_withUnknownId_throwsIncidentNotFound` |
| 6 · devuelve `fromStatus` y el estado persistido | `IncidentStatusChangeIntegrationTest.changeStatus_fromReportedToValidated_persistsNewStatus`, `IncidentServiceTest.changeStatus_fromReportedToValidated_…` |
| 7 · transición inválida no persiste nada | `IncidentStatusChangeIntegrationTest.changeStatus_withInvalidTransition_persistsNothing` |
| 8 · ningún método público asigna el estado sin comprobar la transición | `IncidentTest.publicMethods_inspectedByReflection_includeNoMutators` (ajustado), junto con los criterios 3 y 4 |
| Supuesto 4 · truncado a micros | `IncidentTest.changeStatus_withNanosecondInstant_…`, junto con el criterio 6 |

## ¿Qué haría fallar esto?

- **La tabla del enum diverge de la spec:** el test del criterio 1 lleva su propia copia literal de las 9 parejas. Si alguien cambia el `switch`, falla.
- **Nadie hace `save` y el cambio no se persiste** (la entidad no está gestionada o falta `@Transactional`): lo detecta el criterio 6 en la integración.
- **La excepción se lanza después de mutar** y queda la entidad a medio cambiar: lo detecta el criterio 3, que comprueba `status` y `updatedAt` tras el fallo.
- **`updatedAt` con nanosegundos:** el `updatedAt` devuelto no coincidiría con el leído de la BD. Lo detectan el test de truncado y el criterio 6.
- **Se añade un estado nuevo al enum y no a la tabla:** el `switch` exhaustivo no compila.

## Decisiones menores (irán al informe)

1. **`switch` exhaustivo en `canTransitionTo`** en vez del `Map.of` del ejemplo de la skill: es más corto, no necesita colecciones y el compilador obliga a cubrir cualquier estado nuevo. Actualizo el ejemplo de la skill para que coincida (paso 5).
2. **`Incident.changeStatus(target, Instant)`** recibe el instante del servicio, como `report` (decisión 1 de la spec 001: no hay `Clock`).
3. **Sin `save` explícito** en `changeStatus`: la entidad gestionada se persiste al hacer commit, y si `lifecycle` llama dentro de su transacción, se une a ella (`REQUIRED`).
4. **La excepción recibe `(from, to)`** para el mensaje. El contrato de la spec solo fija `code()`.
5. **Ajuste del test de reflexión**, decidido contigo.
6. **La integración va en una clase nueva** con la configuración de `BackendApplicationTest`, para reutilizar su contexto en caché y no arrancar otro contenedor.
7. **Actualizo `examples.md`**, aunque la spec no lo nombra: su tabla contradice la vigente y haría que las IAs generaran transiciones erróneas.

## Pendiente para otros PR (no se toca)

- `.agents/context/domain.md` L32-37 sigue listando como "huecos que debe cerrar P3" lo que `lifecycle/001` ya decidió. Le toca al dueño de P3, o a un PR de docs.
- El nombre del evento, `IncidentStatusChangedEvent` (en `lifecycle/001`) frente a `IncidentStatusChanged` (en ADR-0004): es de P3 y va en las notas de la PR.
- `testing/reference.md:104` usa `IncidentsService` (pendiente de la PR anterior).

## Preguntas abiertas

Ninguna. Las dos dudas serias (el test de reflexión y la PR #23) ya están resueltas contigo.
