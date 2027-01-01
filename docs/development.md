# Desarrollo

Cómo preparar el entorno, arrancar UrbanPulse en local, probarlo y trabajar en el código. El flujo de trabajo (issues, ramas, PR y revisiones) está en [CONTRIBUTING.md](../CONTRIBUTING.md). La configuración y el despliegue, en [deployment.md](deployment.md). La arquitectura, en [architecture.md](architecture.md).

## Requisitos

| Herramienta | Versión | Para qué |
|---|---|---|
| Java (JDK) | 17 | Backend Spring Boot |
| Docker con Docker Compose | Reciente | PostgreSQL y Mailpit en local, y Testcontainers en los tests del backend |
| Node.js | 22.x | Frontend (Vite, Vitest) |
| Git | Reciente | — |

Maven no hace falta instalarlo: el repositorio trae el wrapper (`./mvnw` en Linux y macOS, `mvnw.cmd` en Windows).

## Arrancar en local

### 1. Base de datos y correo de pruebas

Desde la raíz del repositorio:

```bash
docker compose up -d
```

Levanta PostgreSQL 16 (`localhost:5432`, base de datos, usuario y contraseña `urbanpulse`) y Mailpit, que recibe el correo de las notificaciones sin enviar nada real. Este comando no necesita las claves de los tokens.

Para pararlo: `docker compose down`. Con `-v` también se borran los datos.

### 2. Claves de los tokens

El backend firma los tokens con RS256 (ADR-0024, spec `identity/015`): la clave privada de `JWT_PRIVATE_KEY` firma y la pública de `JWT_PUBLIC_KEY` verifica. **No arranca sin las dos.** Genera tu par una vez, en la terminal desde la que lo vas a arrancar. No lo subas nunca al repositorio.

```bash
# Linux, macOS o Git Bash
set -a; eval "$(node scripts/jwt-keys.mjs)"; set +a
```

```powershell
# PowerShell (5 o 7); dura lo que dure esa ventana
node scripts/jwt-keys.mjs | ForEach-Object { $k, $v = $_ -split '=', 2; Set-Item "env:$k" $v }
```

El script escribe dos líneas, `JWT_PRIVATE_KEY=…` y `JWT_PUBLIC_KEY=…`, con cada clave en Base64 en una sola línea. Para no generarlas cada vez, guárdalas en tu `.env` con `node scripts/jwt-keys.mjs >> .env` o en la configuración de ejecución de tu IDE.

Sin Node, con `openssl` (Linux, macOS o Git Bash):

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt.pem
echo "JWT_PRIVATE_KEY=$(openssl pkcs8 -topk8 -nocrypt -in jwt.pem -outform DER | base64 | tr -d '\n')" >> .env
echo "JWT_PUBLIC_KEY=$(openssl pkey -in jwt.pem -pubout -outform DER | base64 | tr -d '\n')" >> .env
rm jwt.pem
```

El backend también acepta cada clave en PEM tal cual. Si cambias el par, los tokens anteriores dejan de valer y hay que volver a iniciar sesión.

### 3. Backend

Con el perfil `dev`, que crea los usuarios de ejemplo y envía el correo a Mailpit:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

```powershell
# En PowerShell, el -D va entre comillas
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Al arrancar, Flyway crea o actualiza el esquema. Está listo cuando sale `Started ...Application`.

### 4. Frontend

En otra terminal:

```bash
cd frontend
npm ci
npm run dev
```

El servidor de Vite reenvía `/api` al backend (`localhost:8080`), así que no hace falta CORS. Antes de arrancar genera los tipos de la API desde `docs/api/openapi.json` y `services/audit/docs/openapi.json`.

El panel de auditoría (`/audit-panel`, spec `frontend/022`) lee del servicio de auditoría:

