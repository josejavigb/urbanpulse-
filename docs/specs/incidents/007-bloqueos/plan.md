# Plan · 007 · Bloqueo de fila en los cambios de estado y lectura con bloqueo para `lifecycle`

Spec: [spec.md](spec.md) · Issue: **#111** (`Closes #111`) · Rama: `feature/incidents-status-lock` (desde develop `28d1293`)

## Contexto

`IncidentService.changeStatus` lee la incidencia sin bloqueo (`IncidentService.java:97`), así que dos cambios de estado simultáneos se pisan (D-02).

`reopen` de P3, con un ciudadano, lee antes la incidencia con `findForCurrentUser` (`StatusChangeService.java:106`). Por eso un `@Lock` simple devolvería el estado viejo que ya está en memoria.

P3 necesita además una lectura con bloqueo para `requestInfo` y para la reasignación del #100 (D-L9 y D-L11). Esta spec añade:
- el bloqueo de fila con `refresh(PESSIMISTIC_WRITE)` y una espera máxima;
- `findByIdForUpdate`;
- el 409 `INCIDENT_LOCKED`.

No cambian ni los endpoints ni el esquema.

## Hechos comprobados (Explore A, B y C)

**Spec:** `aprobada`, sin ningún `[PENDIENTE]`.

**`changePriority` no existe en develop.** El #109 (`8dfc5a0`) solo fusionó `docs/specs/lifecycle/004-prioridad/spec.md`. **El criterio 7 no aplica:** se dirá en el informe y en el PR.

**Quién llama a `changeStatus`:**
- Fuera de `incidents`, solo `StatusChangeService.apply` (`lifecycle/StatusChangeService.java:144`). Siempre está dentro de un `@Transactional` público (REQUIRED).
- Dentro, los tests de adjuntos y comentarios lo llaman sin transacción propia, así que se abre la de `changeStatus`.
- No hay `@Scheduled` en `lifecycle`: el #110 solo tiene la spec.
- La única lectura previa en la misma transacción es la de `reopen` con `CITIZEN`. `requestInfo` lee con `findById` y no llama a `changeStatus`: es la D-L9, que la resuelve P3.

**Tests afectados:**
- `IncidentServiceTest` construye `IncidentService` a mano en 14 líneas idénticas: `new IncidentService(repository, currentUserService, eventPublisher)`.
- El resto lo obtiene de Spring o usa un mock (`StatusChangeServiceTest` y `NotificationListenerTest`). Ninguno se rompe: la firma de `changeStatus` no cambia.

**API de JPA (jars de `~/.m2`):**
- `EntityManager.refresh(Object, RefreshOption...)` existe desde JPA 3.2. `LockModeType` y `jakarta.persistence.Timeout` son `RefreshOption`, así que `refresh(incident, PESSIMISTIC_WRITE, Timeout.milliseconds(n))` compila.
- Hibernate 7.2.7 vuelve a leer siempre en un `refresh` (`DefaultRefreshEventListener.doRefresh` llama a `persister.load`).
- Con PostgreSQL, un timeout positivo se aplica con `SET LOCAL lock_timeout = n`.
- **Excepción al agotarse la espera:** llega `jakarta.persistence.LockTimeoutException`.
  - El SQLState `55P03` se convierte en `org.hibernate.exception.LockTimeoutException`, y `ExceptionConverterImpl.wrapLockException` la pasa a `jakarta.persistence.LockTimeoutException`.
  - El proxy compartido de `EntityManager` **no** traduce a `CannotAcquireLockException`: eso solo lo hacen los proxies de `@Repository`.
- Con timeout explícito, un deadlock (`40P01`) también llega como `LockTimeoutException`. Que salga como 409 `INCIDENT_LOCKED` es la respuesta correcta.
- **PostgreSQL deja la transacción abortada:** la excepción debe salir del `@Transactional`, sin capturarla y seguir.
- **`Propagation.MANDATORY` sin transacción:** `IllegalTransactionStateException` ("No existing transaction found for transaction marked with propagation 'mandatory'").
- **Inyección:** `EntityManager` se puede recibir por constructor. spring-data-jpa registra el proxy compartido (`jpaSharedEM_*`).

