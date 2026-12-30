# Carga de datos por SQL

Datos para los experimentos de volumen (de 1.000 a 1.000.000 de incidencias) y para la demo, con un año de historia (spec [`incidents/010`](../../docs/specs/incidents/010-carga-de-datos-por-sql/spec.md), issue #194). Los genera SQL de PostgreSQL con semilla fija, así que con los mismos parámetros salen siempre iguales. Se guardan en una base plantilla y se copian en segundos en la base de trabajo antes de cada repetición.

Para la demo con fotos, contexto urbano y correos sigue estando [`scripts/demo-data/`](../demo-data/README.md), que va por la API.

## Uso

Con PostgreSQL de `docker compose` en marcha (`docker compose up -d`) y Java 17 para arrancar el backend:

```bash
node scripts/volume-data/volume.mjs generate --size 100000            # crea urbanpulse_ref_100000
node scripts/volume-data/volume.mjs restore 100000                    # copia la plantilla en la base de trabajo
node scripts/volume-data/volume.mjs verify                            # reglas del dominio en la base de trabajo
node scripts/volume-data/volume.mjs verify urbanpulse_ref_100000      # o en otra base
```

| Orden | Qué hace |
|---|---|
| `generate --size <N> [--seed <S>] [--reference-date <AAAA-MM-DD>]` | Crea `urbanpulse_ref_<N>` (la borra antes si existe), arranca el backend contra ella con el perfil `dev` para que Flyway cree el esquema y los usuarios de ejemplo, lo para, carga los datos, rellena `dataset_info` y ejecuta `verify` y, si se cumplen todas las reglas, la marca como verificada (`verified_at`) |
| `restore <N>` | Si `urbanpulse_ref_<N>` no está verificada, termina con error sin tocar nada. Si lo está, borra la base de trabajo (la de la restauración anterior), la crea como copia de `urbanpulse_ref_<N>`, comprueba que tiene la misma huella y los mismos recuentos y dice cuánto ha tardado |
| `verify [<base>]` | Comprueba las reglas del dominio (abajo) y dice cuál se incumple y en qué filas |

Termina con 0 si todo va bien, 1 si algo falla (una regla incumplida, el backend que no arranca o un error de PostgreSQL) y 2 con parámetros no válidos.

**`generate` crea el esquema con las migraciones de `target/classes`.** Si cambias de rama, ejecuta antes `./mvnw clean`: Maven no borra de `target/` las migraciones que ya no existen en la rama, y la plantilla saldría con el esquema de otra.

**`restore` reemplaza la base de las mediciones, que por defecto es `urbanpulse_bench`, no la de desarrollo (`urbanpulse`).** Cierra las sesiones que tenga abiertas, también las del backend. Para medir, arranca el backend apuntando a esa base: `DB_URL=jdbc:postgresql://localhost:5432/urbanpulse_bench`, y con otro directorio de adjuntos, `URBANPULSE_STORAGE_PATH=./data/bench-attachments`, porque la conciliación borra los ficheros que no tienen fila en su base (con Docker, [las dos variables equivalentes](../performance/README.md#medir)). Otra base se elige con `VOLUME_WORK_DB` (`DB_NAME` no se lee). La base de desarrollo nunca se reemplaza: `VOLUME_WORK_DB=urbanpulse` se rechaza, igual que una plantilla. `restore` tampoco reemplaza nunca una base del sistema. Solo copia una plantilla verificada: si `verify` encontró alguna regla incumplida al generarla, `restore` se niega antes de tocar la base de mediciones.

Las plantillas generadas antes de este cambio no tienen `verified_at`: vuelve a generarlas.

### Parámetros

| Parámetro | Por defecto | Valores |
|---|---|---|
| `--size` | (obligatorio) | De 1.000 a 1.000.000. 2.000 es el tamaño de demo |
| `--seed` | 42 | De 0 a 2.147.483.647 |
| `--reference-date` | 2026-11-01 | Fecha fija, no la de hoy: todas las fechas caen en los 12 meses anteriores |

### Variables de entorno

Todas son opcionales. No hay ninguna contraseña en el repositorio: `psql` se ejecuta dentro del contenedor y no la necesita.

| Variable | Por defecto | Para qué |
|---|---|---|
| `VOLUME_DB_SERVICE` | `postgres` | Servicio de PostgreSQL en `docker compose` |
| `DB_USER` | `urbanpulse` | Usuario de PostgreSQL |
| `VOLUME_WORK_DB` | `urbanpulse_bench` | Base de las mediciones que reemplaza `restore` (y que comprueba `verify` sin base). La de desarrollo (`urbanpulse`) nunca se reemplaza: se rechaza igual que una plantilla |
| `VOLUME_DB_JDBC` | `jdbc:postgresql://localhost:5432/` | Dirección de PostgreSQL para el backend que crea el esquema |
| `DB_PASSWORD` | (la de `application.yml`) | Contraseña que recibe ese backend |
| `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` | (un par aleatorio de un solo uso) | Par de claves de ese backend, que no atiende a nadie. Se usan solo si están las dos |
| `VOLUME_BACKEND_PORT` | `18080` | Puerto de ese backend |
| `VOLUME_BACKEND_TIMEOUT` | `600` | Segundos que se espera a que responda |

### Planes de las consultas (spec `incidents/014`)

```bash
node scripts/volume-data/explain.mjs --size 100000 --phase antes --writes
node scripts/volume-data/explain.mjs --size 100000 --phase despues --writes
node scripts/volume-data/explain.mjs --size 100000 --phase sin-indices   # la plantilla migrada, sin los índices (experimento 4)
```

Restaura `urbanpulse_ref_<N>` en la base de trabajo (con las mismas comprobaciones que `restore`, así que termina con 1 si la plantilla no está verificada) y ejecuta las consultas C1 a C5 con `EXPLAIN (ANALYZE, BUFFERS)`: una ejecución de calentamiento y la mediana de tres. El SQL es el que genera Hibernate, capturado en `sql/explain/` por `IncidentQuerySqlCaptureTest`. C1 y C2 se miden también con el plan genérico. Con `--phase despues` aplica antes la migración de índices; con `--phase sin-indices` parte de una plantilla que ya la tiene y borra sus índices (los nombres salen de la propia migración, `lib/query-indexes.mjs`), para el experimento 4; con `--writes` mide además insertar 10.000 incidencias (se deshace) y el tamaño de cada índice; con `--all`, las 16 formas de C4. Guarda `<N>-<fase>.json` y `.md` en `docs/specs/incidents/014-indices-de-consultas/resultados/`.

### Coste del mapa del técnico (spec `incidents/011`)

```bash
node scripts/volume-data/map-scope-cost.mjs --size 100000
```

Restaura `urbanpulse_ref_<N>`, elige el técnico con menos incidencias visibles en la caja de toda la ciudad y repite lo que hace `findForMap` para él: lee C2 por lotes de `limit + 1` con el cursor del último de cada lote y filtra cada lote con una consulta equivalente a `visibleAmong`, con `limit` 500 y 1.000. Mide cada lectura con `EXPLAIN (ANALYZE, BUFFERS)` (mediana de tres, tras una de calentamiento) y escribe una tabla con los lotes leídos, las filas leídas y los tiempos. Usa una consulta equivalente, no la real de `lifecycle`: la real, con 1.001 ids, se mide con el script siguiente.

### Coste de `visibleAmong` (spec `incidents/011`)

```bash
node scripts/volume-data/visible-among-cost.mjs --size 100000 --raw
node scripts/volume-data/visible-among-cost.mjs --size 100000 --batch 501 --raw   # el lote de limit = 500
```

Restaura `urbanpulse_ref_<N>` como `restore` y mide las dos lecturas de `TechnicianIncidentAccess.visibleAmong` con un lote de 1.001 ids, o de `--batch` ids (de 6 a 1.001): `findActiveIncidentIdsIn` y `departmentIdsOf`. Usa el SQL que genera Hibernate de verdad (`sql/visible-among/`, que `AssignmentQuerySqlCaptureTest` compara con la aplicación) con la lista de ids expandida a 1.001 parámetros. Elige el técnico con más incidencias asignadas y mide dos lotes: uno con todos los ids suyos y otro con solo 5. Cada caso va con plan `custom` y `generic`, con 2 ejecuciones de calentamiento descartadas y 30 medidas con `EXPLAIN (ANALYZE, BUFFERS)`. La salida es una tabla en Markdown con el plan, la mediana y el p95 de ejecución más planificación. La mediana es la media de las dos medidas centrales una vez ordenadas, y el p95, la medida que ocupa la posición `ceil(0,95 × 30)` = 29 (rango más cercano, sin interpolar). Con `--raw`, añade las medidas ordenadas para repetir el cálculo a mano. No incluye los viajes de ida y vuelta.

Si Hibernate genera otro SQL, regenera los ficheros con `./mvnw -Dtest=AssignmentQuerySqlCaptureTest -DupdateSnapshot=true test`. Desde un `git worktree`, `docker compose` calcula otro nombre de proyecto y no ve el contenedor: ejecuta con `COMPOSE_PROJECT_NAME` igual al de tu `docker compose up -d` (el nombre de la carpeta del repositorio).

## Qué datos genera

Usuarios, incidencias, historial de estados, asignaciones, prioridades, avisos, candidatos a duplicado y auditoría: las tablas que leen las consultas que se miden. Las categorías y los departamentos son los de Flyway, y los usuarios del perfil `dev` se conservan para iniciar sesión.

### Cuentas que pueden iniciar sesión

Todas con la contraseña del perfil `dev`, `urbanpulse-dev` (decisión 10 de la spec; las usa el kit de k6, spec `shared/002`, decisión 12):

- los usuarios del perfil `dev` (`ciudadano@urbanpulse.dev`, `operador@urbanpulse.dev`…);
- los 50 primeros ciudadanos generados, de `carga-citizen-0000001@volumen.urbanpulse.invalid` a `carga-citizen-0000050@volumen.urbanpulse.invalid` (todos si en ese tamaño hay menos);
- los 10 operadores generados (`carga-operator-0000001` a `0000010`) y los 30 técnicos generados (`carga-technician-0000001` a `0000030`), con el mismo dominio.

El SQL no lleva ninguna contraseña ni ningún hash: copia el `password_hash` de `ciudadano@urbanpulse.dev`, que ya está en la plantilla. Los demás ciudadanos generados (del 51 en adelante) no pueden iniciar sesión: su `password_hash` no es un hash BCrypt.

### Versión 3 del script

`scriptVersion` pasa a `3` porque cada incidencia tiene ahora su reporte (spec `incidents/018`, ADR-0029): la carga lo crea con el mismo id y lo que aportó el ciudadano, y `verify` lo comprueba (regla 8). Las plantillas de la versión 2 no tienen la tabla `reports` rellena y tienen otra huella: **vuelve a generarlas**.

### Versión 2 del script

`scriptVersion` pasa a `2` por dos cambios en los datos: los técnicos siguen la regla de departamentos de la spec `lifecycle/010` (deuda D-L21, #328) y algunos usuarios generados pueden iniciar sesión (#341). Las plantillas hechas con la versión 1 tienen otra huella y no tienen esas cuentas: **vuelve a generarlas antes de medir** (#229, #195 y #237).

Cada base generada lleva dos tablas propias, que no existen en la de la aplicación:

- `dataset_info`: semilla, tamaño, fecha de referencia, reparto, versión del script, última migración de Flyway, fecha de generación, fecha de verificación (`verified_at`, vacía hasta que `verify` termina sin reglas incumplidas), recuentos de cada tabla y la huella (SHA-256 de lo que entra: todo lo anterior salvo las fechas y los recuentos). Viaja con los datos: cada copia restaurada lleva la suya.
- `volume_incident_districts`: el distrito de cada incidencia (decisión 5 de la spec).

### Reparto

Está en un solo sitio, [`lib/distribution.mjs`](lib/distribution.mjs), y entra en la huella. Las proporciones son exactas: el SQL ordena las incidencias por un sorteo y las reparte por tramos.

| Qué | Reparto |
|---|---|
| Fechas de alta | En los 365 días anteriores a la fecha de referencia: el 75 % de lunes a viernes y el 85 % de 8 a 21 h, en UTC. Cada cambio de estado, después del anterior |
| Estado final | `CLOSED` 55 %, `REJECTED` 10 %, `RESOLVED` 8 %, `REOPENED` 2 %, `IN_PROGRESS` 8 %, `ASSIGNED` 7 %, `VALIDATED` 5 %, `REPORTED` 5 %. Las antiguas tienden a estar cerradas y las recientes, abiertas |
| Rechazos | El 40 % después de validar y el resto desde `REPORTED` |
| Reaperturas | El 4 % de las que llegaron a `RESOLVED`, siempre por el propio ciudadano (sin aviso): las `REOPENED` y algunas cerradas después de volver a trabajarlas |
| Cierres | El 40 %, automáticos por plazo: sin actor, a las 3:00 UTC del primer día con 7 días resueltas y con el motivo de lifecycle. El resto, por un operador |
| Categorías | Limpieza viaria 30 %, Residuos y contenedores 20 %, Calzada y aceras 15 %, Alumbrado público 12 %, Mobiliario urbano 8 %, Parques y jardines 7 %, Agua y alcantarillado 5 %, Señalización y semáforos 3 % |
| Departamento | El de la categoría. Limpieza y residuos se queda con la mitad de las asignaciones activas (peor caso de #229) |
| Distritos | Carretera de Cádiz 20 %, Cruz de Humilladero 14 %, Centro 13 %, Este 12 %, Bailén-Miraflores 10 %, Teatinos-Universidad 9 %, Ciudad Jardín 6 %, Palma-Palmilla 6 %, Puerto de la Torre 5 %, Campanillas 3 %, Churriana 2 %. Coordenadas a menos de 1,5 km del centro del distrito |
| Posición | GPS 70 % (con precisión de 3 a 30 m), mapa 25 %, manual 5 % |
| Prioridad | Al validar: `LOW` 35 %, `MEDIUM` 40 %, `HIGH` 20 %, `URGENT` 5 %, cada una con su fila en `priority_changes` |
| Usuarios | Un ciudadano por cada 10 incidencias (como mínimo 50), 10 operadores y 30 técnicos, más los del perfil `dev`. Los 50 primeros ciudadanos y todo el personal generado inician sesión con `urbanpulse-dev`; los demás, no (su `password_hash` no es un hash BCrypt). Cada técnico generado pertenece a un departamento activo, por turnos (5 por departamento); los del perfil `dev` conservan los suyos. El ciudadano del perfil `dev` reporta 50 incidencias |
| Asignaciones | Una por cada paso a `ASSIGNED`, con el técnico que la acepta, que es siempre de su departamento (`user_departments`), como exige `:start` (spec `lifecycle/010`). Solo termina cuando la sustituye otra, así que las cerradas conservan la suya |
| Avisos | Uno por cambio de estado para quien la reportó, salvo en su propia reapertura. Sin leer, el 20 %, sobre todo los recientes |
| Candidatos a duplicado | El 3 % de las incidencias, contra una de las 30 anteriores: `PENDING` 50 %, `CONFIRMED` 30 %, `REJECTED` 20 % |
| Auditoría | Una fila por cambio de estado y por cambio de prioridad, con su `event_id` único |

### Reglas que comprueba `verify`

1. El último cambio de estado de cada incidencia coincide con su estado actual, y cada transición es válida según el ciclo de vida.
2. Las fechas de cada incidencia van hacia delante (alta, cambios, asignaciones y avisos) y caen en los 12 meses anteriores a la fecha de referencia.
3. Toda incidencia que ha pasado por `ASSIGNED` tiene exactamente una asignación activa, también las cerradas, y las que nunca se asignaron no tienen ninguna. Las que están en `IN_PROGRESS` tienen técnico.
4. El departamento de cada asignación es el de la categoría de la incidencia.
5. Quien reporta es un ciudadano, y cada cambio lo hace el rol de su acción, salvo la reapertura (también el ciudadano que la reportó) y el cierre automático (sin actor).
6. Cada aviso es de quien reportó su incidencia y sale de un cambio de estado hecho por otro.
7. Los recuentos de cada tabla coinciden con los de `dataset_info`.
8. Cada incidencia tiene su reporte, con su mismo id, autor, texto, punto y fecha (spec `incidents/018`).

Las restricciones de la base (claves, únicos, obligatorios y `CHECK`) se cumplen siempre, porque el esquema es el de Flyway. Y `VolumeDataIntegrationTest` arranca la aplicación contra 1.000 incidencias generadas y la usa, también en el CI: si una migración nueva deja el SQL sin cuadrar, falla ese test.

## Cómo está hecho

- `volume.mjs`: las tres órdenes. `lib/args.mjs` lee los parámetros y el entorno; `lib/psql.mjs` ejecuta `psql` con `docker compose exec`; `lib/template.mjs` crea la plantilla y carga los datos; `lib/restore.mjs` restaura.
- `sql/`: `00-dataset-info.sql` crea las tablas propias junto al esquema. Los demás ficheros numerados se ejecutan en orden en una sola sesión de `psql`: `01-session.sql` fija la semilla con `setseed` y la zona UTC, y `20-incidents.sql` hace todos los sorteos con `random()` en una sola pasada por orden de id; el resto sale de esos sorteos con órdenes explícitos. `verify.sql` y `restore.sql` son las otras dos órdenes.
- Tests: `node --test 'scripts/volume-data/**/*.test.mjs'` y `./mvnw -Dtest=VolumeDataIntegrationTest test`.

## Tiempos

Medidos en un portátil con Windows 11 y Docker Desktop (PostgreSQL 16 de `docker compose`), con la semilla y la fecha por defecto. `generate` incluye unos 13 s de arranque del backend para crear el esquema, la carga y `verify`.

| Incidencias | `generate` | de ellos, la carga | `restore` | Tamaño de la base |
|---|---|---|---|---|
| 1.000 | 16,9 s | 3,4 s | 0,4 s | 14 MB |
| 2.000 (demo) | 17,6 s | 3,9 s | 0,4 s | 18 MB |
| 10.000 | 22,6 s | 8,8 s | 0,5 s | 53 MB |
| 100.000 | 93,7 s | 77,5 s | 8,3 s | 444 MB |
| 1.000.000 | 1.211 s (20 min) | 1.168 s | 51,6 s | 4,3 GB |

El millón se genera entero y pasa `verify`. `restore` copia los ficheros de la plantilla, así que tarda lo que tarde el disco en copiar su tamaño: con el millón, casi un minuto.

## Límites

- No genera fotos, comentarios ni contexto urbano, y no mide el filtro por distrito de la bandeja: ninguna consulta que se mide los lee, y el distrito de una incidencia solo está en un JSON interno del contexto urbano (deuda D-23 de `incidents`).
- No genera solicitudes de información, reasignaciones ni cambios de prioridad después de validar: la aplicación los admite y `verify` también.
- Las horas son UTC, no la hora de Málaga.
- Los avisos no piden correo (`email_status` nulo) y nadie tiene preferencias de notificación.
