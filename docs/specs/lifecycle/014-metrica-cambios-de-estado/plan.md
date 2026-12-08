# Plan · 014 · Métrica de cambios de estado

Spec: [spec.md](spec.md) · Issue: **#311** (una sola PR, la #316, con spec, plan, código, tests y documentación, `Closes #311`) · Toca `lifecycle` y un panel de `monolith.json` (lo revisa Nacho, `shared/001`)

## Contexto

Un contador de Micrometer `incident.status.changes` con la etiqueta `to_status`, que sube después del commit por cada `StatusChange` guardado, y un panel en Grafana. Sin dependencias nuevas en el `pom.xml`, sin migraciones ni índices, y sin tocar la API, los eventos ni `application.yml`.

## Hechos comprobados en `develop` (`11cb5d0`, con #312 ya fusionada)

- **`pom.xml`** ya trae `spring-boot-starter-actuator` y `micrometer-registry-prometheus`: hay un `MeterRegistry` en el contexto.
- **`application.yml`:** `management.server.port: ${MANAGEMENT_PORT:8081}` y solo `health,prometheus` expuestos. En los tests, `management.server.port=0` (`src/test/resources/application.properties`).
- **Los tres guardados de `StatusChange`**, todos en métodos `@Transactional` de `lifecycle`:
  - `StatusChangeService.applyTransition` (privado): `validate`, `reject`, `start`, `resolve`, `close`, `reopen` y `closeResolvedByDeadline` (actor `null`). Después del guardado publica `IncidentStatusChanged` y la auditoría.
  - `StatusChangeService.requestInfo`: `REPORTED → REPORTED`, publica `InformationRequested` y la auditoría.
  - `AssignmentService.recordAssignment` (privado): `→ ASSIGNED`, también al reasignar; publica `IncidentStatusChanged` solo si cambia el estado, la auditoría e `IncidentAssigned`.
- **Tests que se amplían:** `StatusChangeServiceTest` y `AssignmentServiceTest` construyen el servicio con `new` (línea 92 y 88): el constructor gana un parámetro. `AutoCloseIntegrationTest` ya tiene `resolvedDaysAgo(...)`, `task.closeExpired()` y el patrón para hacer fallar una transacción.
- **Puerto de gestión en tests:** `ManagementEndpointsIntegrationTest` (`RANDOM_PORT`, `@LocalManagementPort`, `@LocalServerPort` y `HttpClient`).
- **`monolith.json`:** 12 paneles con `id` del 1 al 12. Los dos últimos, "p95: cliente (k6) frente a servidor" (`x: 0`, `y: 40`, `w: 12`, `h: 8`) y "Peticiones por segundo: cliente (k6) frente a servidor" (`x: 12`, `y: 40`, `w: 12`, `h: 8`), terminan en `y: 48`. Nada ocupa `y ≥ 48`.
- **Job `observability` del CI** (`.github/workflows/ci.yml`): `promtool check config`, `promtool test rules`, `grep -rn "vector(0)" observability/grafana/dashboards` (falla si encuentra algo) y los perfiles de Docker Compose. No arranca la aplicación.
- **Contexto aislado en tests:** `StructuredLogIntegrationTest` ya usa `@DirtiesContext`.

## Decisiones de este plan (a aprobar junto con él)

1. **Componente `lifecycle/metrics/StatusChangeMetrics`** (subpaquete interno, `@Component`, clase pública para que la use el paquete raíz). En el constructor registra los 8 contadores de `IncidentStatus.values()` (`Counter.builder("incident.status.changes").description("Cambios de estado de las incidencias confirmados, por estado de destino").tag("to_status", status.name())`) y los guarda en un `EnumMap`. Un solo método, `countAfterCommit(IncidentStatus toStatus)`:
   - si `TransactionSynchronizationManager.isSynchronizationActive()` es falso, lanza `IllegalStateException` (criterio 7);
   - si no, registra una `TransactionSynchronization` cuyo `afterCommit` hace `increment()` del contador de ese estado. Nada en `afterCompletion`: un *rollback* no cuenta.