**Manejador de errores:** `ApiExceptionHandler.java:46-51` traduce cualquier `DomainException` a ProblemDetail con su `status` y su `code`. `IncidentLockedException` saldrá como 409 sin tocar `shared`. `CannotAcquireLockException` y `LockTimeoutException` darían 500 (`:56-69`).

**Configuración:** se lee con `@Value` (`urbanpulse.storage.path`, `urbanpulse.context.radius-meters`). No hay `@ConfigurationProperties`.

**Patrones de test que se copian:**
- `UrbanContextConcurrencyTest` (dos `TransactionTemplate` en un `ExecutorService`, `@Tag("regression")`).
- `ApiExceptionHandlerTest` (`@WebMvcTest` con un controlador de prueba anidado).
- Awaitility ya se usa en 7 tests (`spring-boot-starter-test`).

## Diseño

```java
// IncidentService: constructor + 2 parámetros
public IncidentService(IncidentRepository incidentRepository, CurrentUserService currentUserService,
                       ApplicationEventPublisher eventPublisher, EntityManager entityManager,
                       @Value("${urbanpulse.incidents.lock-timeout}") Duration lockTimeout)

@Transactional
public IncidentStatusTransition changeStatus(Long incidentId, IncidentStatus target)   // usa lockForUpdate

@Transactional(propagation = Propagation.MANDATORY)
public IncidentResponse findByIdForUpdate(Long id)                                      // toResponse(lockForUpdate(id))

// Única lectura con bloqueo (decisión 5). refresh vuelve a leer la fila aunque ya esté en el contexto (decisión 2).
private Incident lockForUpdate(Long id) {
    Incident incident = incidentRepository.findById(id).orElseThrow(() -> new IncidentNotFoundException(id));
    // ver "Desviaciones": la espera se fija a mano, solo durante el refresh
    entityManager.createNativeQuery("select set_config('lock_timeout', :timeout, true)")
            .setParameter("timeout", lockTimeout.toMillis() + "ms").getSingleResult();
    try {
        entityManager.refresh(incident, LockModeType.PESSIMISTIC_WRITE);
    } catch (LockTimeoutException | PessimisticLockException e) {
        // PostgreSQL deja la transacción abortada: la excepción sale del @Transactional y se deshace
        throw new IncidentLockedException(id);
    }
    entityManager.createNativeQuery("set local lock_timeout to default").executeUpdate();
    return incident;
}
```

- **Dos `SELECT` cuando la incidencia no estaba en el contexto:** el `findById` y el `refresh`. Lo marco con un comentario `ponytail:`. Si importara, se evitaría con `entityManager.contains(...)` y `find(…, PESSIMISTIC_WRITE)`.
- **`IncidentLockedException`** va en el paquete raíz y extiende `DomainException`: `CONFLICT`, `INCIDENT_LOCKED`, mensaje "Otra operación está modificando la incidencia {id}; vuelve a intentarlo".
- **`application.yml`:** `urbanpulse.incidents.lock-timeout: 3s`, con un comentario (spec 007, decisión 3). Va sin valor por defecto en `@Value`, como `urbanpulse.storage.path`: la clave queda visible en un único sitio.
- **Por qué configurable:** si no, el test del criterio 4 tardaría 3 s por ejecución y 15 s en las 5 ejecuciones. Un contexto aparte con 200 ms lo deja en menos de 1 s. El coste es un contexto de Spring más en la suite, unos 10 s una sola vez.

## Pasos

