# Plan · identity/010 · Datos sintéticos para la demo

Spec: [spec.md](spec.md) · Issue: #135 (`Closes #135`) · Rama: `feature/demo-data`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el backend y los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

Ficheros nuevos en `scripts/demo-data/`, todos ES modules (`.mjs`) para Node 22, sin dependencias:

| Fichero | Qué hace |
|---|---|
| `generate.mjs` | Punto de entrada: parámetros, comprobación del backend, entrada del personal, registro de ciudadanos, plan, ejecución y resumen |
| `lib/args.mjs` | Lee y valida los parámetros (`--help`, `--base-url`, `--incidents`, `--citizens`, `--seed`, `--concurrency`) |
| `lib/random.mjs` | Generador aleatorio con semilla (mulberry32): `next`, `int`, `pick` y `weighted` |
| `lib/places.mjs` | Centros de los distritos de Málaga, un punto con dispersión alrededor de uno y el recuadro de la ciudad |
| `lib/texts.mjs` | Nombres de personas y títulos, descripciones, motivos y comentarios según la categoría |
| `lib/plan.mjs` | El plan de cada incidencia: categoría, posición, textos, estado final y la lista de pasos con su rol. Sin red |
| `lib/png.mjs` | Una imagen PNG válida y pequeña, generada en memoria, para las fotos |
| `lib/api.mjs` | Cliente HTTP: JSON con token, multipart y el `code` del ProblemDetail en los errores |
| `lib/runner.mjs` | Ejecuta los planes con concurrencia limitada y cuenta los resultados y los errores |
| `README.md` | Cómo lanzarlo, qué crea y sus límites |

Los tests, junto a cada módulo: `*.test.mjs`, con `node:test` y `node:assert`.

### 0. Línea base

- Ejecutar la suite y comprobar la versión de Node.
- Verificar: `node --version` (22.x) y `./mvnw -B verify`.
- [x] Hecho: Node v22.22.0; 1323 tests, 0 fallos, BUILD SUCCESS.

### 1. Más personal en el seed de `dev`

- Ficheros:
  - `src/main/resources/db/seed/afterMigrate.sql`: `operador2@` a `operador4@urbanpulse.dev` (`OPERATOR`) y `tecnico2@` a `tecnico9@urbanpulse.dev` (`TECHNICIAN`). Llevan el mismo hash de `urbanpulse-dev`, nombres propios de ejemplo y `on conflict (email) do nothing`.
  - `src/test/java/.../identity/DevSeedIntegrationTest.java`: las 11 filas nuevas en el `@CsvSource` del test parametrizado, que comprueba el rol y que pueden entrar.
- Test que lo demuestra: criterio 7, con `DevSeedIntegrationTest`. Su test de regresión sigue comprobando que el seed no deja nada en el historial de Flyway.
- Verificar: `./mvnw -Dtest=DevSeedIntegrationTest test` y después `./mvnw -B verify`.
- [x] Hecho: `DevSeedIntegrationTest` pasa 16 de 16; `verify` da 1334 tests, 0 fallos, BUILD SUCCESS.

### 2. Lógica pura: parámetros, azar, lugares, textos y plan

- Ficheros: `lib/args.mjs`, `lib/random.mjs`, `lib/places.mjs`, `lib/texts.mjs` y `lib/plan.mjs`.
- Cómo se construye el plan: `buildPlan({ incidents, citizens, seed, categories })` devuelve un plan por incidencia.
  - **Estado final:** sale del reparto de la spec.
  - **Pasos, según el estado final:**
    - `REJECTED`: se rechaza desde `REPORTED` o desde `VALIDATED`;
    - `REPORTED`: un tercio con `:request-info` y la respuesta del ciudadano;
    - a partir de `VALIDATED`: prioridad en un 70 %;
    - asignación al departamento de la categoría;
    - el técnico que empieza es el mismo que resuelve;
    - `CLOSED` y `REOPENED` pasan por `RESOLVED`;
    - comentarios del personal en un 25 % de las que ya están en curso o después.
  - **Foto** en un 30 %.
  - **Casi repetidas:** un 5 % copian la categoría de otra incidencia anterior, a menos de 30 m y con un título parecido.
  - **Dueño:** cada incidencia tiene un ciudadano, y unos pocos ciudadanos tienen muchas.
