# Plan · 013 · Fechas para el relleno del panel

Spec: [spec.md](spec.md) · Issue: **#258** (una sola PR, la #303, con spec, plan, medición, código, tests y documentación, `Closes #258`) · Solo toca `lifecycle`: lo revisa Javi (P4), único usuario del método

## Contexto

El relleno inicial de `incident_facts` (DD-006 7.3) necesita, por incidencia, la fecha del primer `RESOLVED`, la del cierre y el departamento de la asignación activa, sin leer tablas de `lifecycle`. Este plan añade `StatusChangeService.resolutionDates(pageSize, pageToken)`, paginado por `incidentId`, sin endpoint ni rol, con una sola consulta sobre `status_changes` y `assignments`, y mide esa consulta con 100.000 y 1.000.000 de incidencias antes de decidir si hace falta algún índice. Sin migraciones (salvo que la medición lo justifique, paso 5) y sin dependencias nuevas en `pom.xml`.

## Hechos comprobados en `develop` (`2170239`)

- **`status_changes`** (`V202610281700__lifecycle_create_status_changes.sql`): `to_status varchar(255)` con `CHECK` de los valores de `IncidentStatus`, guardado con `@Enumerated(STRING)`; índice `status_changes_incident_created_idx (incident_id, created_at desc, id desc)`.
- **`assignments`** (`V202610301000__lifecycle_create_assignments.sql`): `department_id not null`, `ended_at` nulo en la activa; índice único parcial `assignments_incident_active_idx (incident_id) where ended_at is null`. Una asignación solo termina cuando la sustituye otra (`AssignmentService`, `findByIncidentIdAndEndedAtIsNull(...).end(now)`), así que las cerradas conservan la suya.
- **Asignar guarda un `StatusChange` a `ASSIGNED`**, también al reasignar (`AssignmentService`, aunque la reasignación no publique `IncidentStatusChanged`): toda incidencia con asignación tiene algún cambio de estado.
- **Paginación:** `CursorPages` (paquete raíz de `lifecycle`) y `shared.CursorPage.of` construyen el token con `shared.PageCursor`, que codifica `(createdAt, id)`. Aquí el cursor es solo el `incidentId`, así que no se pueden reutilizar tal cual. El `record CursorPage(items, nextPageToken)` sí, con su constructor. `PageCursor.InvalidPageTokenException` es pública.
- **Repositorios de `lifecycle`:** todas las consultas de `StatusChangeRepository` son JPQL con `Limit`; las nativas (`NotificationRepository`, `NotificationPreferenceRepository`) son solo `insert ... on conflict`.
- **Tests que se amplían:** `StatusChangeServiceTest` (Mockito) y `StatusChangeRepositoryIntegrationTest` (Testcontainers). Los tests de integración de `lifecycle` ya preparan incidencias y asignaciones reales (`StatusChangeIntegrationTest`, `AssignmentIntegrationTest`).
- **Carga por SQL** (`scripts/volume-data/README.md`): `generate --size <N>` crea la plantilla `urbanpulse_ref_<N>` (semilla 42 y fecha de referencia 2026-11-01 por defecto) y `restore <N>` la copia en `urbanpulse_bench`. Reparto: `CLOSED` 55 %, 4 % de reaperturas, 40 % de cierres por plazo, una asignación por cada paso a `ASSIGNED`.

## Decisiones de este plan (a aprobar junto con él)

