---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: []                  # herramienta para los experimentos y la demo: no implementa un RF
autor: Jose Javier
fecha: 2026-11-28
---

# 010 · Carga de datos por SQL para los experimentos y la demo

Issue: #194 · V1-16 (deuda D-I3)

## Objetivo

El experimento 4 de la práctica pide repetir "las mismas consultas con diferentes tamaños de base de datos", de 1.000 a 1.000.000 de incidencias, sobre "datos representativos", repitiendo "cada configuración al menos tres veces". Hoy solo existe el generador de la demo, que va por la API: con un millón de incidencias tardaría horas y todas las fechas serían del momento de generarlas (D-I3). Esta spec añade una carga por SQL que genera esos tamaños en minutos, siempre igual con la misma semilla, con fechas repartidas a lo largo de un año, y que se restaura en segundos antes de cada repetición. Con un tamaño de demo, también da a la demo un año de historia (V1-16).

## Alcance

- Incluye:
  - `scripts/volume-data/`: un comando con tres órdenes, `generate`, `restore` y `verify`, su SQL y su README.
  - Las tablas que leen las consultas que se miden: `users`, `incidents`, `status_changes`, `assignments`, `priority_changes`, `notifications`, `duplicate_candidates` y `audit_logs` (esta última, para medir el RQ-5 del DD-003 a través de su traspaso).
  - La tabla `dataset_info`, que identifica cada conjunto de datos.
  - Un test de integración con 1.000 incidencias que se ejecuta en el CI.
  - Un tamaño de demo, para enseñar estadísticas por periodo y el cierre automático.