- Test que lo demuestra:
  - `plan.test.mjs`:
    - criterio 2: la misma semilla da el mismo plan, y otra semilla da otro; el reparto por estado final queda a ±2 puntos con 2.000 incidencias;
    - criterio 3: cada paso tiene el rol correcto; `:request-info` solo en `REPORTED`; `:resolve` lo hace el técnico de `:start`; `:reopen` y `:close` solo después de `:resolve`;
    - criterio 5: la categoría está entre las activas, se asigna a su departamento y las casi repetidas quedan a menos de 30 m de su original.
  - `places.test.mjs` (criterio 4): todos los puntos de un plan grande caen dentro del recuadro de Málaga; `accuracyMeters` solo va con `GPS`.
  - `args.test.mjs` (criterio 8): los valores por defecto, `--help`, y los errores (parámetro desconocido, número no válido o negativo) con código 2.
- Verificar: `node --test 'scripts/demo-data/**/*.test.mjs'`.
- [x] Hecho: 3 ficheros de test y 16 tests en verde (`plan`, `places` y `args`).

### 3. Cliente de la API, ejecución y punto de entrada

- Ficheros: `lib/png.mjs`, `lib/api.mjs`, `lib/runner.mjs` y `generate.mjs`.
  - **`api.mjs`:**
    - `login`, y `registerOrLogin`, que entra si el registro responde `409 EMAIL_ALREADY_REGISTERED`;
    - `post` y `put` con JSON;
    - `upload`, la foto en multipart con el campo `file`;
    - los errores llevan `status` y `code`.
  - **`runner.mjs`:** recorre los planes con N trabajos a la vez. Cada incidencia ejecuta sus pasos en orden con el token de su rol. Un error se cuenta por `code` y deja de lado el resto de esa incidencia.
  - **`generate.mjs`:**
    1. Comprueba que el backend responde (`GET /api/v1/categories`). Si no, termina con código 1.
    2. El personal entra.
    3. Registra a los ciudadanos (o entran) y un 3 % activa el correo.
    4. Construye el plan, lo ejecuta y muestra el progreso.
    5. Imprime el resumen por estado y los errores por `code`, y sale con 0 o con 1.
- Test que lo demuestra:
  - `png.test.mjs`: la firma y los bloques `IHDR`, `IDAT` e `IEND` de un PNG válido.
  - `api.test.mjs`, con un servidor `node:http` local que hace de API:
    - la cabecera `Authorization`;
    - el `code` de un ProblemDetail;
    - `registerOrLogin` con 409 (criterio 6);
    - el multipart con el campo `file`.
  - `runner.test.mjs`, con un cliente falso:
    - los pasos de una incidencia van en orden;
    - un error se cuenta y no para las demás;
    - nunca hay más de N a la vez (criterio 3).
  - `generate.test.mjs`: sin backend (un puerto cerrado) termina con código 1 sin crear nada (criterio 9).
- Verificar: `node --test 'scripts/demo-data/**/*.test.mjs'`.
- [x] Hecho: 7 ficheros de test y 29 tests en verde.

### 4. CI

- Ficheros: `.github/workflows/ci.yml`, job `frontend`: un paso `node --test '../scripts/demo-data/**/*.test.mjs'` después de `npm test`, con Node 22.
- Test que lo demuestra: criterio 10. Se valida el YAML y se ejecuta en local el mismo comando desde `frontend/`.
- Verificar: `python3 -c "import yaml; yaml.safe_load(open('.github/workflows/ci.yml'))"` y `cd frontend && node --test '../scripts/demo-data/**/*.test.mjs'`.
- [x] Hecho: el YAML es válido, y el mismo comando desde `frontend/` da 29 tests en verde.