Uno cada vez y en orden; cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`. Los pasos con código los hace un subagente general (`sonnet`), con el paso exacto y los principios, y devuelve el diff resumido y la salida del test. Yo vuelvo a ejecutar el test de cada paso. Si falla, como mucho 2 intentos y después pregunto.

| Paso | Quién | Modelo |
|---|---|---|
| 0 | yo | — |
| 1–4 | subagente general, uno por paso | `sonnet` |
| 5 (deuda y CHANGELOG) | subagente general | `sonnet` |
| Comprobación de cada paso | yo | — |

### 0. Preparación (yo)
- `./mvnw -B verify` como línea base: anoto el número de tests y que todo está en verde.
- Guardo este plan en `docs/specs/incidents/007-bloqueos/plan.md`.
- [x] Hecho

### 1. `IncidentLockedException` y su ProblemDetail (primero el test)
- **Test primero:** `src/test/java/com/urbanpulse/backend/incidents/web/IncidentLockedProblemDetailTest.java`.
  - `@WebMvcTest` sobre un controlador de prueba anidado que lanza `IncidentLockedException(42L)`, con el mismo patrón que `ApiExceptionHandlerTest`.
  - `incidentLocked_returns409ProblemDetailWithCode` comprueba: `status` 409, `Content-Type` `application/problem+json`, `$.code` = `INCIDENT_LOCKED` y `$.detail` con el id.
  - Demuestra que sale por el manejador de `shared` y no como 500 (criterio 4, parte HTTP).
- **Fichero:** `src/main/java/com/urbanpulse/backend/incidents/IncidentLockedException.java`.
- **Verificar:** `./mvnw -Dtest=IncidentLockedProblemDetailTest test`
- [x] Hecho

### 2. Lectura con bloqueo en `IncidentService` (primero el test)
- **Tests primero, en `IncidentServiceTest`** (Mockito; nuevo `@Mock EntityManager`):
  - Las 14 construcciones pasan a `new IncidentService(repository, currentUserService, eventPublisher, entityManager, LOCK_TIMEOUT)`, con un único `replace_all`.
  - `changeStatus_locksRowWithConfiguredTimeoutBeforeChecking`: verifica `entityManager.refresh(incident, PESSIMISTIC_WRITE, argThat(timeout de 3000 ms))`.
  - `changeStatus_checksTransitionAgainstRefreshedState`: el `refresh` simulado cambia la incidencia a `ASSIGNED` (otra transacción confirmó). Pedir `REJECTED` da 409 `INVALID_STATUS_TRANSITION` y el estado no cambia. Es la lógica de la decisión 2 en unidad.
  - `changeStatus_whenLockTimesOut_throwsIncidentLocked`: `refresh` lanza `jakarta.persistence.LockTimeoutException` y el resultado es `IncidentLockedException` con `code()` `INCIDENT_LOCKED`.
  - `findByIdForUpdate_returnsRefreshedIncident`, `findByIdForUpdate_withUnknownId_throwsIncidentNotFound` y `findByIdForUpdate_whenLockTimesOut_throwsIncidentLocked`.
  - Los tests de `changeStatus` que ya existen siguen igual: el `refresh` simulado no hace nada.
- **Ficheros:**
  - `IncidentService.java`: constructor, `lockForUpdate`, `changeStatus` y `findByIdForUpdate` con Javadoc (primera lectura de la transacción, `MANDATORY`, 404 y 409). `findById` y `findForCurrentUser` no se tocan.
  - `src/main/resources/application.yml`: la clave `urbanpulse.incidents.lock-timeout: 3s`.
- **Verificar:** `./mvnw -Dtest='IncidentServiceTest,IncidentStatusChangeIntegrationTest,BackendApplicationTest,ModularityTests' test`
- [x] Hecho

### 3. Concurrencia real: criterios 1, 2, 3, 5 y 6 (test de integración)
- **Test:** `src/test/java/com/urbanpulse/backend/incidents/IncidentLockIntegrationTest.java`.
  - `@SpringBootTest`, `@Import(TestcontainersConfiguration.class)`, `@MockitoBean CurrentUserService`, **sin `@Transactional`**.
  - Usa la configuración por defecto (3 s), así que reutiliza el contexto en caché.
  - `@Tag("regression")` en los tests de los criterios 1, 2, 3 y 6.
  - **Hilos:** `ExecutorService` de 2 hilos, cada uno con su `TransactionTemplate`. El orden se fija con `CountDownLatch` y los resultados se recogen con `Future.get(20, SECONDS)`. `shutdownNow` en `finally`.
  - **Comprobación de que el otro espera (decisión del test):** un latch solo dice que el hilo B va a pedir el bloqueo, no que esté esperando. Sin esto, A podría confirmar antes y los criterios 1 y 2 pasarían también sin bloqueo. Por eso el hilo principal espera con Awaitility, como máximo 10 s, hasta que `pg_stat_activity` muestre un backend con `wait_event_type = 'Lock'` en la base de datos actual. Solo entonces libera a A con su latch.
    - Es determinista y acotado, sin `sleep` fijo.
    - Si no hay bloqueo, nunca aparece un backend esperando y el test falla.
  - **Criterio 1:** `VALIDATED`. A hace `changeStatus(ASSIGNED)` y se queda con la transacción abierta. B hace `changeStatus(ASSIGNED)` y espera. Se suelta A. B recibe `InvalidStatusTransitionException`. La incidencia queda en `ASSIGNED` con el `updatedAt` de A.
  - **Criterio 2:** igual, con A en `ASSIGNED` y B en `REJECTED`. B recibe 409 y la incidencia sigue en `ASSIGNED`.
  - **Criterio 3, lectura previa:** `RESOLVED`.
    1. B hace `findForCurrentUser(id)` en su transacción, como `reopen`, y avisa con un latch.
    2. A hace `changeStatus(CLOSED)` y se queda con la transacción abierta.
    3. B hace `changeStatus(REOPENED)` y espera.
    4. Se suelta A. B recibe 409 con el mensaje "No se puede pasar de CLOSED a REOPENED" y la incidencia queda en `CLOSED`.

    Con un `@Lock` simple, B vería `RESOLVED` en memoria y escribiría `REOPENED`: el test fallaría.
  - **Criterio 5:**
    - A hace `findByIdForUpdate(id)`, recibe el estado confirmado y se queda con la transacción abierta. B llama a `changeStatus`, que espera, y en otra variante a `findByIdForUpdate`, que también espera. Se suelta A y B termina bien.
    - Además, `findByIdForUpdate_withoutTransaction_fails` da `IllegalTransactionStateException`.
  - **Criterio 6:**
    1. B lee con `findById(id)` y avisa.
    2. El hilo principal hace `changeStatus` en su propia transacción y confirma.
    3. B hace `findByIdForUpdate(id)` y recibe el estado nuevo.
- **Verificar:** `./mvnw -Dtest=IncidentLockIntegrationTest test`, **5 veces seguidas** con `for i in 1 2 3 4 5; do …; done`.
- [x] Hecho

### 4. Espera agotada: criterio 4 (test de integración)
- **Test:** `src/test/java/com/urbanpulse/backend/incidents/IncidentLockTimeoutIntegrationTest.java`, con `@SpringBootTest(properties = "urbanpulse.incidents.lock-timeout=200ms")`, Testcontainers y sin `@Transactional`.
  - A hace `findByIdForUpdate(id)` en otro hilo y no suelta el bloqueo hasta el final.
  - El hilo principal llama a `changeStatus(id, ASSIGNED)`, que da `IncidentLockedException` (`INCIDENT_LOCKED`). Después, `findByIdForUpdate` dentro de un `TransactionTemplate` da lo mismo.
  - Se suelta A y la incidencia sigue en su estado original.
  - Comprueba en ejecución el tipo exacto de la excepción. Si Hibernate, al restaurar `lock_timeout` sobre la transacción abortada, lanzara otra excepción, aquí se ve. En ese caso se ajusta el `catch` del paso 2 y lo anoto como desviación.
- **Verificar:** `./mvnw -Dtest=IncidentLockTimeoutIntegrationTest test`, 5 veces seguidas.
- [x] Hecho

### 5. Deuda y CHANGELOG
- **`docs/specs/incidents/deuda-tecnica.md`** (CRLF):
  - D-02 pasa a "Cerrada (spec incidents/007)": bloqueo de fila en `changeStatus`.
  - D-07 pasa a "Cerrada", con "Se resuelve con: #77 y #82" (consumidor, `@EnableAsync` y registro JDBC con reenvío al arrancar).
- **`CHANGELOG.md`, en `[Unreleased]` → `### Fixed`:** dos cambios de estado simultáneos de la misma incidencia ya no se pisan. El segundo espera como máximo 3 s y recibe el 409 de transición, o 409 `INCIDENT_LOCKED` si se agota la espera. `IncidentService.findByIdForUpdate` queda disponible para `lifecycle`.
- [x] Hecho