1. **Token propio por `incidentId`:** clase de paquete `lifecycle/IncidentIdPageToken`, que codifica el id en Base64 URL sin relleno y lanza `PageCursor.InvalidPageTokenException` si el token no se puede decodificar (vacío, no Base64, no numérico o menor que 1). No se toca `shared` (P1) ni `CursorPages`.
2. **Una sola consulta JPQL** en `StatusChangeRepository`, con proyección a un `record` interno `lifecycle/domain/ResolutionDatesRow(incidentId, firstResolvedAt, closedAt, departmentId)`:
   ```
   select new ...ResolutionDatesRow(s.incidentId,
          min(case when s.toStatus = RESOLVED then s.createdAt end),
          min(case when s.toStatus = CLOSED then s.createdAt end),
          a.departmentId)
   from StatusChange s
   left join Assignment a on a.incidentId = s.incidentId and a.endedAt is null
   where s.incidentId > :afterIncidentId
   group by s.incidentId, a.departmentId
   order by s.incidentId
   ```
   con `Limit` de `pageSize + 1`. **Sustituida por la decisión 5** (la forma de la consulta; el resto de esta decisión sigue igual). La primera página usa `afterIncidentId = 0` (los ids empiezan en 1), así que hay una sola consulta para todas las páginas. El `left join` no multiplica filas: hay como mucho una asignación activa por incidencia. JPQL como el resto del repositorio, con tipos (`Instant`) sin conversiones a mano.
3. **Validación en el servicio, en este orden:** `pageSize` fuera de 1..1.000 → `IllegalArgumentException`; token → `InvalidPageTokenException`; después la consulta. Nada lee `CurrentUserService` (criterio 8).
4. **La consulta medida es la que ejecuta Hibernate:** el SQL de `medicion.sql` se copia del log del test del paso 2 (`logging.level.org.hibernate.SQL=debug` solo al copiarlo), cambiando solo los parámetros por variables de `psql`.
5. **Agrupar primero y buscar el departamento con una subconsulta escalar** (decisión de Jose, 2026-12-06, tras la medición del paso 5). La consulta de la decisión 2 se degradaba al final del recorrido: une `assignments` antes de agrupar, y con 1.000.000 la página final leía 95 veces más bloques que la primera y el recorrido completo tardaba 62 s. Se midieron cuatro formas con el mismo `medicion.sql`, sin índices nuevos, sobre `urbanpulse_ref_100000` y `urbanpulse_ref_1000000` (bloques = `Buffers: shared hit` del nodo superior, caché caliente):

   | Tamaño | Consulta | 1ª página | Página final | Final / 1ª | `assignments` | Recorrido completo |
   |---|---|---|---|---|---|---|
   | 100.000 | orig | 159 bl · 8,56 ms | 4.082 bl · 36,99 ms | ×25,7 | `assignments_incident_active_idx`; en la final, Merge Join desde el principio (82.912 filas) | 1.308 ms |
   | 100.000 | **a** | 2.990 bl · 2,43 ms | 2.981 bl · 2,37 ms | ×1,0 | `assignments_incident_started_idx` + filtro `ended_at is null`, 1 búsqueda por incidencia | **63 ms** |
   | 100.000 | b | 159 bl · 3,66 ms | 3.079 bl · 3,41 ms | ×19,4 | `assignments_incident_active_idx` desde `after` | 159 ms |
   | 100.000 | a3 | 894 bl · 10,64 ms | 892 bl · 11,32 ms | ×1,0 | **`Seq Scan`** + Hash Join (80.000 filas) | 104 ms |
   | 1.000.000 | orig | 168 bl · 4,49 ms | 16.007 bl · 9,81 ms | ×95,3 | `assignments_incident_active_idx`; en la final, una búsqueda por cambio de estado (4.011) | 62.088 ms |
   | 1.000.000 | **a** | 4.000 bl · 2,04 ms | 4.008 bl · 2,11 ms | ×1,0 | `assignments_incident_started_idx` + filtro, 1 búsqueda por incidencia | **524 ms** |
   | 1.000.000 | b | 168 bl · 2,91 ms | 3.147 bl · 3,58 ms | ×18,7 | `assignments_incident_active_idx` desde `after` | 1.371 ms |
   | 1.000.000 | a3 | 4.000 bl · 2,11 ms | 4.008 bl · 2,06 ms | ×1,0 | `assignments_incident_active_idx`, 1 búsqueda por incidencia | 1.296 ms |

   - **orig**: la de la decisión 2 (join antes de agrupar). **a**: agrupar `status_changes` por incidencia y sacar el departamento con `(select a.departmentId from Assignment a where a.incidentId = s.incidentId and a.endedAt is null)` en el `select`. **b**: el join de la decisión 2 con `a.incidentId > :afterIncidentId` en el `on`. **a3**: la página agrupada en una subconsulta del `from` (con el límite dentro) y el `left join` a `assignments` fuera.
   - **Se elige la a:** es la única que no se degrada al final del recorrido con los dos tamaños (×1,0) y sin `Seq Scan` en ninguno, y la más rápida en el recorrido completo (63 ms y 524 ms, frente a 1.308 ms y 62 s). La b sigue leyendo al final unas 19 veces más bloques que en la primera página, y la a3 depende del tamaño (con 100.000 el planificador lee `assignments` entera). La a es JPQL como el resto del repositorio, y Hibernate genera exactamente esta forma (`medicion.md`).
   - **Condición 2 del paso 5, corregida:** decía "`assignments` se lee por `assignments_incident_active_idx`". La a lee la asignación activa de cada incidencia por `assignments_incident_started_idx (incident_id, started_at desc, id desc)` con el filtro `ended_at is null`: una búsqueda por incidencia, sin recorrer la tabla, que es lo que pide la decisión 7 de la spec. La condición pasa a ser "`assignments` se lee por un índice que empieza por `incident_id`, con una búsqueda por incidencia de la página y sin `Seq Scan`". Se corrige, no se relaja: sigue prohibiendo recorrer la tabla y unir por cada cambio de estado. Sin índices nuevos.
   - La subconsulta escalar da como mucho una fila por el índice único parcial (una asignación activa por incidencia); si diera más, PostgreSQL fallaría en vez de duplicar filas.

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde. En cada paso, primero el test (rojo) y después el código. En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (preparación).
- `git fetch origin && git merge origin/develop` en `feature/resolution-dates-backfill`. Spec en `estado: aprobada` (hecho con este plan).
- Verificar: `./mvnw -B verify` como línea base: anotar el número de tests.
- [x] Hecho: línea base de 1.635 tests, 0 fallos, `BUILD SUCCESS`.