### 5. Prueba real contra el backend

- Base de datos nueva (`docker compose down -v`, `docker compose up -d`) y backend con `dev`.
- Ejecuciones:
  1. `node scripts/demo-data/generate.mjs` con los valores por defecto (criterio 1). Se apuntan el resumen, el tiempo y los errores (0).
  2. Comprobación con la API de que el número de incidencias en cada estado coincide con el resumen, mirando una muestra por estado como operador.
  3. Otra vez con `--incidents 50 --citizens 20` sobre la misma base de datos: los ciudadanos que ya existen entran, y termina con código 0 (criterio 6).
  4. `--help` y un parámetro no válido (criterio 8).
- Con capturas de la aplicación (mis incidencias y perfil) en el scratchpad, si las pantallas ya están en `develop`.
- [x] Hecho (2026-10-31, base de datos nueva, backend con `dev`):
  1. **Valores por defecto:** 2.000 de 2.000 incidencias en 59 s, sin errores y con código 0. El reparto es exacto: 300 `REPORTED`, 200 `VALIDATED`, 160 `REJECTED`, 300 `ASSIGNED`, 300 `IN_PROGRESS`, 300 `RESOLVED`, 340 `CLOSED` y 100 `REOPENED`; 564 llevan foto.
  2. **En la base de datos:**
     - los mismos números por estado;
     - 301 ciudadanos y 4 operadores, 9 técnicos y 1 administrador;
     - 564 adjuntos, 350 comentarios, 5.428 cambios de estado, 1.340 asignaciones y 1.113 cambios de prioridad;
     - 5.465 avisos, 119 de ellos enviados por correo a Mailpit (`SENT`);
     - 6.541 entradas de auditoría y 2.000 contextos urbanos;
     - 0 eventos pendientes.

     Una muestra por estado, consultada como operador con la API, coincide con la base de datos y tiene un historial coherente.
  3. **Otra vez, con `--incidents 50 --citizens 20 --seed 7`:** los 20 ciudadanos ya existían, así que entran (siguen siendo 301); 50 de 50 incidencias sin errores.
  4. **Parámetros:** `--help` termina con 0; `--incidentes` termina con 2 y dice "Parámetro desconocido: --incidentes"; sin backend (`--base-url http://localhost:1`) termina con 1 y lo dice.

### 6. Documentación

