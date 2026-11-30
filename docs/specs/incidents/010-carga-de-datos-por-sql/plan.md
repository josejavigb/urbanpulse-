# Plan · 010 · Carga de datos por SQL para los experimentos y la demo

Spec: [spec.md](spec.md)

## Pasos

### 1. Comando y configuración

- Ficheros: `scripts/volume-data/volume.mjs` (órdenes `generate`, `restore` y `verify`), `scripts/volume-data/lib/args.mjs` (parámetros y variables de entorno, con sus valores por defecto), `scripts/volume-data/lib/psql.mjs` (ejecuta SQL con `psql` dentro del contenedor de `docker compose`).
- Test que lo demuestra: `scripts/volume-data/lib/args.test.mjs`: tamaños y fechas válidos e inválidos, valores por defecto, y que ninguna contraseña tiene valor por defecto en el código.
- Verificar: `node --test 'scripts/volume-data/**/*.test.mjs'`
- [x] Hecho

### 2. Base plantilla con el esquema de la aplicación

- Ficheros: `scripts/volume-data/lib/template.mjs` (crea `urbanpulse_ref_<N>`, arranca el backend contra ella con el perfil `dev` hasta que responde y lo para), `scripts/volume-data/sql/00-dataset-info.sql` (tablas `dataset_info` y `volume_incident_districts`).
- Test que lo demuestra: `template.test.mjs`, con `psql` y el arranque simulados: crea la base con el nombre correcto, espera a que responda y para el proceso aunque falle. A mano: la plantilla tiene la última migración de Flyway y los usuarios del perfil `dev`.
- Verificar: `node --test 'scripts/volume-data/**/*.test.mjs'` y `node scripts/volume-data/volume.mjs generate --size 1000` (solo hasta la creación del esquema)
- [x] Hecho

### 3. Generación de los datos

- Ficheros: `scripts/volume-data/sql/10-users.sql`, `20-incidents.sql`, `30-history.sql` (`status_changes`, `assignments`, `priority_changes`), `40-notifications.sql`, `50-duplicates.sql`, `60-audit-logs.sql`, `90-dataset-info.sql` (recuentos y huella) y `scripts/volume-data/lib/distribution.mjs` (proporciones, pesos y centros de los distritos, en un solo sitio).
- Test que lo demuestra: `VolumeDataIntegrationTest` (Testcontainers, `postgres:16`, esquema de Flyway): con 1.000 incidencias y la misma semilla, dos generaciones dan la misma huella y el mismo resumen, y una muestra fija de 50 incidencias por id coincide en estado, departamento e historial; `event_publication` queda vacía; ningún usuario generado puede iniciar sesión y el ciudadano del perfil `dev` reporta 50 incidencias; hay reaperturas hechas por el propio ciudadano, sin aviso, y cierres automáticos con el actor nulo; y con 10.000, las proporciones quedan a menos de 2 puntos y un departamento concentra al menos el 40 % de las asignaciones activas.
- Verificar: `./mvnw -Dtest=VolumeDataIntegrationTest test`
- [x] Hecho

### 4. Comprobaciones de las reglas del dominio (capa 2)

- Ficheros: `scripts/volume-data/sql/verify.sql` (una consulta por regla de la spec, que devuelve las filas que la incumplen).
- Test que lo demuestra: `VolumeDataIntegrationTest`: con los datos generados, ninguna regla devuelve filas; y estropeando a propósito una fila de cada regla en una copia, `verify` la detecta y dice cuál.
- Verificar: `./mvnw -Dtest=VolumeDataIntegrationTest test`
- [x] Hecho

### 5. La aplicación usa los datos (capa 3)

- Ficheros: `VolumeDataIntegrationTest` (arranca el contexto contra la base generada con `ddl-auto: validate` y hace la prueba de humo con `MockMvc`).
- Test que lo demuestra: sobre una muestra elegida con la semilla, leer el listado, el detalle, el historial, la bandeja y los avisos, y hacer una transición válida en varias incidencias, todo sin errores.
- Verificar: `./mvnw -Dtest=VolumeDataIntegrationTest test`
- [x] Hecho

### 6. Restaurar