- Vite reenvía `/audit/api` a `localhost:8082`, donde lo publica [Docker Compose](#toda-la-aplicación-con-docker). Para usar otra dirección, `AUDIT_PROXY_TARGET`.
- Con toda la aplicación en Docker no hay que configurar nada: el backend ya envía los eventos al servicio. Con el backend fuera de Docker hay que activar el envío (`URBANPULSE_AUDIT_MODE` y sus variables, en [deployment.md](deployment.md)).
- Entra con `auditor@urbanpulse.dev` o `admin@urbanpulse.dev`.

### Direcciones

| Qué | Dirección |
|---|---|
| Aplicación web | http://localhost:5173 |
| Swagger UI (la API) | http://localhost:8080/swagger-ui.html |
| Contrato OpenAPI en vivo | http://localhost:8080/v3/api-docs |
| Mailpit (correos recibidos) | http://localhost:8025 |
| Grafana (con `--profile observability`) | http://127.0.0.1:3000 |
| Prometheus (con `--profile observability`) | http://127.0.0.1:9090 |
| Mapa de contexto urbano de P5 (entrada propia) | `npm run dev:urban-context` y `/urban-context-live.html` |

### Toda la aplicación con Docker

Para probar la aplicación sin instalar Java ni Node (por ejemplo, en una demo), Docker Compose puede levantar también el backend y el frontend. Necesita las claves de los tokens en un `.env` en la raíz (Compose lo lee automáticamente y está en `.gitignore`). Si lo has copiado de `.env.example`, borra sus líneas vacías `JWT_PRIVATE_KEY=` y `JWT_PUBLIC_KEY=`; después añade tu par con:

```bash
node scripts/jwt-keys.mjs >> .env
```

```powershell
node scripts/jwt-keys.mjs | Add-Content -Encoding ascii .env
```

Sin Node, usa los comandos de `openssl` del [paso 2](#2-claves-de-los-tokens).

También necesita `AUDIT_SERVICE_KEY`, la clave que comparten la aplicación y el servicio de auditoría. Sin ella, el servicio de auditoría no arranca. Borra su línea vacía si viene de `.env.example` y añade una:

```bash
node -e "console.log('AUDIT_SERVICE_KEY=' + crypto.randomUUID())" >> .env
```

```powershell
node -e "console.log('AUDIT_SERVICE_KEY=' + crypto.randomUUID())" | Add-Content -Encoding ascii .env
```

Sin Node, escribe la línea a mano con un valor largo que te inventes.

El servicio de auditoría comprueba los tokens con la misma `JWT_PUBLIC_KEY` de tu `.env`. Cómo consultarlo, en [su README](../services/audit/README.md#consultar).

Para el contexto urbano, Compose usa el microservicio (`remote`). Antes de
arrancar la demo, configura en el `.env` privado una `EXTERNAL_DATA_SERVICE_KEY`
larga y aleatoria, compartida por backend y servicio externo, y
`EXTERNAL_DATA_URBAN_ENABLED=true`. No imprimas ni subas ese fichero. Los valores
por defecto (clave vacía y fuentes desactivadas) no acreditan contexto disponible:
las nuevas altas pueden quedar con la entrega pendiente, sin contexto ni distrito.
Espera a que termine la primera importación municipal antes de generar la demo.
La importación local del monolito no sustituye este paso en modo remoto.

Para mostrar meteorología real, configura además `EXTERNAL_DATA_AEMET_ENABLED=true`,
`AEMET_API_KEY` y la estación autorizada, solo en el servicio externo. Sin clave
o sin observación elegible se muestra ausencia; no se inventan datos. Configuración,
salud y recuperación: [despliegue](deployment.md#contexto-remoto-y-aemet-urbancontext013014)
y [validación de014](specs/urbancontext/014-entrega-contexto/validacion-despliegue.md).
Estos pasos son para desarrollo/entrega final: nunca en el worktree de Exp2 ni
durante sus mediciones en el mismo ordenador.

```bash
docker compose --profile app up -d --build
```

La web queda en http://localhost:5173 (compilada y servida con `vite preview`, que reenvía `/api` al backend del contenedor), y Swagger y Mailpit siguen en las direcciones de la tabla. El backend usa el perfil `dev`, así que tienes los usuarios de ejemplo.

- No hay recarga en caliente: tras cada cambio de código, vuelve a lanzar el comando con `--build`.
- Las fotos nuevas van al almacén de objetos `object-store` (SeaweedFS, volumen `urbanpulse_objects`), sin puertos publicados: solo se ven a través del backend. Las anteriores se siguen leyendo del volumen `urbanpulse_attachments`. Fuera de Docker, el backend las guarda en disco, en `./data/attachments`, y no hace falta nada más. Las variables, en [deployment.md](deployment.md#adjuntos).
- Ocupa los puertos 8080 y 5173, así que no se combina con los pasos 3 y 4.
- Para pararlo: `docker compose --profile app down` (sin `-v`, conserva los datos). Para vaciar la base de datos, añade `--profile app` también a `docker compose down -v`; sin él, el backend y el frontend siguen en marcha.
- Si el backend no arranca, mira su log con `docker compose --profile app logs backend`.

## Observabilidad (Prometheus, Grafana y k6)

Métricas del backend y de PostgreSQL, alertas y paneles (ADR-0027, spec `shared/001`). Configuración y puertos: [deployment.md](deployment.md#observabilidad).

1. Añade a `.env` la contraseña del usuario `admin` de Grafana; sin ella, Grafana no arranca:

   ```bash
   echo "GRAFANA_ADMIN_PASSWORD=$(openssl rand -base64 18)" >> .env
   ```

2. Levanta la aplicación con la observabilidad:

   ```bash
   docker compose --profile app --profile observability up -d --build
   ```

3. Abre Grafana en http://127.0.0.1:3000 (usuario `admin`) y, en *Dashboards → UrbanPulse*, los paneles **Monolito**, **Base de datos del monolito** y **Resiliencia**. Un panel sin series dice "Sin datos": no hay datos, no es un cero. En Prometheus (http://127.0.0.1:9090), *Status → Targets* dice si lee el backend y PostgreSQL, y *Alerts*, qué alertas saltan.

4. Para generar tráfico, la prueba de humo de k6 (10 s, un usuario virtual):

   ```bash
   docker compose --profile loadtest run --rm k6 run /scripts/smoke/smoke.js
   ```

   Sus métricas llegan a Prometheus, y el panel **Monolito** pone juntos el cliente (k6) y el servidor. Usa los usuarios de ejemplo, así que el backend tiene que ir con el perfil `dev` (como con `--profile app`).

   Para medir de verdad, arranca el backend con `SPRING_PROFILES_ACTIVE=dev,perf` en `.env`: sin escribir cada consulta SQL, que cuesta tiempo en las mediciones.

### Medir con el kit de k6 (experimentos de la etapa 3)

Los experimentos se ejecutan con el kit común (spec `shared/002`). La guía completa, con la API del kit para tu experimento, está en [scripts/performance/README.md](../scripts/performance/README.md). Resumen:

```bash
set -a; eval "$(node scripts/jwt-keys.mjs)"; set +a      # el mismo par durante todo el ensayo
docker compose --profile app --profile observability up -d --build
node scripts/volume-data/volume.mjs generate --size 10000 # una vez: la base de referencia
scripts/performance/run.sh exp1-baseline 3                # tres repeticiones de la línea base
node scripts/performance/kit/report.mjs scripts/performance/results/exp1-baseline/base
```

`run.sh` restaura la base de referencia en `urbanpulse_bench` antes de cada repetición, arranca el backend contra ella (variable `BACKEND_DB_NAME` de Docker Compose) con `dev,perf` y con su propio volumen y depósito de adjuntos ([por qué](../scripts/performance/README.md#medir)), espera a que no quede trabajo pendiente y deja los resultados en `scripts/performance/results/`, que git ignora. Al terminar, el backend sigue con la configuración de la medición: apunta a `urbanpulse_bench`, con `dev,perf` y, tras la condición `sin-histogramas`, sin histogramas (el panel del p95 del servidor se queda vacío). Para volver al de siempre: `docker compose --profile app up -d backend`. `run.sh` necesita bash (vale el 3.2 de macOS y el de Git Bash en Windows).

### Seguir una petición en los logs

El backend en Docker escribe cada línea de log como JSON, con el `requestId` de su petición: el mismo valor que la cabecera `X-Request-ID` de la respuesta. Para ver todas las líneas de una petición:

```bash
docker compose --profile app logs --no-log-prefix backend | grep '^{' \
  | jq -c --arg id "<X-Request-ID>" 'select(.requestId == $id) | {"@timestamp", level: .log.level, message}'
```

Fuera de Docker los logs son texto, con el `requestId` entre corchetes. Para tener JSON, arranca con el perfil `perf` (`dev,perf`) o con `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`.

Para pararlo todo: `docker compose --profile app --profile observability down` (sin `-v`, conserva los datos de Prometheus y Grafana).

## Usuarios de ejemplo (perfil `dev`)

Uno por rol, y más personal para repartir el trabajo de la demo. Todos tienen la contraseña **`urbanpulse-dev`**, que solo existe en desarrollo:

| Correo | Rol | Qué puede hacer |
|---|---|---|
| `ciudadano@urbanpulse.dev` | `CITIZEN` | Crear incidencias, adjuntar fotos, comentar, consultar las suyas y reabrirlas |
| `operador@urbanpulse.dev` | `OPERATOR` | Validar, rechazar, pedir información, asignar, priorizar y cerrar |
| `tecnico@urbanpulse.dev` | `TECHNICIAN` | Empezar, resolver y devolver las incidencias asignadas |
| `admin@urbanpulse.dev` | `ADMIN` | Gestionar categorías, departamentos y los departamentos de los técnicos, y consultar la auditoría |
| `auditor@urbanpulse.dev` | `AUDITOR` | Consultar la auditoría, solo leerla (spec `identity/013`) |
| De `operador2@` a `operador4@urbanpulse.dev` | `OPERATOR` | Lo mismo que `operador@` |
| De `tecnico2@` a `tecnico9@urbanpulse.dev` | `TECHNICIAN` | Lo mismo que `tecnico@` |

Cada técnico de ejemplo pertenece a uno o dos departamentos (spec `identity/011`), y cada departamento tiene al menos uno:

| Técnico | Departamentos |
|---|---|
| `tecnico@` | Alumbrado público y Vía pública |
| `tecnico2@` | Aguas y saneamiento |
| `tecnico3@` | Alumbrado público |
| `tecnico4@` | Limpieza y residuos |
| `tecnico5@` | Movilidad |
| `tecnico6@` | Parques y jardines |
| `tecnico7@` | Vía pública |
| `tecnico8@` | Limpieza y residuos, y Parques y jardines |
| `tecnico9@` | Aguas y saneamiento, y Movilidad |

El `ADMIN` los cambia con `PUT /api/v1/users/{id}/departments` o desde Administración → Técnicos, y cada técnico ve los suyos en `GET /api/v1/users/me` y en su perfil. Los de esta tabla se vuelven a añadir en cada arranque con `dev`, así que uno que quites vuelve al reiniciar; los que añadas se quedan.

Hay también dos equipos de ejemplo (spec `identity/014`), con técnicos de su departamento:

| Equipo | Departamento | Miembros |
|---|---|---|
| Brigada de alumbrado | Alumbrado público | `tecnico@` y `tecnico3@` |
| Brigada de vía pública | Vía pública | `tecnico@` y `tecnico7@` |

El `ADMIN` los gestiona desde Administración → Equipos o con la API de `/api/v1/teams`. Como los departamentos, se vuelven a añadir en cada arranque con `dev`: un miembro que quites vuelve al reiniciar. Si a `tecnico@` le quitas un departamento, sale de su equipo hasta el siguiente arranque.

Cualquiera puede crear una cuenta de ciudadano desde la aplicación o con `POST /api/v1/auth/register`. Las de operadores y técnicos las crea el `ADMIN` desde Administración → Cuentas de personal, o con `POST /api/v1/users` (spec `identity/012`), con una contraseña inicial que se le pasa a la persona. No hay forma de cambiarla (deuda D-I5).

Están en `src/main/resources/db/seed/afterMigrate.sql`, un callback de Flyway que solo se ejecuta con `dev` y no queda en el historial de migraciones. Por eso puedes arrancar con y sin `dev` sobre la misma base de datos.

### Probar la API desde la terminal o Swagger

En Swagger: `POST /api/v1/auth/login`, copia el `accessToken` y pégalo en **Authorize**, sin escribir "Bearer". Con `curl`:

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ciudadano@urbanpulse.dev","password":"urbanpulse-dev"}' | jq -r .accessToken)
curl localhost:8080/api/v1/users/me -H "Authorization: Bearer $TOKEN"
```

El token dura 1 hora. Sin él, los endpoints protegidos responden `401`.

## Correo de las notificaciones (Mailpit)

Cada usuario elige si recibe también por correo sus avisos, con `PUT /api/v1/notification-preferences` y `{"emailEnabled": true}`. Está desactivado por defecto.

Con el perfil `dev`, el correo va a Mailpit (SMTP en `localhost:1025`), y lo ves en http://localhost:8025. Si Mailpit no está en marcha, la entrega queda en `FAILED` y la acción sigue adelante. Más detalle en [deployment.md](deployment.md#correo).

## Contexto urbano (datos abiertos de Málaga)

El barrio, el distrito y los activos cercanos de cada incidencia salen de los catálogos del Ayuntamiento de Málaga. La descarga está **desactivada por defecto**. Para probarla en local, arranca el backend con:

```bash
export URBANPULSE_CONTEXT_IMPORT_ENABLED=true   # PowerShell: $env:URBANPULSE_CONTEXT_IMPORT_ENABLED = "true"
```

A los 10 segundos de arrancar descarga barrios, distritos y paradas de la EMT (hace falta internet). El contexto se calcula al crear cada incidencia, así que para ver el resultado crea una nueva después de la importación. Fuentes y licencias: [docs/specs/urbancontext/fuentes-municipales.md](specs/urbancontext/fuentes-municipales.md).

## Datos de la demo

Para ver la aplicación con contenido, `scripts/demo-data/generate.mjs` crea 300 ciudadanos y 2.000 incidencias en todos los estados, con fotos, comentarios, prioridades, asignaciones y algunas casi repetidas. Llama a la API como lo haría la gente, así que también salen los avisos, los correos, la auditoría, el contexto urbano y los candidatos a duplicado.

1. Empieza con la base de datos vacía: `docker compose down -v` y `docker compose up -d`.
2. Arranca el backend con el perfil `dev`. Si usas Compose, configura y verifica el microservicio como indica «Toda la aplicación con Docker»; si arrancas la aplicación en modo `local`, activa la importación municipal del apartado anterior. Espera a la primera copia válida antes de generar incidencias: el contexto se calcula al crearlas. La entrega final debe probarse con el microservicio remoto realmente activo.
3. Desde la raíz del repositorio, con Node 22:

   ```bash
   node scripts/demo-data/generate.mjs
   ```

Tarda alrededor de un minuto y al final imprime cuántas incidencias quedan en cada estado. Los ciudadanos van de `ciudadano.demo001@urbanpulse.dev` a `ciudadano.demo300@urbanpulse.dev`, con la contraseña `urbanpulse-demo`, y el trabajo del personal se reparte entre los usuarios de ejemplo. Parámetros, qué crea y sus límites: [scripts/demo-data/README.md](../scripts/demo-data/README.md).

## Base de datos

- **Esquema con Flyway** (ADR-0005): cada cambio de esquema va en una migración nueva de su módulo en `src/main/resources/db/migration/`, con el nombre `V<yyyyMMddHHmm>__<modulo>_<descripcion>.sql`. Una migración ya integrada no se edita nunca.
- **Hibernate solo valida** (`ddl-auto: validate`): si una entidad no coincide con las migraciones, la aplicación no arranca, y te dice qué columna falla.
- **Volver a empezar con la base de datos vacía:** `docker compose down -v` y `docker compose up -d`.

## Tests

### Backend

```bash
./mvnw -B verify                      # todos: unitarios, web, integración, módulos y contrato
./mvnw -Dtest=NombreDelTest test      # uno solo
```

- **Necesitan Docker arrancado:** los de integración levantan su propio PostgreSQL 16 con Testcontainers. No hace falta `docker compose up`.
- **`ModularityTests`** (Spring Modulith) falla si un módulo usa clases internas de otro o si hay ciclos.
- **`OpenApiContractTest`** compara la API con `docs/api/openapi.json` y falla si no coinciden.

### Frontend

```bash
cd frontend
npm run lint
npm run build
npm test
```

Los tests usan Vitest y Testing Library, con la API simulada con MSW. Cómo escribirlos: `frontend/README.md` y la skill `.agents/skills/testing/`.

### Lo que comprueba el CI

En cada PR, GitHub Actions ejecuta `./mvnw -B verify` (job `build`), `npm ci`, `npm run lint`, `npm run build` y `npm test` (job `frontend`) y las comprobaciones de Prometheus y Grafana (job `observability`, en [deployment.md](deployment.md#integración-y-entrega-continuas)). Comprueba también que `.claude/` está sincronizado con `.agents/`. Lánzalo en local antes de subir: un PR en rojo no se puede fusionar.

## Contrato de la API y tipos del frontend

- **Si tu PR cambia la API**, regenera la instantánea del contrato y súbela con el PR:

  ```bash
  ./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test
  ```

  Si hay un conflicto en `docs/api/openapi.json`, trae `develop` y vuelve a generarlo; no lo resuelvas a mano (`docs/api/README.md`).
- **Los tipos TypeScript** de la API y del servicio de auditoría (`services/audit/docs/openapi.json`) se generan solos en `frontend/src/api/generated/` en cada `npm run dev`, `build` y `test`, y no se suben al repositorio. Si cambia un `openapi.json`, vuelve a lanzar `npm run dev`.

## Estructura del repositorio

```
src/main/java/com/urbanpulse/backend/
  identity/       P1 · usuarios, roles, JWT, categorías, departamentos, auditoría
  incidents/      P2 · incidencias, adjuntos y comentarios
  lifecycle/      P3 · estados, asignación, prioridad, avisos y correo
  search/         P4 · búsqueda, duplicados y estadísticas
  urbancontext/   P5 · barrio, distrito, activos urbanos y datos abiertos
  shared/         errores (ProblemDetail), paginación, geo y auditoría común
src/main/resources/
  db/migration/   migraciones Flyway
  db/seed/        usuarios de ejemplo del perfil dev
frontend/         cliente web (React + TypeScript + Vite); ver frontend/README.md
docs/
  architecture/   modelo C4 (workspace.dsl) y ADR
  specs/          spec y plan de cada funcionalidad, por módulo
  api/            instantánea del contrato OpenAPI
  frontend/       guía visual
.agents/          skills y contexto para asistentes de IA (.claude/ se genera desde aquí)
```

Cada módulo expone su API pública en su paquete raíz; los subpaquetes (`web/`, `domain/`…) son internos. Detalle en [architecture.md](architecture.md).

## Problemas frecuentes

| Síntoma | Causa y solución |
|---|---|
| Los tests fallan con `Could not find a valid Docker environment` | Docker no está arrancado. Arráncalo y repite. |
| El backend no arranca: faltan las claves del JWT | No has definido `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` en esa terminal ([paso 2](#2-claves-de-los-tokens)). Con `--profile app`, faltan en `.env` ([Toda la aplicación con Docker](#toda-la-aplicación-con-docker)). Si el error dice que `JWT_SECRET` ya no se usa, genera el par como en el paso 2. |
| Flyway: `Detected applied migration not resolved locally` o un esquema que no creó él | Tu base de datos local es de una versión anterior. Recréala con `docker compose down -v` y `docker compose up -d`, y haz `./mvnw clean`. |
| Un test falla por un fichero que ya no existe en el código | Quedan recursos viejos en `target/`. Ejecuta `./mvnw clean`. |
| Grafana no arranca: `Falta GRAFANA_ADMIN_PASSWORD` | Añade la contraseña a `.env` ([Observabilidad](#observabilidad-prometheus-grafana-y-k6), paso 1). |
| `Port 5432 is already in use` | Tienes otro PostgreSQL en ese puerto. Páralo, o cambia el puerto en `docker-compose.yml` y `DB_URL`. |
| `Port 8080` o `5173` ya en uso, o `npm run dev` arranca en el 5174 | Siguen en marcha los contenedores de `--profile app`: páralos con `docker compose --profile app down`. Si no, otro proceso usa el puerto. |
| En PowerShell, Maven no reconoce el perfil | Pon el argumento entre comillas: `"-Dspring-boot.run.profiles=dev"`. |
| El frontend no compila tras traer `develop` | Ha cambiado el contrato: vuelve a lanzar `npm run dev` o `npm run generate:api`. |
| La aplicación web dice "No se ha podido completar" o "No hay conexión con el servidor" al entrar | El backend no está arrancado en el puerto 8080 (el proxy de Vite no tiene a quién reenviar). |

## Trabajar con IA

Las reglas para cualquier asistente (Claude Code, Codex, Gemini CLI) están en [AGENTS.md](../AGENTS.md). Cómo preparar la herramienta, prompts y skills: [.agents/README.md](../.agents/README.md).