### Fase C
1. `./mvnw -B verify` completo, con `ModularityTests` y `OpenApiContractTest`. Compruebo con `git diff --exit-code docs/api/openapi.json` que no cambia (criterio 8).
2. `spec-verifier` (`opus`) con la spec. Revisa:
   - cada criterio con su test, en verde;
   - que el criterio 3 lee antes de pedir el bloqueo;
   - que hay una sola lectura con bloqueo;
   - que `changeStatus`, `findById` y `findForCurrentUser` no cambian para P3;
   - que no hay código muerto;
   - que la deuda está registrada.
3. Corrijo lo CRÍTICO y lo IMPORTANTE, y lo MENOR si son pocas líneas. Después vuelvo a ejecutar `verify`.
4. Marco los pasos en `plan.md`, la spec pasa a `implementada` y preparo el informe (9 secciones).

## Criterio → test

| # | Test(s) |
|---|---|
| 1 | `IncidentLockIntegrationTest` (dos `ASSIGNED`) |
| 2 | `IncidentLockIntegrationTest` (`ASSIGNED` frente a `REJECTED`) |
| 3 | `IncidentLockIntegrationTest` (lectura previa con `findForCurrentUser`), `IncidentServiceTest.changeStatus_checksTransitionAgainstRefreshedState` |
| 4 | `IncidentLockTimeoutIntegrationTest`, `IncidentServiceTest.*_whenLockTimesOut_*`, `IncidentLockedProblemDetailTest` (409 y `code`) |
| 5 | `IncidentLockIntegrationTest` (espera de `changeStatus` y de `findByIdForUpdate`, y sin transacción), `IncidentServiceTest.findByIdForUpdate_*` |
| 6 | `IncidentLockIntegrationTest` (`findById` y luego `findByIdForUpdate`) |
| 7 | **No aplica:** `changePriority` no está en develop. *Aplica desde la #58 (spec `lifecycle/004`): `IncidentService.changePriority` lee con `lockForUpdate` y lo cubre `IncidentLockIntegrationTest`.* |
| 8 | `ModularityTests`, `OpenApiContractTest` y `git diff --exit-code docs/api/openapi.json` |