- Fuera de alcance:
  - Ejecutar las mediciones (#195 y #229).
  - Fotos (`attachments`), comentarios, contexto urbano (`urban_contexts`, `external_observations`) y catálogos urbanos: ninguna consulta que se mide los lee. Las fotos ocuparían gigas sin cambiar lo que se mide. Queda como límite del experimento.
  - El filtro por distrito de la bandeja: hoy se aplica en Java sobre lotes acotados (ADR-0015), así que su coste no depende del tamaño de la base. Ver decisión 5.
  - Cambiar el generador de la demo por la API (`scripts/demo-data/`), que sigue siendo la demo con fotos, contexto y correos.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test o una comprobación automática.

1. Dado un tamaño N y una semilla S, cuando se ejecuta `generate`, entonces se crea la base plantilla `urbanpulse_ref_<N>` con exactamente N incidencias, con su esquema creado por las migraciones de Flyway del proyecto y las fechas dentro de los 12 meses anteriores a la fecha de referencia.
2. Dados el mismo tamaño, la misma semilla, la misma fecha de referencia y la misma versión del script, cuando se genera dos veces, entonces las dos bases tienen la misma huella en `dataset_info` y el mismo resumen (recuentos por estado, categoría, mes y departamento), y una muestra fija de 50 incidencias, elegidas por id, coincide fila a fila en estado, departamento e historial completo.
3. Dada una base generada, cuando se ejecuta `verify`, entonces ninguna comprobación de las reglas del dominio encuentra filas que las incumplan (lista en "Datos"). Si alguna las incumple, `verify` termina con error y dice cuál.
4. Dada una base generada, cuando se arranca la aplicación contra ella, entonces arranca con `ddl-auto: validate`, y una prueba de humo sobre una muestra elegida con la semilla lee el listado, el detalle, el historial, la bandeja y los avisos, y hace una transición válida en varias incidencias sin errores.
5. Dada una plantilla, cuando se ejecuta `restore N`, entonces solo se copia si está verificada (si no, `restore` termina con error sin tocar la base de trabajo), solo se reemplaza la base de trabajo configurada (nunca la plantilla ni ninguna otra base), la base de trabajo queda con la misma huella y los mismos recuentos que la plantilla, la plantilla no cambia y se informa del tiempo que ha tardado. La base de la restauración anterior no se borra hasta la siguiente. Se comprueba con PostgreSQL: restaurar, cambiar una incidencia en la copia y volver a restaurar deja la copia como al principio y la plantilla intacta.
6. Dada una base generada, cuando se consulta `dataset_info`, entonces contiene la semilla, el tamaño, la fecha de referencia, los parámetros del reparto, la versión del script, la última migración de Flyway, la fecha de generación, la fecha de verificación (vacía hasta que `verify` termina sin reglas incumplidas), los recuentos de cada tabla y la huella (SHA-256 de todo lo anterior salvo las fechas de generación y de verificación y los recuentos).
7. Dada una base generada, cuando se arranca la aplicación, entonces `event_publication` está vacía, y no se reenvía ningún evento.
8. Dado el reparto de la decisión 4, cuando se genera con 10.000 incidencias, entonces cada proporción queda a menos de 2 puntos de la escrita en el README, y un departamento concentra al menos el 40 % de las asignaciones activas (las que devuelve `incidentIdsAssignedTo`, cerradas incluidas).
9. Dado el tamaño de demo, cuando se genera, entonces hay incidencias resueltas hace más del plazo de cierre automático y estadísticas en cada uno de los 12 meses.
10. Dado el CI, cuando se ejecuta `./mvnw -B verify`, entonces un test de integración genera 1.000 incidencias sobre PostgreSQL 16 con Testcontainers y pasa los criterios 3, 4 y 7. Si una migración nueva deja el SQL sin cuadrar, ese test falla.
11. Dado el comando, cuando se configura, entonces la conexión, el tamaño, la semilla y la fecha de referencia van en variables de entorno o parámetros, documentados en el README, y ninguna contraseña ni ningún hash está en el repositorio. Los 50 primeros ciudadanos generados por número (todos si hay menos) y todos los operadores y técnicos generados inician sesión con la contraseña del perfil `dev`, cuyo hash se copia de `ciudadano@urbanpulse.dev`; el ciudadano 51 y los siguientes no pueden iniciar sesión. El ciudadano del perfil `dev` tiene una parte de las incidencias para enseñar "mis incidencias" en la demo.

## Contrato (ADR-0008)

No cambia la API. El "contrato" de la herramienta es su línea de órdenes:

| Orden | Qué hace |
|---|---|
| `generate --size <N> [--seed <S>] [--reference-date <AAAA-MM-DD>]` | Crea `urbanpulse_ref_<N>`, aplica las migraciones, carga los datos, rellena `dataset_info` y ejecuta `verify` y, si se cumplen todas las reglas, la marca como verificada |
| `restore <N>` | Copia la plantilla en la base de trabajo y dice cuánto ha tardado |
| `verify [<base>]` | Comprobaciones de las reglas del dominio (capa 2) |

La lectura de `dataset_info` es la forma en que el kit de k6 identifica los datos de cada repetición.

## Decisiones de diseño

1. **SQL de PostgreSQL con semilla fija** (`setseed` y `generate_series`), y no el generador de la demo por la API. Con la API, un millón de incidencias serían horas y las fechas no se pueden poner en el pasado (D-I3). El SQL no pasa por las reglas de la aplicación, así que se comprueba en tres capas:
   - **Capa 1:** el esquema es el de Flyway, así que las claves ajenas, los valores únicos, los obligatorios y los `CHECK` se cumplen siempre.
   - **Capa 2:** consultas que comprueban las reglas del dominio que no están en la base (criterio 3).
   - **Capa 3:** la propia aplicación arranca contra los datos y los usa, también en el CI (criterios 4 y 10).
2. **Base plantilla de PostgreSQL para restaurar** (`CREATE DATABASE … TEMPLATE …`). Cada repetición tiene que empezar desde los mismos datos, y la copia de una plantilla tarda segundos incluso con un millón de incidencias. Un `pg_dump` y `pg_restore` volvería a insertar las filas y a construir los índices en cada repetición. Entre máquinas, la reproducibilidad la da la semilla, no un fichero. La base usada no se borra hasta la siguiente restauración, para poder inspeccionarla si una repetición sale rara.
3. **Solo las tablas que leen las consultas que se miden**, coherentes entre sí. "Representativo" quiere decir que cada consulta trabaja con el volumen real de todas las tablas que lee. Las categorías y los departamentos son los que crea Flyway, y los usuarios del perfil `dev` se conservan para que el kit pueda iniciar sesión.
4. **Reparto realista y documentado**, y no uniforme. Que un índice sirva depende de cuántas filas descarta un filtro, así que el reparto tiene que parecerse al real. Las proporciones están en "Datos" y en el README.
5. **El distrito va en la tabla de la propia carga, y no en el contexto urbano.** El distrito de una incidencia está dentro de un JSON interno del contexto urbano (`urban_contexts.snapshot_json`). Imitar ese formato ataría la carga a los datos internos de otro módulo. Cada incidencia generada lleva su distrito en `volume_incident_districts`, y sus coordenadas salen alrededor del centro de ese distrito, a partir de una lista de puntos que va en el script. Si el equipo aprueba guardar el distrito como un campo por el que se puede filtrar (propuesta para el experimento 4, en #195), la carga lo rellena con esa misma tabla.
6. **`dataset_info` dentro de la propia base.** La etiqueta viaja con los datos: cada copia restaurada lleva la suya, así que no se puede medir una base y apuntar la etiqueta de otra. La huella se calcula sobre lo que entra (semilla, tamaño, fecha, reparto y versiones), porque con lo mismo sale lo mismo (criterio 2). Calcularla sobre un millón de filas no aporta más.
7. **Una fecha de referencia fija**, y no "hoy". Si las fechas dependieran del día de la ejecución, dos generaciones de días distintos darían datos distintos.
8. **El esquema lo crea la propia aplicación.** `generate` arranca el backend contra la base plantilla con el perfil `dev`, espera a que responda y lo para. Así se aplican las mismas migraciones y se crean los mismos usuarios de ejemplo que en la aplicación, sin otra herramienta.
9. **Comando en Node, como el generador de la demo**, que ya usa el proyecto. Ejecuta el SQL con `psql` dentro del contenedor de PostgreSQL de `docker compose`, así que no hace falta instalar nada ni añadir dependencias.
10. **Solo algunos usuarios generados pueden iniciar sesión, con la contraseña del perfil `dev`.** `password_hash` es obligatorio: los usuarios generados se crean con un valor que no corresponde a ninguna contraseña. Después, los 50 primeros ciudadanos generados por número (todos si hay menos) y todo el personal generado (10 operadores y 30 técnicos) reciben el hash de `ciudadano@urbanpulse.dev`, que el SQL copia de la plantilla, así que entran con `urbanpulse-dev`. El kit de k6 necesita varias cuentas, una por usuario virtual, cada una con sus incidencias (spec `shared/002`, decisión 12; #237). No entra ningún secreto nuevo: la contraseña es la del perfil `dev`, que ya es pública, y no hay ninguna contraseña ni ningún hash en el SQL ni en el repositorio. Los demás usuarios generados siguen sin poder iniciar sesión. El ciudadano del perfil `dev` recibe 50 de las incidencias para enseñar "mis incidencias" con historia. *(Cambiado en la versión 2 del script, issue #341; antes no entraba ningún usuario generado.)*
11. **Una sola herramienta para los experimentos y la demo (V1-16).** Lo que pide la D-I3 (historia de un año, estadísticas por periodo y que actúe el cierre automático) es lo que genera esta carga. Hacerlo en el generador de la demo obligaría a reescribir fechas con SQL después, y `audit_logs` no admite `UPDATE`.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.
- `event_publication` queda vacía al terminar (criterio 7), para que la aplicación no reenvíe eventos antiguos al arrancar.

## Datos (ADR-0005)

No hay migraciones nuevas: la carga escribe sobre el esquema de Flyway. Solo crea dos tablas propias en la base generada, nunca en la de la aplicación: `dataset_info` y `volume_incident_districts`.

**Reparto** (con N incidencias y fecha de referencia R):

| Qué | Reparto |
|---|---|
| Fechas de alta | En los 12 meses anteriores a R, más de lunes a viernes (75 %) y de 8 a 21 h (85 %). Cada cambio de estado, después del anterior |
| Estado final | `CLOSED` 55 %, `REJECTED` 10 %, `RESOLVED` 8 %, `IN_PROGRESS` 8 %, `ASSIGNED` 7 %, `VALIDATED` 5 %, `REPORTED` 5 %, `REOPENED` 2 %. Las antiguas tienen más probabilidad de estar cerradas y las recientes, de estar abiertas. En el historial, el 4 % de las resueltas las reabre el propio ciudadano, y el 40 % de los cierres son automáticos por plazo, con el actor nulo |
| Categorías | Las de Flyway, con pesos desiguales: la más frecuente, el 30 %, y la menos, el 3 % |
| Departamento | El de la categoría (`categories.department_id`). Los pesos de las categorías hacen que un departamento concentre al menos el 40 % de las asignaciones activas, cerradas incluidas (peor caso de #229) |
| Distritos y coordenadas | 11 distritos de Málaga con peso según su tamaño, y coordenadas a menos de 1,5 km del centro del distrito |
| Prioridad | Solo desde `VALIDATED`: `LOW` 35 %, `MEDIUM` 40 %, `HIGH` 20 %, `URGENT` 5 %, cada una con su fila en `priority_changes` |
| Usuarios | Un ciudadano por cada 10 incidencias (como mínimo 50), 10 operadores y 30 técnicos, más los del perfil `dev`. Los 50 primeros ciudadanos generados y todo el personal generado inician sesión con la contraseña del perfil `dev` (decisión 10); los demás, no. El ciudadano del perfil `dev` es quien reporta 50 incidencias |
| Avisos | Uno por cambio de estado para quien la reportó, salvo en las reaperturas que hace él mismo. Sin leer, el 20 %, sobre todo los recientes |
| Candidatos a duplicado | El 3 % de las incidencias: `PENDING`, `CONFIRMED` o `REJECTED` |
| `audit_logs` | Una fila por cambio de estado y por cambio de prioridad, con su `event_id` único |
| Tamaños | 1.000, 10.000, 100.000 y 1.000.000, y 2.000 para la demo. El millón se intenta; si la máquina no puede, se documenta hasta dónde se llegó |

**Reglas que comprueba `verify` (capa 2)**:

1. El último cambio de estado de cada incidencia coincide con su estado actual, y todas sus transiciones son válidas según el ciclo de vida.
2. Las fechas de cada incidencia van hacia delante (alta, cambios, asignaciones y avisos) y caen en los 12 meses anteriores a R.
3. Toda incidencia que ha pasado por `ASSIGNED` tiene exactamente una asignación activa (sin `ended_at`), también las cerradas: en lifecycle una asignación solo termina cuando se sustituye al reasignar (spec `lifecycle/002`). Las que nunca se asignaron no tienen ninguna. Las que están en `IN_PROGRESS` tienen técnico.
4. El departamento de cada asignación es el de la categoría de la incidencia.
5. Quien reporta es un ciudadano. Cada cambio de estado lo hace el personal con el rol adecuado, salvo dos casos: la reapertura, que la hace el propio ciudadano que la reportó, y el cierre automático por plazo, que tiene el actor nulo ("Sistema").
6. Cada aviso es de quien reportó su incidencia y sale de un cambio de estado hecho por otro: la reapertura por el propio ciudadano no genera aviso.
7. Los recuentos de cada tabla coinciden con los de `dataset_info`.

## Impacto en otros módulos

No cambia el código de ningún módulo. La carga escribe, solo en las bases generadas, en tablas de `identity` (`users`, `audit_logs`), `incidents`, `lifecycle` y `search`, siempre en las columnas que definen sus migraciones. No escribe en el formato interno de ningún módulo.

- **`identity` (Nacho):** se actualiza su deuda D-I3, que se resuelve con esta carga (tamaño de demo).
- **Kit de k6 (DD-007):** usa `restore` antes de cada repetición y lee `dataset_info` para su `meta.json`.
- **DD-003:** el RQ-5 se mide llenando la base de la auditoría con su traspaso sobre esta carga.

## Supuestos

1. `[CONFIRMADO]` Flyway crea las categorías y los departamentos (`V202610271000__identity_create_categories.sql` y `V202610281000__identity_create_departments.sql`).
2. `[CONFIRMADO]` `audit_logs` admite `INSERT` y rechaza `UPDATE` y `DELETE` (`V202610282100__identity_create_audit_logs.sql`).
3. `[CONFIRMADO]` El distrito de una incidencia solo está dentro de `urban_contexts.snapshot_json` (`V202610271610__urbancontext_create_contexts.sql`).
4. `[INFERIDO]` El perfil `dev` crea los usuarios de ejemplo al arrancar. Se comprueba en el paso 2 del plan.
5. `[INFERIDO]` Una máquina de clase genera 100.000 incidencias en pocos minutos. El millón se mide y se documenta.

## Deuda técnica

| ID | Cambio |
|---|---|
| D-I3 (identity) | Pasa a resuelta: la historia de un año la da la carga por SQL con el tamaño de demo |

Se registra en `docs/specs/incidents/deuda-tecnica.md`:

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen (spec) | Estado |
|---|---|---|---|---|---|---|---|
| D-23 | La carga no genera fotos, comentarios ni contexto urbano, y no mide el filtro por distrito | Ninguna consulta que se mide los lee, y el distrito solo está en un JSON interno del contexto urbano | El experimento 4 no dice nada del filtro por distrito ni de las fotos | Se apruebe guardar el distrito como un campo por el que filtrar (#195) | Rellenar ese campo desde `volume_incident_districts` | incidents/010 | Abierta |

## Preguntas abiertas

Ninguna.