2. **Se llama justo después de cada `statusChangeRepository.save(...)`**, con el `toStatus` del `StatusChange` guardado (`saved.getToStatus()`), en los tres sitios. Nada más cambia en esos métodos.
3. **Fallo forzado después del guardado (criterio 6), sin tocar código de producción:** en el test, un `@TestConfiguration` con un `@EventListener` síncrono de `IncidentStatusChanged` que lanza una excepción solo para la incidencia que marca el test. Se ejecuta dentro de `publishEvent`, después del `save` y dentro de la transacción, así que la deshace.
4. **Criterio 8 en su propia clase, con contexto recién creado:** `@DirtiesContext(classMode = BEFORE_CLASS)`, porque los demás tests comparten contexto y suben los contadores. Los demás tests de integración comparan el valor antes y después (deltas), no valores absolutos.

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde. En cada paso, primero el test (rojo) y después el código. En Windows, `mvnw.cmd`.

### 0. Preparación

- Ficheros: `spec.md` (`estado: aprobada` y la posición del panel acordada con Nacho, hecho con este plan).
- Test que lo demuestra: ninguno (preparación).
- `git fetch origin && git merge origin/develop` en `feature/status-change-metric`.
- Verificar: `./mvnw -B verify` como línea base: anotar el número de tests.
- [x] Hecho (línea base tras fusionar `develop` 61f0e50: 1840 tests, BUILD SUCCESS)

### 1. Componente que cuenta después del commit (primero el test)

- Ficheros: `lifecycle/metrics/StatusChangeMetrics.java` (nuevo) y `lifecycle/metrics/StatusChangeMetricsTest.java` (nuevo).
- Test que lo demuestra, `StatusChangeMetricsTest` (unitario, `SimpleMeterRegistry`, sincronización iniciada a mano con `TransactionSynchronizationManager.initSynchronization()` y limpiada en `@AfterEach`):
  - al construirlo hay exactamente 8 contadores `incident.status.changes`, uno por valor de `IncidentStatus`, a 0, y solo con la etiqueta `to_status` (criterios 8 y 10, parte unitaria);
  - `countAfterCommit(VALIDATED)` no sube nada hasta llamar a `afterCommit()` de las sincronizaciones registradas; después sube en 1 solo `VALIDATED` (criterio 7);
  - con `afterCompletion(STATUS_ROLLED_BACK)` sin `afterCommit` no sube nada (criterio 7);
  - sin sincronización activa lanza `IllegalStateException` y no sube nada (criterio 7);
  - dos llamadas en la misma transacción suben 2 tras el commit (cuenta cada `StatusChange`, no cada transacción).
- Verificar: `./mvnw -Dtest=StatusChangeMetricsTest test`
- [x] Hecho

### 2. Contar en `StatusChangeService` (primero el test)

- Ficheros: `lifecycle/StatusChangeService.java` (constructor, `applyTransition` y `requestInfo`), `lifecycle/StatusChangeServiceTest.java` (mock de `StatusChangeMetrics` en el constructor) y `lifecycle/StatusChangeMetricsIntegrationTest.java` (nuevo).
- Test que lo demuestra:
  - `StatusChangeServiceTest`: cada acción llama a `countAfterCommit` con su estado de destino después del `save` (`InOrder`), y `requestInfo` con `REPORTED`; en 409, 403 y 404 no lo llama.
  - `StatusChangeMetricsIntegrationTest` (`@SpringBootTest`, `@AutoConfigureMockMvc`, Testcontainers, `CurrentUserService` simulado con `LifecycleTestUsers`; lee el `MeterRegistry` antes y después):
    - `:validate` de una `REPORTED` sube en 1 `to_status="VALIDATED"` y ningún otro (criterio 1);
    - `:request-info` de una `REPORTED` sube en 1 `to_status="REPORTED"` (criterio 3);
    - transición no válida (409), rol que no corresponde (403) e incidencia que no existe (404): ningún contador cambia (criterio 5);
    - con el listener de la decisión 3 lanzando para esa incidencia, `:validate` falla, ningún contador cambia y no queda ningún `StatusChange` de esa incidencia (criterio 6).