- Ficheros: `scripts/volume-data/lib/restore.mjs`, `scripts/volume-data/lib/verify.mjs`.
- Test que lo demuestra: `restore.test.mjs`, con `psql` simulado: borra la base de la restauración anterior solo al empezar la nueva, copia desde la plantilla y mide el tiempo. A mano: después de `restore 1000`, la base de trabajo tiene la misma huella y los mismos recuentos que la plantilla, y la plantilla no cambia. En `VolumeDataIntegrationTest`, con PostgreSQL: restaurar, cambiar una incidencia en la copia y volver a restaurar deja la copia como al principio y la plantilla intacta; y `restore` se niega a reemplazar la plantilla o cualquier base distinta de la de trabajo configurada. Regresiones: `restore.test.mjs` comprueba que `restore` con una plantilla sin verificar (`verified_at` vacío) para sin ejecutar la copia, y `verify.test.mjs` (final de `generate`, en `lib/verify.mjs`) que con una regla incumplida no se marca `verified_at` y `generate` termina con 1, y que con todas las reglas en 0 filas se marca.
- Verificar: `node --test 'scripts/volume-data/**/*.test.mjs'` y `node scripts/volume-data/volume.mjs restore 1000`
- [x] Hecho

### 7. Tamaños y documentación

- Ficheros: `scripts/volume-data/README.md` (uso, parámetros, variables de entorno, reparto, reglas, tiempos de cada tamaño y límites), `docs/specs/incidents/deuda-tecnica.md` (D-23), `docs/specs/identity/deuda-tecnica.md` (D-I3 resuelta), `AGENTS.md` ("Comandos": la orden de la carga), `CHANGELOG.md` (Added), esta spec a `estado: implementada`.
- Test que lo demuestra: a mano, generar 1.000, 2.000 (demo), 10.000 y 100.000, y apuntar en el README cuánto tarda cada uno en `generate` y en `restore`. El tamaño de demo tiene resueltas de hace más de 7 días y datos en los 12 meses. El millón se intenta y se apunta el resultado.
- Verificar: revisión del README y del diff.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde (2026-11-28): `Tests run: 1478, Failures: 0, Errors: 0, Skipped: 0` · `BUILD SUCCESS` (3:32 min), después de los arreglos de la revisión. `VolumeDataIntegrationTest`: `Tests run: 30, Failures: 0, Errors: 0, Skipped: 0`
- [x] `node --test 'scripts/volume-data/**/*.test.mjs'` en verde: `tests 63 · suites 8 · pass 63 · fail 0`
- [x] Cada criterio de aceptación tiene su test o comprobación:
  - Criterio 1 → `VolumeDataIntegrationTest` y generación a mano
  - Criterio 2 → `VolumeDataIntegrationTest` (dos generaciones y muestra por id)
  - Criterio 3 → `VolumeDataIntegrationTest` (reglas sin filas y reglas estropeadas)
  - Criterio 4 → `VolumeDataIntegrationTest` (arranque y prueba de humo)
  - Criterio 5 → `restore.test.mjs` y `VolumeDataIntegrationTest` (restaurar, cambiar y volver a restaurar)
  - Criterio 6 → `VolumeDataIntegrationTest` (contenido de `dataset_info`)
  - Criterio 7 → `VolumeDataIntegrationTest` (`event_publication` vacía)
  - Criterio 8 → `VolumeDataIntegrationTest` (proporciones con 10.000)
  - Criterio 9 → `VolumeDataIntegrationTest` (tamaño de demo) y generación a mano del tamaño de demo
  - Criterio 10 → `VolumeDataIntegrationTest` en el CI
  - Criterio 11 → `args.test.mjs`, `VolumeDataIntegrationTest` (usuarios sin inicio de sesión) y README
- [x] Sin cambios en `docs/api/openapi.json`, `workspace.dsl` ni ADR

## ¿Qué haría fallar esto?

- Una migración nueva cambia una tabla que la carga llena → falla `VolumeDataIntegrationTest` en el CI de esa PR.
- Un dato que la aplicación no entiende → falla la prueba de humo del paso 5.
- Una regla del dominio que el SQL no respeta → la detecta `verify` (paso 4).
- Dos generaciones distintas con la misma semilla, por ejemplo por un orden no fijado en una consulta → falla la comparación de huella y resumen del paso 3.
- La copia de la plantilla falla porque alguien sigue conectado → `restore` para el backend antes y lo dice si no puede.

## Riesgos y notas

- Escribe en tablas de `identity`, `incidents`, `lifecycle` y `search`, solo en las bases generadas y sin tocar su código: declarado en la spec para que lo vea su dueño. Revisa Fernando.
- `audit_logs` solo admite `INSERT`: la carga inserta y nunca actualiza.
- PR con `Closes #194`.