### 1. Token de página por `incidentId` (primero el test)
- Ficheros: `lifecycle/IncidentIdPageToken.java` (nuevo, de paquete) y `lifecycle/IncidentIdPageTokenTest.java`.
- Test que lo demuestra, `IncidentIdPageTokenTest`:
  - ida y vuelta: `decode(encode(42))` da 42, y el token no contiene el id en claro;
  - criterio 7 (parte del token): `null` no es un token (primera página, lo trata el servicio); vacío, en blanco, no Base64, no numérico, `0` y negativo lanzan `PageCursor.InvalidPageTokenException`.
- Verificar: `./mvnw -Dtest=IncidentIdPageTokenTest test`
- [x] Hecho

### 2. Consulta de la página en `StatusChangeRepository` (primero el test)
- Ficheros: `lifecycle/domain/ResolutionDatesRow.java` (nuevo), `lifecycle/domain/StatusChangeRepository.java` (`findResolutionDatesAfter(Long afterIncidentId, Limit limit)`) y `lifecycle/domain/StatusChangeRepositoryIntegrationTest.java`.
- Test que lo demuestra, en `StatusChangeRepositoryIntegrationTest` (Testcontainers, filas guardadas con `StatusChangeRepository` y `AssignmentRepository`):
  - una fila por incidencia, en orden ascendente de `incidentId`, solo las que tienen cambios (criterios 1 y 2);
  - `firstResolvedAt` es el `RESOLVED` más antiguo y `closedAt` el `CLOSED` (también con `actorId` nulo); `REJECTED` no es cierre (criterios 1, 4 y 5);
  - `departmentId`: el de la asignación sin `ended_at`, el nuevo tras una reasignación, el de la cerrada y nulo sin asignación (criterio 11);
  - `Limit` de 2 con una incidencia de muchos cambios devuelve 2 incidencias, no 2 cambios (criterio 3), y `afterIncidentId` empieza en el siguiente id.
