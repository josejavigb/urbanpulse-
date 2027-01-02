# Despliegue

## Contexto remoto y AEMET (urbancontext/013–014)

Docker Compose usa `URBANPULSE_CONTEXT_MODE=remote`; el arranque sin Compose
mantiene `local`. En remoto el alta solo publica y el cliente común entrega
después del commit a `URBANPULSE_DELIVERY_EXTERNAL_DATA_URL` (por defecto
`http://external-data-service:8080/internal/v1/context-resolutions`). La misma
`EXTERNAL_DATA_SERVICE_KEY` privada se inyecta en ambos servicios. Generarla en
el entorno, no subirla ni imprimir configuraciones completas. La clave AEMET
solo llega al servicio externo y nunca al monolito o al navegador.

Para activar fuentes reales, definir `EXTERNAL_DATA_URBAN_ENABLED=true` y,
con la clave privada disponible y condiciones del proveedor verificadas,
`EXTERNAL_DATA_AEMET_ENABLED=true`, `AEMET_API_KEY` y estación `6175X`.
Los flags siguen desactivados por defecto para no lanzar descargas involuntarias.
Sin primera copia municipal, la resolución responde503 y queda pendiente;
weather ausente no elimina territorio válido ni inventa ceros.

El detalle lee la foto local incluso con el servicio caído. El registro JDBC
reintenta fallos transitorios/commit; un DTO entregado pero inválido deja contexto
ausente y métrica `urbancontext.delivery{outcome="invalid"}`, sin reintento infinito.
El replay administrativo genérico no devuelve la foto: limitación D-UC7.
Los recibos externos no se purgan. La sincronización horaria de distritos publica
la copia mínima solo al completar todas las páginas/versiones; ante fallo conserva
la anterior y el catálogo municipal local no se elimina.

