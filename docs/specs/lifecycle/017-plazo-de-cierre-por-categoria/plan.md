# Plan · 017 · Plazo de cierre automático por categoría

Spec: [spec.md](spec.md)

Cada paso empieza por su test (rojo) y termina con él en verde y un commit. Solo se ejecutan los tests del paso; la suite completa (`./mvnw -B verify`) la ejecuta el CI.

## Decisiones del plan

1. **El modelo es la spec 012.** Entidad, repositorio con `lockForChange` (bloqueo consultivo por categoría), servicio con `requireAnyRole(Role.ADMIN)` y auditoría, resultado `SetResult` para elegir entre 201 y 200 en el controlador, y excepción 404 propia.
2. **La selección de candidatas no cambia.** La tarea sigue usando `findIncidentIdsWhoseLastChangeIs` (la consulta de la spec 006, decisión 9 de la spec), solo con otro corte. Así los tests de la spec 006 siguen igual (criterio 14) y lo que se mide es la misma consulta. Para cada candidata, además de `IncidentService.findById`, la tarea lee su último cambio con el método que ya existe (`findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc`): da el instante del `RESOLVED` y su id, que es la clave del aviso. Si ya no es el `RESOLVED` seleccionado (cambió después de la selección), lo deja en el log como "ya no cumple el plazo", como la spec 006. Sin plazos propios y sin ventana de aviso (`auto-close-warning-days` = 0), toda candidata cumple el plazo general y la tarea la cierra directamente, como en la spec 006, sin esas dos lecturas.
3. **El aviso vive en `lifecycle.notification`.** `AutoCloseWarnings` (público dentro del módulo, para la tarea del paquete raíz) crea el aviso en su propia transacción. La inserción con correo (`insertAndQueueEmail` de `NotificationListener`) pasa a una clase propia del paquete, `NotificationWriter`, que crean los dos con sus mismos repositorios, para no duplicarla; el constructor de `NotificationListener` no cambia.
4. **Días que faltan.** `ceil((resolvedAt + plazo − ahora) / 1 día)`, como mínimo 1.
5. **`auto-close-warning-days`** se valida en el constructor de `AutoCloseTask`, como `auto-close-days`: negativo, la aplicación no arranca.
6. **Migración** `V202612111215__lifecycle_create_auto_close_deadlines.sql`: posterior a la última de `develop` (`V202612081600`). La #317 todavía no tiene migración; si al hacer merge entra una más nueva, se renombra esta.

## Pasos

### 1. Tabla, entidad y repositorio

- Ficheros: `db/migration/V202612111215__lifecycle_create_auto_close_deadlines.sql`, `lifecycle/domain/AutoCloseDeadline.java`, `lifecycle/domain/AutoCloseDeadlineRepository.java`.
- Test: `AutoCloseDeadlineRepositoryIntegrationTest` (guardar y listar por `categoryId`, `CHECK` de 3 a 90, bloqueo).
- Verificar: `./mvnw -q -Dtest=AutoCloseDeadlineRepositoryIntegrationTest test`
- [x] Hecho

### 2. Servicio de plazos

- Ficheros: `lifecycle/AutoCloseDeadlineService.java`, `AutoCloseDeadlineResponse.java`, `AutoCloseDeadlinesResponse.java`, `AutoCloseDeadlineSetResult.java`, `AutoCloseDeadlineNotFoundException.java`.
- Test: `AutoCloseDeadlineServiceTest` (criterios 1, 2, 3, 5, 6 y 7: auditoría, sin auditoría si es el mismo, 422, 404, roles).
- Verificar: `./mvnw -q -Dtest=AutoCloseDeadlineServiceTest test`
- [x] Hecho

### 3. Controlador y contrato