- Verificar: `./mvnw -Dtest='StatusChangeMetricsTest,StatusChangeServiceTest,StatusChangeMetricsIntegrationTest' test`
- [x] Hecho

### 3. Contar en `AssignmentService` (primero el test)

- Ficheros: `lifecycle/AssignmentService.java` (constructor y `recordAssignment`), `lifecycle/AssignmentServiceTest.java` (mock en el constructor) y `lifecycle/StatusChangeMetricsIntegrationTest.java`.
- Test que lo demuestra:
  - `AssignmentServiceTest`: asignar y reasignar llaman a `countAfterCommit(ASSIGNED)` después del `save`; si el departamento no existe o la transición no vale, no lo llama.
  - `StatusChangeMetricsIntegrationTest`: `:assign` de una `VALIDATED` sube en 1 `to_status="ASSIGNED"`, y reasignar una `ASSIGNED` sube otra vez en 1 (criterio 2).
- Verificar: `./mvnw -Dtest='AssignmentServiceTest,StatusChangeMetricsIntegrationTest' test`
- [x] Hecho

### 4. Cierre automático (primero el test)

- Ficheros: `lifecycle/AutoCloseIntegrationTest.java` (dos tests nuevos). Sin código nuevo: el cierre automático pasa por `applyTransition` (paso 2).
- Test que lo demuestra (criterio 4):
  - una incidencia resuelta hace más del plazo: `task.closeExpired()` sube en 1 `to_status="CLOSED"`;
  - una resuelta dentro del plazo, o reabierta después de resolverse: `closeExpired()` no sube `CLOSED`.
- Verificar: `./mvnw -Dtest=AutoCloseIntegrationTest test`
- [x] Hecho

### 5. Los 8 contadores al arrancar (primero el test)

- Ficheros: `lifecycle/StatusChangeMetricsStartupIntegrationTest.java` (nuevo). Sin código nuevo (lo hace el constructor del paso 1).
- Test que lo demuestra (criterio 8): `@SpringBootTest` con Testcontainers y `@DirtiesContext(classMode = BEFORE_CLASS)` (decisión 4); en el `MeterRegistry`, `incident.status.changes` tiene exactamente los 8 valores de `IncidentStatus` en `to_status`, todos a 0, y ninguno más.
- Verificar: `./mvnw -Dtest=StatusChangeMetricsStartupIntegrationTest test`
- [x] Hecho

### 6. Exposición en el puerto de gestión (primero el test)

- Ficheros: `lifecycle/StatusChangeMetricsEndpointIntegrationTest.java` (nuevo). Sin código nuevo: la configuración es la de `shared/001`.
- Test que lo demuestra (`RANDOM_PORT`, `@LocalManagementPort` y `@LocalServerPort`, como `ManagementEndpointsIntegrationTest`):
  - tras un `:validate` que hace commit, `/actuator/prometheus` en el puerto de gestión contiene la línea `incident_status_changes_total{...to_status="VALIDATED"...}` con el valor anterior más 1 (criterio 9);
  - `/actuator/prometheus` en el puerto de la API sigue dando 404 (criterio 9);
  - todas las líneas `incident_status_changes_total{` tienen solo la etiqueta `to_status` (además de las comunes, si las hay), sus valores son los 8 del enum, y no contienen el id de la incidencia, el correo del usuario ni el motivo del cambio (criterio 10).
- Verificar: `./mvnw -Dtest=StatusChangeMetricsEndpointIntegrationTest test`
- [x] Hecho