Validación sin tocar Exp2: [runbook de recuperación014](specs/urbancontext/014-entrega-contexto/validacion-despliegue.md).
Las mediciones de arquitectura final (#389) deben registrar ambos servicios/BD,
colas/outbox, CPU, Hikari, edades y fallos de refresco, con proveedores realmente
configurados. No se acredita outbox cero desactivando consumidores ni se presentan
estos tests como mediciones de AWS. Bases y volúmenes del servicio se respaldan
por separado; no hay acceso a tablas del monolito desde datos externos.

Cómo se construye UrbanPulse, qué necesita para ejecutarse y cómo se configura. Para arrancarlo en tu máquina y desarrollar, mira [development.md](development.md).

## Estado actual

Hoy UrbanPulse **solo se ejecuta en local**: PostgreSQL 16 y Mailpit con Docker Compose, y el backend y el frontend en la máquina de cada persona (también pueden ir en contenedores con `docker compose --profile app up -d --build`, como se explica en [development.md](development.md#toda-la-aplicación-con-docker)). No hay ningún entorno desplegado.

> **Pendiente:** el despliegue en un servidor público o en AWS. El proyecto dice que AWS "llegará más adelante", pero no hay nada decidido. Cuando se decida, irá en un ADR y en este documento.

## Qué se despliega

| Pieza | Qué es | Necesita |
|---|---|---|
| Backend | Un `.jar` de Spring Boot (Java 17) | PostgreSQL 16, un depósito privado compatible con S3 para los adjuntos nuevos (o un directorio, con `LOCAL`) y, para el correo, un servidor SMTP |
| Frontend | Ficheros estáticos (`frontend/dist/`) | Un servidor web que los sirva y reenvíe `/api` al backend |
| Base de datos | PostgreSQL 16 | Nada más: el backend crea y actualiza el esquema al arrancar (Flyway) |

### Construir el backend

```bash
./mvnw -B verify          # compila, ejecuta todos los tests y deja el .jar en target/
java -jar target/*.jar    # con las variables de entorno de "Configuración"
```

El CI deja el `.jar` de cada push a `main` como artefacto (ver "Integración y entrega continuas").

### Construir el frontend

```bash
cd frontend
npm ci
npm run build             # genera los tipos de la API, comprueba los tipos y deja la web en frontend/dist/
```

Para servirlo hacen falta tres cosas:

- **El mismo origen para la web y la API.** El backend no tiene CORS configurado, así que el servidor web debe reenviar `/api` al backend (en desarrollo lo hace el proxy de Vite).
- **Volver a `index.html` en cualquier ruta.** La navegación es del lado del cliente (`react-router`), y una recarga en `/incidents/42` tiene que servir `index.html`.
- **HTTPS.** El navegador solo da la posición del GPS en HTTPS (o en `localhost`).

## Configuración

La configuración se lee de variables de entorno (Twelve-Factor). `application.yml` solo trae valores por defecto pensados para desarrollo.

| Variable | Por defecto | Uso |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/urbanpulse` | URL JDBC del backend |
| `DB_USER` | `urbanpulse` | Usuario de PostgreSQL (backend y contenedor) |
| `DB_PASSWORD` | `urbanpulse` | Contraseña de PostgreSQL (backend y contenedor). Es un secreto fuera de local |
| `DB_NAME` | `urbanpulse` | Nombre de la base de datos del contenedor. Si lo cambias, cambia también `DB_URL` |
| `SERVER_PORT` | `8080` | Puerto HTTP del backend |
| `JWT_PRIVATE_KEY` | **ninguno: obligatorio** | Clave privada RSA de 2048 bits o más que firma los tokens (ADR-0024), en PEM o en Base64 en una línea. Solo la tiene el monolito. Se genera con `node scripts/jwt-keys.mjs`. Sin ella, el backend no arranca |
| `JWT_PUBLIC_KEY` | **ninguno: obligatorio** | Clave pública del mismo par, que verifica los tokens. La tienen el monolito y cada servicio que verifique tokens. Si no es pareja de la privada, el backend no arranca. El servicio de auditoría tampoco arranca sin ella. Los tests generan su propio par en memoria, así que el CI no necesita ninguna de las dos |
| `URBANPULSE_STORAGE_PATH` | `./data/attachments` | Directorio de los adjuntos en disco (se crea al arrancar). Fuera de local, en un volumen persistente (deuda D-13) |
| `URBANPULSE_STORAGE_ACTIVE_LOCATION` | `LOCAL` (en Docker Compose, `OBJECT`) | Dónde se guardan los adjuntos nuevos: `LOCAL`, en disco; `OBJECT`, en el depósito (ver "Adjuntos") |
| `URBANPULSE_STORAGE_S3_BUCKET` | vacía (en Docker Compose, `urbanpulse-attachments`) | Depósito privado, uno por base de datos. Vacía, no hay almacén externo, y con `OBJECT` el backend no arranca |
| `URBANPULSE_STORAGE_S3_ENDPOINT` | vacía (en Docker Compose, `http://object-store:8333`) | Dirección del almacén. En AWS, vacía: la da la región |
| `URBANPULSE_STORAGE_S3_REGION` | `us-east-1` | Región del depósito |
| `URBANPULSE_STORAGE_S3_ACCESS_KEY` y `URBANPULSE_STORAGE_S3_SECRET_KEY` | vacías (en Docker Compose, `urbanpulse`) | Credenciales del almacén. La segunda es un secreto. En AWS, vacías si la instancia tiene un rol. Con solo una de las dos, el backend no arranca |
| `URBANPULSE_AUTO_CLOSE_DAYS` | `7` | Días que una incidencia sigue en `RESOLVED` sin reabrir antes de cerrarse sola (spec `lifecycle/006`). Es el plazo general: el `ADMIN` puede fijar otro por categoría (spec `lifecycle/017`) |
| `URBANPULSE_AUTO_CLOSE_WARNING_DAYS` | `2` | Días antes del cierre automático en que se avisa al ciudadano, en la app y, si lo tiene activo, por correo (spec `lifecycle/017`); `0` desactiva el aviso. Con un valor negativo el backend no arranca. Con 3 o más, una categoría con el plazo mínimo (3 días) recibe el aviso en la primera ejecución después de resolverse, sin el día de margen de la decisión 2 de la spec |
| `URBANPULSE_AUTO_CLOSE_CRON` | `0 0 3 * * *` | Cuándo corre el cierre automático: cron de Spring (segundo, minuto, hora, día, mes, día de la semana) en la zona horaria del servidor; `-` lo desactiva |
| `URBANPULSE_AUTO_CLOSE_MAX_PER_RUN` | `10000` | Máximo de cierres por ejecución del cierre automático; el resto se cierra en las siguientes (spec `lifecycle/021`). Con menos de 1 el backend no arranca |
| `URBANPULSE_CONTEXT_IMPORT_ENABLED` | `false` | Descarga diaria de los catálogos de datos abiertos de Málaga (ver "Datos abiertos") |
| `SPRING_MAIL_HOST` | ninguno (en `dev`, `localhost`) | Servidor SMTP del correo de las notificaciones (ADR-0013). Sin él no se envía nada |
| `SPRING_MAIL_PORT` | `25` de Spring (en `dev`, `1025`) | Puerto del servidor SMTP |
| `SPRING_MAIL_USERNAME` | vacío | Usuario del SMTP. Es un secreto: solo en variables de entorno |
| `SPRING_MAIL_PASSWORD` | vacío | Contraseña del SMTP. Es un secreto: solo en variables de entorno, nunca en el repositorio ni en los logs |
| `URBANPULSE_MAIL_FROM` | `no-reply@urbanpulse.dev` | Remitente de los correos |
| `URBANPULSE_MAIL_MAX_ATTEMPTS` | `3` | Intentos por correo cuando el servidor SMTP rechaza la conexión (spec `lifecycle/008`) |
| `URBANPULSE_MAIL_RETRY_DELAY` | `2s` | Espera entre esos intentos |
| `URBANPULSE_MAIL_SENDING_TIMEOUT` | `10m` | Tiempo en `SENDING` tras el que un correo pasa a `FAILED`, sin reenviarlo (issue #260). Revísalo si subes los intentos, la espera o los tiempos de espera del SMTP |
| `URBANPULSE_MAIL_SENDING_TIMEOUT_CRON` | `0 */5 * * * *` | Cuándo busca la tarea los correos atascados en `SENDING`: cron de Spring; `-` la desactiva |
| `MANAGEMENT_PORT` | `8081` | Puerto de gestión: `/actuator/health` y `/actuator/prometheus`, y nada más (ADR-0027). No se publica fuera de la red de Docker |
| `LOGGING_STRUCTURED_FORMAT_CONSOLE` | vacío (texto) | `ecs` escribe cada línea de log como JSON, con el `requestId` como campo. Docker Compose lo pone en el backend; el perfil `perf` también |
| `GRAFANA_ADMIN_PASSWORD` | **ninguno: obligatorio con `--profile observability`** | Contraseña del usuario `admin` de Grafana. Sin ella, Grafana no arranca. Es un secreto: solo en `.env` |
| `URBANPULSE_ATTACHMENTS_RECONCILE_CRON` | `0 */10 * * * *` | Cuándo corre la conciliación de adjuntos (spec `incidents/016`): cron de Spring; `-` la desactiva. Las demás propiedades de `urbanpulse.incidents.attachments.*` (`upload-in-progress-timeout` 2m, `reservation-ttl` 24h, `max-per-incident` 10, `max-bytes-per-user-per-day` 200MB, `reconcile-after` 15m, `orphan-grace` 24h) solo se cambian en `application.yml` |

Docker Compose lee automáticamente un `.env` en la raíz. Con `docker compose --profile app`, Compose pasa al contenedor del backend `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` y `AUDIT_SERVICE_KEY` de ese `.env` (la `DB_URL` la fija `docker-compose.yml`, apuntando al servicio `postgres`) y le pone el perfil `dev`, salvo que `.env` traiga otro en `SPRING_PROFILES_ACTIVE` (por ejemplo, `dev,perf` para medir). Al servicio de auditoría le pasa `JWT_PUBLIC_KEY`, `AUDIT_SERVICE_KEY` y, si están, `AUDIT_DB_USER` y `AUDIT_DB_PASSWORD`. Fuera de Docker, exporta las variables en tu terminal o configúralas en el IDE.

### Perfiles

- **Sin perfil:** la configuración de la tabla anterior. No hay usuarios de ejemplo, y sin `SPRING_MAIL_HOST` no se envía correo.
- **`dev`:** solo para desarrollo.
  - Crea un usuario de ejemplo por rol, con la contraseña `urbanpulse-dev`. Están en `src/main/resources/db/seed/`, un callback de Flyway que no queda en el historial de migraciones.
  - Envía el correo a Mailpit (`localhost:1025`).
  - **No lo uses fuera de local.**
- **`perf`:** para las mediciones (ADR-0027). Logs en JSON y sin escribir cada consulta SQL (`show-sql` solo está activo en `dev`). Se combina con `dev` (`dev,perf`) para tener los usuarios de ejemplo.

### Observabilidad

Métricas, alertas y paneles del monolito (ADR-0027, spec `shared/001`). Cómo usarlos en local: [development.md](development.md#observabilidad-prometheus-grafana-y-k6).

- **Puerto de gestión:** Actuator responde en `MANAGEMENT_PORT` (8081), no en el de la API, y solo con `health` y `prometheus`. El *healthcheck* del backend en Docker Compose usa `/actuator/health`. El servicio de auditoría tiene el suyo, en el mismo puerto y también sin publicar; Prometheus lo lee como `job="audit"`. La salud no depende del correo: un SMTP caído no marca el backend como caído.
- **Perfiles de Docker Compose:**
  - `observability`: Prometheus (`prom/prometheus:v3.5.0`, 15 días de retención), Grafana (`grafana/grafana:12.1.1`) y el exportador de PostgreSQL (`prometheuscommunity/postgres-exporter:v0.17.1`). Prometheus y Grafana solo escuchan en `127.0.0.1`; el exportador no publica puertos.
  - `loadtest`: k6 (`grafana/k6:1.2.2`), que envía sus métricas a Prometheus por *remote write*.
- **Configuración:** `observability/prometheus/` (lectura cada 15 s, alertas en `rules.yml` y sus tests en `rules.test.yml`) y `observability/grafana/` (fuente de datos y paneles, cargados al arrancar). Los umbrales de las alertas son propuestas del DD-007, hasta medirlos.

### Correo

Las notificaciones se envían también por correo a quien lo activa (ADR-0013, spec `lifecycle/005`).

- **En local**, van a Mailpit, que no envía nada real: lo muestra en http://localhost:8025, y su API está en http://localhost:8025/api/v1/messages.
- **Sin `SPRING_MAIL_HOST`** (y fuera del perfil `dev`), la entrega de esas notificaciones queda en `FAILED` y la aplicación arranca igual.
- **Hasta 3 intentos por correo, solo si el servidor rechaza la conexión** (`URBANPULSE_MAIL_MAX_ATTEMPTS`). Cualquier otro fallo queda en `FAILED` sin reintentar, porque el correo podría haber llegado. El envío se reserva (`SENDING`) antes de intentarlo, así que un reenvío del evento no lo duplica (spec `lifecycle/008`).
- **Tiempos de espera del SMTP:** 5 s para conectar, leer y escribir (`spring.mail.properties.mail.smtp.*` en `application.yml`). Sin ellos, un servidor que no responde dejaría colgado el hilo del envío.

### Adjuntos

Las fotos y los vídeos nuevos van a un depósito privado compatible con S3 (ADR-0031, spec `incidents/019`): SeaweedFS en Docker Compose y Amazon S3 en el despliegue. Siempre se suben y se descargan por el backend, que comprueba los permisos; el depósito no se abre a nadie más.

- **En AWS:** `URBANPULSE_STORAGE_ACTIVE_LOCATION=OBJECT`, el depósito y su región. Si el backend se arranca con `docker-compose.yml`, define también como **vacías** `URBANPULSE_STORAGE_S3_ENDPOINT`, `URBANPULSE_STORAGE_S3_ACCESS_KEY` y `URBANPULSE_STORAGE_S3_SECRET_KEY`: si no están definidas, Compose pone las del almacén local. Con el rol de la instancia y el backend en un contenedor, el límite de saltos de los metadatos de la instancia (IMDSv2) tiene que ser 2.
- **Permisos mínimos**, para el rol o para las credenciales:

  | Permiso | Sobre | Para |
  |---|---|---|
  | `s3:PutObject`, `s3:GetObject` y `s3:DeleteObject` | `arn:aws:s3:::<depósito>/*` | Guardar, descargar y borrar |
  | `s3:ListBucket` | `arn:aws:s3:::<depósito>` | La conciliación, y que un fichero que no existe responda 404 y no 403 |

- **El depósito se crea antes de arrancar**, privado y con el acceso público bloqueado. El backend no lo crea; si no existe, las subidas responden 503 y el log dice `NoSuchBucket`.
- **Un depósito por base de datos.** La conciliación borra los objetos de más de 24 h que no tienen fila en su base de datos. Dos bases con el mismo depósito se borrarían las fotos una a la otra. También al restaurar una copia de seguridad en otra base: dale otro depósito, con una copia de los objetos.
- **Hay que conservar el volumen del disco** (`URBANPULSE_STORAGE_PATH`; en Compose, `urbanpulse_attachments`) mientras queden adjuntos `LOCAL`: no se copian al depósito (deuda D-41). En un despliegue sin datos anteriores está vacío.
- **Volver al disco:** `URBANPULSE_STORAGE_ACTIVE_LOCATION=LOCAL`, sin quitar las variables del depósito, para que los adjuntos que ya están allí se sigan descargando.
- **Si el almacén no responde**, las incidencias se crean igual y las subidas y descargas de esos adjuntos responden 503. Una subida con `Idempotency-Key` responde 202 si no se sabe si llegó a guardarse, y la conciliación lo resuelve. El motivo del fallo queda en el log del backend, sin la clave del fichero.

### Datos abiertos

El contexto urbano usa los catálogos del Ayuntamiento de Málaga: barrios, distritos y paradas de la EMT, con licencia CC BY 4.0 y atribución al Ayuntamiento.

- **La descarga está desactivada por defecto.** Se activa con `URBANPULSE_CONTEXT_IMPORT_ENABLED=true`: empieza 10 s después de arrancar y se repite cada día.
- **Si una fuente falla**, se conserva la última versión válida y las incidencias se crean igual (RF26).
- **Detalles y propiedades configurables:** [docs/specs/urbancontext/fuentes-municipales.md](specs/urbancontext/fuentes-municipales.md).

### Entrega a los servicios

El monolito entrega eventos a otros servicios por HTTP desde el registro de eventos (ADR-0023, ADR-0025, spec `shared/004`). La auditoría se envía en modo `remote` (spec `lifecycle/022`). En contexto remoto, `ContextResolutionRequested` consume `deliverAndRead` y persiste la foto antes de completar la publicación (spec `urbancontext/014`). Sin URL o clave interna no se acredita la entrega remota: verificar la configuración y las publicaciones pendientes, sin completarlas manualmente.

En Docker Compose, el modo es `remote` y la URL de la auditoría es `http://audit-service:8080/internal/v1/audit-events`.
También queda remoto el contexto, con destino `http://external-data-service:8080/internal/v1/context-resolutions`.
Para validación funcional aislada después de Exp2, ver los [comandos Windows de P5](specs/urbancontext/014-entrega-contexto/comandos-validacion-integrada-windows.md).

| Variable | Por defecto | Uso |
|---|---|---|
| `URBANPULSE_AUDIT_MODE` | `local` (en Docker Compose, `remote`) | `local`: la auditoría solo se guarda en `audit_logs`. `remote`: además se envía al servicio |
| `URBANPULSE_DELIVERY_AUDIT_URL` | (vacía) | URL del receptor del servicio de auditoría (`/internal/v1/...`) |
| `AUDIT_SERVICE_KEY` | (vacía) | Clave de servicio de la auditoría, en la cabecera `X-Service-Key`. **Secreto** |
| `URBANPULSE_CONTEXT_MODE` | `local` (en Docker Compose, `remote`) | Entrega remota del contexto; la entrega final debe usar realmente el microservicio |
| `URBANPULSE_DELIVERY_EXTERNAL_DATA_URL` | (vacía) | URL del receptor del servicio de datos externos |
| `EXTERNAL_DATA_SERVICE_KEY` | (vacía) | Clave de servicio de datos externos. **Secreto** |
| `URBANPULSE_DELIVERY_CONNECT_TIMEOUT` y `URBANPULSE_DELIVERY_READ_TIMEOUT` | `2s` y `5s` | Tiempo para conectar y para recibir la respuesta en cada intento |
| `URBANPULSE_DELIVERY_TOTAL_TIMEOUT` | `15s` | Plazo de una entrega entera, con sus reintentos y esperas |
| `URBANPULSE_DELIVERY_MAX_RESPONSE_BYTES` | `262144` (256 KiB) | Tamaño máximo de la respuesta que se lee cuando una entrega la necesita (`deliverAndRead`, spec `shared/006`); por encima, se guarda como evento fallido |
| `URBANPULSE_DELIVERY_RETRY_MAX_ATTEMPTS` y `URBANPULSE_DELIVERY_RETRY_INITIAL_WAIT` | `3` y `500ms` | Intentos ante un fallo transitorio (red, 408, 429, 5xx) y primera espera; la segunda dobla la primera, con un ±25 % al azar |
| `URBANPULSE_DELIVERY_CB_WINDOW`, `_CB_MIN_CALLS`, `_CB_FAILURE_RATE`, `_CB_OPEN_WAIT` y `_CB_HALF_OPEN_CALLS` | `10`, `5`, `50`, `10s` y `2` | *Circuit Breaker* de cada destino: se abre con un 50 % de fallos entre sus últimas 10 llamadas (a partir de 5), no llama durante 10 s y prueba con 2 |
| `URBANPULSE_EVENTS_RESUBMIT_INTERVAL` y `URBANPULSE_EVENTS_RESUBMIT_OLDER_THAN` | `15s` y `30s` | Reenvío periódico de las publicaciones pendientes del registro de eventos: cada intervalo, las que llevan más del umbral desde que se publicaron o desde su último reenvío |
| `URBANPULSE_DELIVERY_FAILED_EVENTS_CLEANUP_CRON` | `0 40 3 * * *` | Limpieza diaria de los eventos fallidos de más de 30 días |

Qué hace con cada respuesta del receptor: un 2xx es entregado; 400, 409, 422 y los demás 4xx van a la tabla `failed_events`, que el `ADMIN` consulta y reenvía en `/api/v1/failed-events`; 401 y 403 significan que la clave está mal y la publicación espera; un fallo transitorio se reintenta y, si no se consigue, la publicación espera al reenvío periódico. Cada publicación se borra al completarse (`completion-mode: delete`). Las alertas y los paneles están en el tablero *Resiliencia*.

### Antes de desplegar fuera de local

- **`JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY`:** un par propio, generado para ese entorno y guardado como secreto. La privada solo en el monolito; la pública, también en el servicio de auditoría. Cambiar el par cierra todas las sesiones (ADR-0024).
- **Base de datos:** credenciales propias, y backups de PostgreSQL.
- **Adjuntos:** un depósito privado propio de ese entorno, con los permisos mínimos y sus variables ([cómo](#adjuntos)). Si hay adjuntos en disco, `URBANPULSE_STORAGE_PATH` en un volumen que sobreviva a los reinicios.
- **Correo:** las variables `SPRING_MAIL_*` de un SMTP real, o asumir que no se envía correo.
- **Web:** HTTPS, y el proxy de `/api` en el servidor web.
- **Log de accesos del proxy:** sin los parámetros de la dirección. En `/audit-panel` y `/audit/api` llevan el UUID de la incidencia, que no debe quedar en ningún log (DD-001, 7.5). El formato por defecto de nginx los guarda: usa uno propio con `$uri` en lugar de `$request`, y sin `$http_referer`.
- **Mapas:** las teselas públicas de OpenStreetMap valen para la v1 y las demos, no para tráfico real (ADR-0012).
- **Perfil:** nunca el perfil `dev`.
- **Observabilidad:** el puerto de gestión, Prometheus y Grafana nunca abiertos a internet, y `GRAFANA_ADMIN_PASSWORD` como secreto del entorno.
- **Entrega a los servicios:** `AUDIT_SERVICE_KEY` y `EXTERNAL_DATA_SERVICE_KEY` como secretos del entorno, distintas en cada entorno.
- **Tablas resumen de la auditoría:** al desplegar la versión que las añade, se reconstruyen una vez ([cómo](../services/audit/README.md#reconstruir-las-tablas-resumen)). Hasta entonces, los indicadores solo cuentan lo recibido desde el despliegue.

## Integración y entrega continuas

El CI está en `.github/workflows/ci.yml` (ADR-0011).

- **Cuándo:** en cada PR contra `develop` o `main`, y en cada push a esas ramas.
- **Jobs en paralelo:**
  - **`build`:** `./mvnw -B verify`, con PostgreSQL real gracias a Testcontainers. Comprueba también que `.claude/` está sincronizado con `.agents/`.
  - **`frontend`:** con Node 22, ejecuta `npm ci`, `npm run lint`, `npm run build` y `npm test` en `frontend/`.
  - **`observability`:** `promtool` comprueba la configuración de Prometheus y ejecuta los tests de las alertas; además, que ningún panel de Grafana convierte la ausencia de datos en cero (`vector(0)`) y que Prometheus, Grafana y el exportador solo arrancan con `--profile observability`.
  - **`urbancontext-ui`** (`.github/workflows/urbancontext-ui.yml`): las comprobaciones propias del mapa de contexto de P5. Solo se ejecuta cuando cambian sus ficheros.
- **Resultados:** el informe de tests sale en el resumen del job `build`, dentro de la ejecución en *Actions*. Si falla, los informes se descargan de ahí mismo, como artefacto `test-reports`.
- **Entrega:** cada push a `main` deja el `.jar` como artefacto `urbanpulse-backend-<commit>` durante 30 días. Todavía no hay despliegue automático.

Las ramas, los PR y los commits se describen en [CONTRIBUTING.md](../CONTRIBUTING.md).

### Checks obligatorios en las ramas protegidas

Para que un PR en rojo no se pueda fusionar, los checks `build` y `frontend` tienen que ser obligatorios en `develop` y en `main`. Lo configura alguien con permisos de administración del repositorio:

1. Abre *Settings → Branches* (o *Settings → Rules → Rulesets*) y edita la regla de la rama.
2. Activa *Require a pull request before merging*, con 1 aprobación.
3. Activa *Require status checks to pass* y añade `build` y `frontend`.

GitHub solo ofrece checks que ya se han ejecutado alguna vez en el repositorio. Si el workflow cambia el id de un job, hay que actualizar la regla.