- Ficheros: `lifecycle/web/AutoCloseDeadlineController.java`, `lifecycle/web/SetAutoCloseDeadlineRequest.java`, `docs/api/openapi.json`.
- Test: `AutoCloseDeadlineControllerTest` (criterios 1 a 7: 201/200/204, `Location`, 400, 401, 403 con los cuatro roles, 404, 422) y `OpenApiContractTest`.
- Verificar: `./mvnw -q -Dtest=AutoCloseDeadlineControllerTest,OpenApiContractTest test`
- [x] Hecho

### 4. Integración y concurrencia de la gestión

- Ficheros: solo tests.
- Test: `AutoCloseDeadlineIntegrationTest` (criterios 1, 2, 5 y 6 contra PostgreSQL, con la auditoría) y `AutoCloseDeadlineConcurrencyIntegrationTest` (criterio 8).
- Verificar: `./mvnw -q -Dtest='AutoCloseDeadline*IntegrationTest' test`
- [x] Hecho

### 5. Aviso previo al cierre

- Ficheros: `notification/NotificationMessages.java` (`autoCloseWarning`, con "confírmala o reábrela"), `notification/EventKeys.java` (`autoCloseWarning`), `notification/NotificationWriter.java` (extraído de `NotificationListener`), `notification/AutoCloseWarnings.java`.
- Test: `NotificationMessagesTest` (texto con 1 y con N días), `EventKeysTest` (una clave por resolución), `AutoCloseWarningsTest` (clave, `PENDING` y un solo `NotificationCreated` con el correo activo, nada si ya estaba). Siguen en verde `NotificationListenerTest`, `NotificationListenerIntegrationTest` y `NotificationIntegrationTest`.
- Verificar: `./mvnw -q -Dtest='NotificationMessagesTest,EventKeysTest,AutoCloseWarningsTest,NotificationListener*,NotificationIntegrationTest' test`
- [x] Hecho

### 6. La tarea con el plazo de cada categoría y el aviso

- Ficheros: `lifecycle/AutoCloseTask.java`, `application.yml` (`auto-close-warning-days`).
- Test: `AutoCloseTaskTest` (criterios 9 a 12, 15, 17, 18, 21 y 22 con `Clock` fijo; los de la spec 006 solo cambian el constructor), `AutoCloseWarningDaysStartupTest` (criterio 22: con un valor negativo no arranca) y, sin cambios, `AutoCloseDeadlinePropertyIntegrationTest`.
- Verificar: `./mvnw -q -Dtest='AutoCloseTaskTest,AutoCloseWarningDaysStartupTest,AutoCloseDeadlinePropertyIntegrationTest' test`
- [x] Hecho

### 7. La tarea de punta a punta

- Ficheros: solo tests.
- Test: `AutoCloseByCategoryIntegrationTest` (criterios 9, 10, 11, 13, 15, 16, 18, 19 y 20) y, sin cambios, `AutoCloseIntegrationTest` (criterio 14).
- Verificar: `./mvnw -q -Dtest='AutoClose*IntegrationTest,StatusChangeRepositoryIntegrationTest' test`
- [x] Hecho

### 8. Frontend: pantalla "Plazo de cierre"

- Ficheros: `frontend/src/api/generated/api.ts` (regenerado), `features/lifecycle/admin/autoCloseDeadlinesApi.ts`, `AutoCloseDeadlinesPage.tsx` y sus tests; `app/access.ts`, `app/routes.tsx`; de P1, `AdminHomePage.tsx` y `adminMessages.ts` (declarados en la spec).
- Test: `autoCloseDeadlinesApi.test.ts`, `AutoCloseDeadlinesPage.test.tsx` (criterios 24 a 28), `navigation.test.tsx` (criterio 29), `AdminHomePage.test.tsx` (criterio 29) y `AuditLogPage.test.tsx` (criterio 30).
- Verificar: `cd frontend && npx vitest run <ficheros tocados>`
- [x] Hecho

### 9. Medición