- Verificar: `./mvnw -Dtest=StatusChangeRepositoryIntegrationTest test`
- [x] Hecho

### 3. `resolutionDates` y su DTO en `StatusChangeService` (primero el test)
- Ficheros: `lifecycle/IncidentResolutionDates.java` (nuevo, paquete raíz, `record` con `incidentId`, `firstResolvedAt`, `closedAt` y `departmentId`), `lifecycle/StatusChangeService.java` (`@Transactional(readOnly = true) resolutionDates(int pageSize, String pageToken)`) y `lifecycle/StatusChangeServiceTest.java`.
- Test que lo demuestra, en `StatusChangeServiceTest` (Mockito):
  - criterio 7: `pageSize` 0 y 1.001 lanzan `IllegalArgumentException` sin consultar el repositorio; 1 y 1.000 se aceptan; un token ilegible lanza `InvalidPageTokenException` sin consultar;
  - criterio 8: `verifyNoInteractions(currentUserService)` en una llamada correcta;
  - criterio 3 (parte unitaria): sin token pide `afterIncidentId = 0` y `Limit.of(pageSize + 1)`; con `pageSize + 1` filas devuelve `pageSize` y el token del último `incidentId` devuelto; con `pageSize` filas o menos, `nextPageToken` nulo; con token, pide `afterIncidentId` = el id del token;
  - cada `ResolutionDatesRow` se convierte en un `IncidentResolutionDates` con los mismos cuatro valores.
- Verificar: `./mvnw -Dtest='StatusChangeServiceTest,ModularityTests' test`
- [x] Hecho

### 4. Recorrido de punta a punta (primero el test)
- Ficheros: `lifecycle/ResolutionDatesIntegrationTest.java` (nuevo, solo test).
- Test que lo demuestra (`@SpringBootTest`, Testcontainers, cambios y asignaciones reales con `StatusChangeService` y `AssignmentService`, `CurrentUserService` con `@MockitoBean` para el actor de esas acciones; `resolutionDates` se llama sin usuario):
  - criterio 1: las cinco incidencias recorridas con `pageSize` 2, cada una una vez y en orden, con sus fechas y su `departmentId`;
  - criterio 2: una incidencia recién creada, sin cambios, no aparece;
  - criterio 3: con cinco, páginas de 2, 2 y 1, y solo la última sin `nextPageToken`; con exactamente 2, una página sin token; con una incidencia de muchos cambios y `pageSize` 1, una sola fila;
  - criterio 4: resuelta, reabierta, vuelta a resolver y cerrada da el primer `RESOLVED` y el cierre;
  - criterio 5: cerrada por plazo (`AutoCloseTask` o un `StatusChange` a `CLOSED` con `actorId` nulo) da su `closedAt`;
  - criterio 6: recorrido a medias; se resuelve una de una página ya leída y otra de una sin leer: la primera no vuelve a salir y la segunda sale una vez, con su `firstResolvedAt`;
  - criterio 11: asignada a A, reasignada de A a B y cerrada tras asignarse a A dan A, B y A.
- Verificar: `./mvnw -Dtest='ResolutionDatesIntegrationTest,ModularityTests,OpenApiContractTest' test` (criterio 9: sin ciclos ni clases internas, y `docs/api/openapi.json` sin cambios).
- [x] Hecho