- Ficheros:
  - `scripts/demo-data/README.md`: requisitos, uso, parámetros, qué crea, contraseñas, cuánto tarda y límites (las fechas, y que no borra nada).
  - `docs/development.md`, si ya está en `develop` (PR del issue #132): un apartado "Datos sintéticos" que remite al README del script, y los usuarios nuevos en su tabla. Si todavía no está, va en la PR del lunes del issue #132.
  - `docs/specs/identity/deuda-tecnica.md`: D-I3, todas las fechas de los datos sintéticos son del momento de generarlos.
  - `AGENTS.md`, "Comandos": `node scripts/demo-data/generate.mjs` para los datos de demo.
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`.
  - La spec pasa a `estado: implementada`.
- Verificar: los enlaces de los ficheros cambiados, `node --test 'scripts/demo-data/**/*.test.mjs'` y `./mvnw -B verify`.
- [x] Hecho: README del script, D-I3, AGENTS.md ("Comandos"), CHANGELOG y spec implementada. Sin enlaces rotos; 30 tests del script y `verify` (1334 tests) en verde. `docs/development.md` todavía no está en `develop`, así que su apartado va en la PR del lunes del issue #132.

### 7. Revisión y PR

- Lanzar el subagente `spec-verifier` con la spec y, después, `/code-review` sobre el diff respecto a `develop`.
- Preparar el texto del PR con `Closes #135`, el resumen de la ejecución real y unas notas breves para el equipo: cómo generar los datos el martes.

  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `node --test 'scripts/demo-data/**/*.test.mjs'`: `tests 38, pass 38, fail 0`. `./mvnw -B verify`: `Tests run: 1334, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-31). Ejecución final sobre una base de datos nueva: 2.000 de 2.000 incidencias en 58 s, sin errores y con 0 eventos pendientes
- [x] Cada criterio de aceptación tiene su test o su evidencia (comprobado por `spec-verifier`):
  - Criterios 1 y 6 → la ejecución real del paso 5
  - Criterio 2 → `plan.test.mjs`
  - Criterio 3 → `plan.test.mjs` y `runner.test.mjs`, más 0 errores en la ejecución real
  - Criterio 4 → `places.test.mjs`
  - Criterio 5 → `plan.test.mjs`
  - Criterio 7 → `DevSeedIntegrationTest`
  - Criterio 8 → `args.test.mjs`
  - Criterio 9 → `generate.test.mjs`
  - Criterio 10 → CI
- [x] `docs/api/openapi.json`: no cambia.
- [x] `workspace.dsl` y ADR: no cambian.

## ¿Qué haría fallar esto?

- **Una regla del ciclo de vida que el plan no conoce**, por ejemplo una PR de P3 que cambie quién puede reabrir: la ejecución real daría errores con su `code`. El script los cuenta y los enseña, y se ajusta `plan.mjs`.
- **Las PR del fin de semana cambian los endpoints o los campos que usa el script:** la prueba real se repite el lunes por la noche, después de congelar.
- **El backend local va lento con 8 a la vez** (BCrypt en cada registro, listeners asíncronos): `--concurrency` lo baja, y el resumen dice cuánto ha tardado.
- **Una posición en el mar o fuera del término municipal:** los centros de distrito y la dispersión están acotados, y `places.test.mjs` comprueba el recuadro de la ciudad.

## Riesgos y notas

- **El script se ejecuta el martes sobre la base de datos de la demo.** Con los valores por defecto tarda unos minutos, así que hay que lanzarlo antes del pitch, no durante.
- **Ejecutarlo dos veces duplica las incidencias.** Para empezar de cero: `docker compose down -v`.
- **Cambios durante el build:** `node --test` en Node 22 no acepta una carpeta, solo patrones. El comando es `node --test 'scripts/demo-data/**/*.test.mjs'`, y así queda en la spec y el plan.
- **Los mensajes de `parseArgs` vienen en inglés:** el parámetro desconocido y el valor que falta se dicen en español (test nuevo en `args.test.mjs`).
- **Tras `spec-verifier`:**
  - test de los textos (`texts.test.mjs`): cada una de las 8 categorías reales tiene su tema, y la casi repetida se parece a su original;
  - los errores al registrar ciudadanos se informan con su paso y su `code`;
  - la cabecera del seed menciona al personal de la demo;
  - la tabla de usuarios de `dev` y el apartado de `docs/development.md` van en la PR del issue #132, que reorganiza esos documentos.
- **Tras `/code-review`:**
  - las casi repetidas se crean después de todas las originales, para que P4 las detecte siempre;
  - un error inesperado o una lista de categorías vacía termina con un mensaje y código 1, sin traza;
  - `--base-url` se valida con `URL` (sin espacios, consulta ni fragmento);
  - un valor suelto sin su parámetro tiene su mensaje en español;
  - un solo pool de concurrencia (`forEachConcurrently`);
  - las 5 fotos se generan una vez;
  - las casi repetidas eligen su original en O(1);
  - el personal entra en paralelo.
- **Se deja como está, del `/code-review`:**
  - **Reintentar ante `409 INCIDENT_LOCKED`:** cada incidencia ejecuta sus pasos en orden y nadie más la toca mientras tanto (el cierre automático corre a las 03:00), así que no hay bloqueo con el que chocar. En las ejecuciones reales salieron 0 errores. Si alguna vez aparece, el resumen lo dice con su `code`.
  - **El filtro `active !== false` de las categorías:** el endpoint ya devuelve solo las activas, y el filtro solo protege si eso cambia.