- Ficheros: `medicion.md`.
- Plantilla de 1.000.000 con volume-data v2 (`generate --size 1000000`) y `restore 1000000` en `urbanpulse_bench`; un plazo de 3 días en una categoría y el general de 7. `EXPLAIN (ANALYZE, BUFFERS)` del SQL de Hibernate con el corte `ahora − 1 día` (una de calentamiento y la mediana de tres), número de candidatas y duración de `closeExpired` (línea de log).
- Umbrales (decisión 12): consulta < 2 s y tarea del día a día < 5 min. Los valores (2 s y 5 minutos) se fijaron antes de medir; aplicar los 5 minutos solo al día a día se decidió después de la primera medición, que dio 23 minutos con la base recién restaurada. Ese coste lo pone el cierre de cada incidencia (unas 54 por segundo, por el camino de la spec 006), no la selección. Y solo se da una vez, porque después la tarea corre cada noche. Se cumplen: ni lectura por páginas (decisión 9) ni índice.
- [x] Hecho

### 10. Documentación y cierre

- Ficheros: `deuda-tecnica.md` (D-L16 "Cerrada (spec 017, #330)" y D-L23 abierta), nota en la spec 006, fila en `docs/specs/lifecycle/README.md`, `docs/deployment.md`, tabla de rutas de la spec `frontend/001`, `CHANGELOG.md`, spec en `implementada`.
- Verificar: `cd frontend && npm run lint && npm run build && npm test`.
- [x] Hecho

## Verificación final

- [ ] Suite completa: la ejecuta el CI de la PR.
- [x] Cada criterio de aceptación tiene su test:
  - 1, 2 → `AutoCloseDeadlineServiceTest`, `AutoCloseDeadlineControllerTest`, `AutoCloseDeadlineIntegrationTest`
  - 3, 4 → `AutoCloseDeadlineServiceTest` (3), `AutoCloseDeadlineControllerTest`
  - 5, 6 → `AutoCloseDeadlineServiceTest`, `AutoCloseDeadlineControllerTest`, `AutoCloseDeadlineIntegrationTest`
  - 7 → `AutoCloseDeadlineServiceTest`, `AutoCloseDeadlineControllerTest`
  - 8 → `AutoCloseDeadlineConcurrencyIntegrationTest`
  - 9 a 13 → `AutoCloseTaskTest`, `AutoCloseByCategoryIntegrationTest`
  - 14 → `AutoCloseIntegrationTest`, `AutoCloseTaskTest` (los de la spec 006)
  - 15 a 21 → `AutoCloseTaskTest`, `AutoCloseWarningsTest`, `NotificationMessagesTest`, `AutoCloseByCategoryIntegrationTest`
  - 22 → `AutoCloseTaskTest`, `AutoCloseWarningDaysStartupTest`
  - 23 → `medicion.md`
  - 24 a 28 → `AutoCloseDeadlinesPage.test.tsx`, `autoCloseDeadlinesApi.test.ts`
  - 29 → `navigation.test.tsx`, `AdminHomePage.test.tsx`
  - 30 → `AuditLogPage.test.tsx`
- [x] `docs/api/openapi.json` y tipos del frontend regenerados.
- [x] `ModularityTests` en verde: solo se usan las API públicas de `identity` e `incidents`.

## ¿Qué haría fallar esto?

- Que la tarea lea mal el plazo (el de otra categoría o el general) → `AutoCloseTaskTest` con dos categorías y el general.
- Que el aviso se duplique al repetir la tarea → `AutoCloseByCategoryIntegrationTest` (dos ejecuciones) y `AutoCloseWarningsTest`.
- Que una incidencia que ya toca cerrar reciba también el aviso → criterio 18.
- Que la selección se vuelva lenta con el corte de 1 día → medición (paso 9).
- Que la migración quede antes que otra de `develop` → se comprueba en cada merge.

## Riesgos y notas

- Con el corte de `ahora − 1 día` entran casi todas las resueltas: cada una añade dos lecturas por clave (incidencia y último cambio). Lo dirá la medición.
- `NotificationWriter` es un movimiento dentro de `lifecycle.notification`, sin cambio de comportamiento: lo cubren los tests de avisos que ya existen.