### 7. Panel en `monolith.json`

- Ficheros: `observability/grafana/dashboards/monolith.json` (un panel nuevo al final de `panels`, sin cambiar los demás).
- Panel: `id: 13`, `type: timeseries`, título "Cambios de estado por minuto", `gridPos` `{ "x": 0, "y": 48, "w": 24, "h": 8 }`, consulta `sum by (to_status) (rate(incident_status_changes_total{job="backend"}[$__rate_interval])) * 60`, `legendFormat` `{{to_status}}`, unidad "cambios/min", la misma fuente de datos que los demás paneles y sin `or vector(0)`.
- Test que lo demuestra (criterio 11): el job `observability` del CI; en local, que el JSON se lee, que los 12 paneles anteriores tienen el mismo `gridPos` que en `develop` y que no hay `vector(0)`.
- Verificar:
  - `node -e "JSON.parse(require('fs').readFileSync('observability/grafana/dashboards/monolith.json','utf8'))"`
  - `git diff origin/develop -- observability/grafana/dashboards/monolith.json` (solo líneas añadidas)
  - `grep -rn "vector(0)" observability/grafana/dashboards` (sin resultados)
- Manual (criterio 12): `docker compose --profile app --profile observability up -d`, `node scripts/demo-data/generate.mjs` y captura del panel con sus series por estado en la PR.
- [x] Hecho (JSON válido, diff solo con líneas añadidas y sin `vector(0)`).
- [x] Criterio 12, comprobado a mano el 2026-12-08 con `--profile app --profile observability` desde esta rama y dos tandas de `node scripts/demo-data/generate.mjs` (400 y 300 incidencias):
  - En Prometheus, `incident_status_changes_total{job="backend"}` tiene una serie por cada uno de los 8 `to_status`, sin más etiquetas que `instance` y `job`, todas mayores que 0: `VALIDATED` 570, `ASSIGNED` 469, `IN_PROGRESS` 364, `RESOLVED` 259, `CLOSED` 119, `REJECTED` 56, `REOPENED` 35 y `REPORTED` 28.
  - En Grafana, el panel "Cambios de estado por minuto" sale debajo de los de k6, a todo el ancho, con las 8 series por estado (pico de unos 680 cambios/min en `VALIDATED`), y dice "Sin datos" en un rango sin series. Las capturas no van al repositorio.

### 8. Documentación y CHANGELOG

- Ficheros: `CHANGELOG.md` (entrada en `[Unreleased]` → `Added`: métrica `incident_status_changes_total` por `to_status`, contada después del commit, y el panel "Cambios de estado por minuto") y `docs/specs/lifecycle/README.md` (fila de la spec 014 y el componente `StatusChangeMetrics` donde se describen las piezas internas, si esa sección las enumera).
- Test que lo demuestra: ninguno (documentación).
- Verificar: revisión del diff.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde, con `ModularityTests` y `OpenApiContractTest` (la API no cambia, así que `docs/api/openapi.json` no se regenera) (criterio 13; pega aquí el resumen de la salida)

  ```
  [INFO] Tests run: 1887, Failures: 0, Errors: 0, Skipped: 0
  [INFO] BUILD SUCCESS
  ```

  Línea base del paso 0: 1840 tests (47 nuevos).