## ¿Qué haría fallar esto?

- **Se usa `@Lock` o `find(PESSIMISTIC_WRITE)` en vez de `refresh`:** lo detectan los criterios 3 y 6. Leen antes en la misma transacción.
- **El test no comprueba que el otro hilo espera de verdad:** el `pg_stat_activity` con Awaitility hace que, sin bloqueo, los criterios 1, 2, 3 y 5 fallen.
- **La excepción al agotarse la espera no es `jakarta.persistence.LockTimeoutException`:** lo detecta el criterio 4 en ejecución, y el `catch` se ajusta.
- **Se captura la excepción y se sigue usando la transacción abortada:** el diseño la relanza como `IncidentLockedException` y Spring deshace la transacción.
- **El 409 sale como 500:** lo detecta `IncidentLockedProblemDetailTest`.
- **Tests de concurrencia intermitentes:** 5 ejecuciones seguidas de cada clase, con latches, esperas acotadas y sin `sleep`.
- **Se rompe P3:** `StatusChangeServiceTest` (mock) y `StatusChangeIntegrationTest` (real) siguen en `verify`.

## Decisiones menores (irán al informe)

1. **El tiempo de espera es configurable** con `urbanpulse.incidents.lock-timeout` (3 s en `application.yml`). Solo lo cambia un test.
2. **Se capturan `jakarta.persistence.LockTimeoutException` (espera agotada) y `PessimisticLockException` (interbloqueo).** Los dos salen como 409 `INCIDENT_LOCKED`: en ambos casos la respuesta correcta es volver a intentarlo. Ver "Desviaciones".
3. **`EntityManager` se recibe por constructor**, no con `@PersistenceContext`, para que el servicio se pueda construir a mano en las pruebas unitarias.
4. **El 409 HTTP se prueba con un controlador de prueba** en `@WebMvcTest`, no con un endpoint de P3, para no acoplar los tests de P2 a rutas de otro bloque.
5. **El criterio 7 no aplica.** Cuando se construya `changePriority` (#109, código de P2 en `IncidentService`), deberá usar `lockForUpdate`. Va en las notas del PR para P3. *Aplica desde la #58 (spec `lifecycle/004`): `IncidentService.changePriority` lee con `lockForUpdate` y lo cubre `IncidentLockIntegrationTest`.*

## Desviaciones (build)

1. **La espera se fija con `set_config`, no con el `Timeout` de `refresh`.**
   - **Qué pasó:** en ejecución, Hibernate 7.2.7 no aplicaba el `Timeout` pasado a `EntityManager.refresh` con PostgreSQL. El `SELECT … FOR NO KEY UPDATE` siguió esperando más de 1,5 s con un límite de 200 ms, y el log mostraba `set local lock_timeout` *después* del `SELECT`. Lo descubrió `IncidentLockTimeoutIntegrationTest` (paso 4), como preveía el plan.
   - **Qué se hace:** `lockForUpdate` ejecuta `select set_config('lock_timeout', :timeout, true)` (equivale a `SET LOCAL`, con el valor como parámetro) antes del `refresh`.
   - **Sin efectos en el resto de la transacción:** tras un `refresh` correcto, `set local lock_timeout to default` devuelve el valor de la sesión. Así el límite de 3 s solo afecta a la espera del bloqueo de la incidencia, no a lo que P3 haga después en su transacción. Lo comprueba `IncidentLockIntegrationTest.findByIdForUpdate_restoresLockTimeoutForRestOfTransaction`.
   - **Coste:** dos sentencias más por bloqueo.
   - **El supuesto 3 de la spec no se cumple en ejecución:** se mantiene el comportamiento que fija la spec (3 s y 409 `INCIDENT_LOCKED`), pero no el mecanismo que describía.
2. **Interbloqueos (revisión de `spec-verifier`).** Sin el `Timeout` de Hibernate, un `40P01` llega como `PessimisticLockException`. También se traduce a `IncidentLockedException` (409) en lugar de un 500. Lo prueba `IncidentServiceTest.changeStatus_whenDeadlocked_throwsIncidentLocked`.
3. **La consulta a `pg_stat_activity` se filtra (revisión de `spec-verifier`).** Solo cuenta la lectura con bloqueo de `incidents`, para que otra espera de la base de datos (un listener asíncrono) no dé por buena la condición.
4. **Verificación de los tests de concurrencia por mutación (orquestador).**
   - Con un bloqueo sin `refresh` (`entityManager.lock`) fallan los criterios 1, 2, 3 y 6.
   - Sin bloqueo fallan los 6 tests que dependen de él.
   - Sin restaurar `lock_timeout`, falla el test de restauración (`"3s"` en vez de `"0"`).
   - En los tres casos el código se restauró y se comprobó con `cmp`.

## Preguntas abiertas

Ninguna. La sincronización de los tests de concurrencia está decidida contigo: `CountDownLatch` para fijar el orden, más una espera acotada con Awaitility sobre `pg_stat_activity` para comprobar que el segundo hilo está esperando el bloqueo.