### 5. Medición con 100.000 y 1.000.000 de incidencias (criterio 10, decisión 7)
- Ficheros: `docs/specs/lifecycle/013-fechas-para-el-relleno-del-panel/medicion.sql` (nuevo: el SQL de Hibernate del paso 2, decisión 4 del plan) y `medicion.md` (nuevo: resultados).
- `medicion.sql`, con la variable `after` de `psql`:
  1. `VACUUM ANALYZE status_changes, assignments`;
  2. `EXPLAIN (ANALYZE, BUFFERS)` de la primera página (`after = 0`, límite 1.001), tres veces, y se anota la última (caché caliente);
  3. el `incidentId` que deja 1.000 incidencias por delante (`select incident_id from (select distinct incident_id from status_changes order by 1 desc offset 1000 limit 1) t \gset`) y el mismo `EXPLAIN` de esa página del final;
  4. un bloque `DO` que recorre todas las páginas de 1.000 con la misma consulta y escribe con `RAISE NOTICE` el número de páginas, de filas y el tiempo total (`clock_timestamp()`).
- Comando (con `docker compose up -d` y Java 17; `generate` de 1.000.000 tarda varios minutos):
  ```bash
  for N in 100000 1000000; do
    node scripts/volume-data/volume.mjs generate --size $N   # sáltalo si urbanpulse_ref_$N ya existe y está verificada
    node scripts/volume-data/volume.mjs restore $N
    docker compose exec -T postgres psql -U urbanpulse -d urbanpulse_bench -v after=0 \
      -f - < docs/specs/lifecycle/013-fechas-para-el-relleno-del-panel/medicion.sql \
      > "${TMPDIR:-/tmp}/medicion-013-$N.txt"
  done
  ```
  (la salida completa se queda fuera del repositorio; en `medicion.md` van los planes y los números.)
- `medicion.md` recoge: base (`urbanpulse_ref_<N>`), semilla y fecha de referencia de `dataset_info`, huella, máquina (CPU, RAM, versión de PostgreSQL), los cuatro planes (2 tamaños × primera y final) con tiempo y bloques leídos, y el tiempo del recorrido completo de cada tamaño, sin umbral.
- Test que lo demuestra: ninguno del CI (spec: el 10 es una medición). Se cumple si en los cuatro planes:
  - `status_changes` se lee por `status_changes_incident_created_idx` (o un `Index Scan` equivalente) desde `after`, sin `Seq Scan` ni `Sort`/`HashAggregate` de toda la tabla;
  - `assignments` se lee por un índice que empieza por `incident_id`, con una búsqueda por incidencia de la página y sin `Seq Scan` (condición corregida en la decisión 5);
  - la página del final no lee muchos más bloques que la primera.
- Si no se cumple: **PARA.** Se propone en este plan el cambio (índice nuevo con su migración, o reescribir la consulta agrupando primero la página y uniendo después las asignaciones) con la medición antes y después, y se espera la aprobación antes de tocar el código o el esquema.
- Verificar: `node scripts/volume-data/volume.mjs verify` sobre la base de cada medición (las reglas del dominio se cumplen) y revisar `medicion.md` contra las tres condiciones.
- [x] Hecho: las tres condiciones se cumplen con los dos tamaños (`medicion.md`), sin índices nuevos; `verify` en verde sobre las dos bases.

### 6. Documentación de cierre
- Ficheros:
  - `docs/specs/lifecycle/README.md`: en "Lo usa `search` (P4)", `StatusChangeService.resolutionDates`, solo para el relleno del panel (ADR-0019), sin endpoint ni rol, con el departamento de la asignación activa.
  - `CHANGELOG.md`: `Added` en `[Unreleased]`.
  - La spec pasa a `estado: implementada` y este plan queda con los pasos marcados.