- [x] `git diff origin/develop -- pom.xml src/main/resources` vacío: sin dependencias, migraciones ni configuración nuevas (criterio 13)
- [x] Job `observability` del CI en verde (criterios 11 y 13), en el CI de la PR #316
- [x] Subagente `spec-verifier` con la ruta de la spec y `/code-review` sobre el diff. Arreglado: exigir una transacción real además de la sincronización (`isActualTransactionActive`, criterio 7) y la deuda D-L22 (el conteo a mano en cada guardado). La descripción del panel aclara que `REPORTED` son solicitudes de información y `ASSIGNED` incluye las reasignaciones. Sin cambios, porque los fija la spec: que falle sin transacción (criterio 7), y el título del panel y la descripción de la métrica
- [x] Cada criterio de aceptación tiene su test (el 12 es manual y está comprobado en Grafana, paso 7):
  - Criterio 1 → `StatusChangeMetricsIntegrationTest` (`:validate`)
  - Criterio 2 → `StatusChangeMetricsIntegrationTest` (`:assign` y reasignación)
  - Criterio 3 → `StatusChangeMetricsIntegrationTest` (`:request-info`)
  - Criterio 4 → `AutoCloseIntegrationTest` (cierra y cuenta; descarta y no cuenta)
  - Criterio 5 → `StatusChangeMetricsIntegrationTest` (409, 403, 404) y `StatusChangeServiceTest`/`AssignmentServiceTest`
  - Criterio 6 → `StatusChangeMetricsIntegrationTest` (fallo forzado después del guardado)
  - Criterio 7 → `StatusChangeMetricsTest`
  - Criterio 8 → `StatusChangeMetricsStartupIntegrationTest` y `StatusChangeMetricsTest`
  - Criterio 9 → `StatusChangeMetricsEndpointIntegrationTest`
  - Criterio 10 → `StatusChangeMetricsEndpointIntegrationTest` y `StatusChangeMetricsTest`
  - Criterio 11 → job `observability` del CI y paso 7
  - Criterio 12 → comprobación en Prometheus y Grafana (paso 7)
  - Criterio 13 → `./mvnw -B verify` y job `observability`
- [x] `docs/api/openapi.json` sin cambios; `workspace.dsl` y ADR sin cambios (no cambia la estructura)
- [x] Spec en `estado: implementada`

## ¿Qué haría fallar esto?

- **Contar al guardar y no al commit** (llamar a `increment()` directamente) → el criterio 6 y el *rollback* del paso 1 lo detectan.
- **Olvidar uno de los tres sitios** (sobre todo la reasignación o `requestInfo`, que no publican `IncidentStatusChanged`) → criterios 2 y 3 en integración y los tests de los servicios.
- **Un cuarto guardado de `StatusChange` en el futuro** sin `countAfterCommit` → no lo detecta ningún test de esta spec. Se mitiga dejando el aviso en el Javadoc de `StatusChangeMetrics` y en `docs/specs/lifecycle/README.md`.
- **Deltas que se cruzan entre tests** del mismo contexto → cada test compara antes y después de su propia acción, y en los tests de integración no corre la tarea de cierre automático (`auto-close-cron=-`). Un listener asíncrono no guarda `StatusChange`.
- **Contexto compartido en el criterio 8** → `@DirtiesContext(BEFORE_CLASS)`; cuesta un arranque más de contexto (unos segundos en `verify`).
- **El listener que fuerza el fallo (decisión 3) afecta a otros tests** → solo lanza para el id que marca el test y vive en la `@TestConfiguration` de esa clase, que tiene su propio contexto.
- **Mover sin querer otro panel o romper el JSON** → `git diff` del paso 7 solo con líneas añadidas, `JSON.parse` y el job `observability`.
- **Etiquetas con datos personales o de cardinalidad alta** → criterio 10 (unitario y en `/actuator/prometheus`).

## Riesgos y notas

- **Límite conocido (de la spec):** si el proceso muere entre el commit y el `afterCommit`, ese cambio no se cuenta; el contador vuelve a 0 en cada arranque. El total exacto sigue en `status_changes`. No se registra como deuda: es lo que se espera de un contador de operación.
- `StatusChangeMetrics` se usa desde el paquete raíz de `lifecycle`, pero ningún otro módulo lo ve: `ModularityTests` no cambia.
- El cambio en los constructores de `StatusChangeService` y `AssignmentService` obliga a tocar sus tests unitarios (un `mock` más), y nada más.