- Test que lo demuestra: ninguno (solo documentación).
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1724, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (con el arreglo del token de la revisión) (línea base del paso 0: 1.635; la diferencia son los tests de esta spec y los que han entrado desde `develop`).
- [x] Subagente `spec-verifier` con la ruta de la spec (LISTO, sin hallazgos críticos ni importantes) y `/code-review` sobre el diff (tres detalles menores: el token solo acepta la forma de `encode`, con su test, y el README recoge el ámbito del técnico del ADR-0019; el cursor que no vuelve atrás es la decisión 5 de la spec).
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (cinco incidencias, fechas y departamento) → `StatusChangeRepositoryIntegrationTest` (paso 2) y `ResolutionDatesIntegrationTest` (paso 4)
  - Criterio 2 (sin cambios no aparece) → `StatusChangeRepositoryIntegrationTest` y `ResolutionDatesIntegrationTest`
  - Criterio 3 (tamaño de página en incidencias) → `StatusChangeRepositoryIntegrationTest`, `StatusChangeServiceTest` y `ResolutionDatesIntegrationTest`
  - Criterio 4 (primer `RESOLVED` tras reabrir) → `StatusChangeRepositoryIntegrationTest` y `ResolutionDatesIntegrationTest`
  - Criterio 5 (cierre por plazo) → `StatusChangeRepositoryIntegrationTest` y `ResolutionDatesIntegrationTest`
  - Criterio 6 (cambios durante el recorrido) → `ResolutionDatesIntegrationTest`
  - Criterio 7 (`pageSize` y token no válidos) → `IncidentIdPageTokenTest` (paso 1) y `StatusChangeServiceTest` (paso 3)
  - Criterio 8 (sin usuario actual) → `StatusChangeServiceTest`
  - Criterio 9 (fronteras y contrato) → `ModularityTests` y `OpenApiContractTest`
  - Criterio 10 (medición) → `medicion.md` (paso 5)
  - Criterio 11 (departamento activo, reasignada y cerrada) → `StatusChangeRepositoryIntegrationTest` y `ResolutionDatesIntegrationTest`
- [x] `docs/api/openapi.json` sin cambios: no hay endpoint.
- [x] `workspace.dsl` y ADR: sin cambios en esta PR. La dependencia `search → lifecycle` por este método ya la recoge el ADR-0019 (aceptado en la #297), con `AGENTS.md` y `workspace.dsl` al día.

## ¿Qué haría fallar esto?

- Más de una asignación activa haría fallar la subconsulta escalar (decisión 5) → no puede pasar por el índice único parcial; lo vigilan el criterio 3 y el 11 con una incidencia reasignada en el paso 2.
- `pageSize` contado en cambios y no en incidencias (agrupar después de limitar) → criterio 3 con una incidencia de muchos cambios y `pageSize` 1.
- Comparar `toStatus` con texto en vez del enum, o tomar el `max` en vez del `min` → criterio 4 (reabierta y vuelta a resolver).
- Un token que mezcle el formato `(createdAt, id)` de `PageCursor` con el de `incidentId` → `IncidentIdPageTokenTest` y el criterio 7.
- La medición sobre un SQL distinto del que ejecuta Hibernate daría planes que no son los reales → `medicion.sql` sale del log del test del paso 2 (decisión 4 del plan).
- Estadísticas viejas tras `restore` darían un plan peor que el real → `VACUUM ANALYZE` al principio de `medicion.sql`.
- Con 1.000.000, el plan puede unir `assignments` por cada cambio de estado antes de agrupar (unos 5 por incidencia) en vez de por incidencia → pasó con la consulta de la decisión 2; la decisión 5 agrupa primero y busca una vez por incidencia, y una página a mitad del recorrido la vigila el paso 2.

## Riesgos y notas

- El ADR-0019 (aceptado en la #297) ya deja a `search` llamar al método y recoge el departamento de la asignación activa. Implementarlo no crea ninguna dependencia nueva para `lifecycle`.
- `generate --size 1000000` tarda varios minutos y necesita espacio en el volumen de Docker. Si la plantilla ya existe y está verificada, basta con `restore`: `generate` la borra y la vuelve a crear.
- Lo que cambie durante el recorrido lo corrigen los eventos en `search` (DD-006 7.4); este método no da una foto coherente de todas las páginas, solo de cada una (decisión 5 de la spec).
- Sin deuda técnica nueva. D-L8 (`incidentIdsAssignedTo` sin paginar) no cambia, pero el relleno ya no la usa.
