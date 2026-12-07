# Plan · shared/001 · Entorno de observabilidad del monolito

Spec: [spec.md](spec.md) · ADR: [0027](../../../architecture/adrs/0027-observabilidad-y-pruebas-de-carga.md) · Issue: #236

Todo es de P1 (configuración común, `shared`, Docker Compose y CI). No toca código de otros módulos.

## Pasos

### 1. Actuator, Prometheus y el puerto de gestión (criterios 1 a 4)

- Ficheros:
  - `pom.xml`: `spring-boot-starter-actuator` y `micrometer-registry-prometheus`, en las versiones que gestiona Spring Boot.
  - `application.yml`: `management.server.port: 8081`; exposición solo de `health` y `prometheus`; histogramas de `http.server.requests` y `hikaricp.connections.acquire`; `server.tomcat.mbeanregistry.enabled: true`.
- Test que lo demuestra: `ManagementEndpointsIntegrationTest` (`@SpringBootTest` con puerto aleatorio para la API y para gestión, Testcontainers):
  - `/actuator/prometheus` y `/actuator/health` dan 200 en el puerto de gestión y 404 en el de la API (criterio 1);
  - `env`, `heapdump`, `loggers` y `beans` dan 404 en el de gestión (criterio 2);
  - tras un `GET /api/v1/incidents/{id}`, hay buckets con `uri="/api/v1/incidents/{id}"` y ninguno con el id dentro (criterio 3);
  - están `hikaricp_connections_acquire_seconds_bucket`, `jvm_memory_used_bytes`, `jvm_gc_pause_seconds` y `tomcat_threads_busy_threads` (criterio 4).
- Verificar: `./mvnw -Dtest='ManagementEndpointsIntegrationTest,OpenApiContractTest,ModularityTests' test`
- Nota de la build: en los tests el puerto de gestión es aleatorio (`management.server.port=0` en `src/test/resources/application.properties`). En `application.yml` se lee de `MANAGEMENT_PORT` (8081 por defecto). El criterio 4 comprueba `jvm_gc_memory_allocated_bytes_total` en lugar de `jvm_gc_pause_seconds`, que solo aparece tras la primera pausa del GC.
- [x] Hecho

### 2. Métricas del registro de eventos (criterio 5)

- Ficheros: `shared/observability/OutboxMetrics.java` (nuevo, interno de `shared`). Lee `event_publication` con una sola consulta agregada (`select listener_id, count(*), min(publication_date) … where completion_date is null group by listener_id`) y publica `sli_outbox_pending` y `sli_outbox_oldest_age_seconds` por `listener` con un `MultiGauge` de Micrometer. Se refresca cada 15 s con el planificador que ya existe, al ritmo de la lectura de Prometheus. Los destinos con publicaciones registradas y sin pendientes quedan a 0.
- Test que lo demuestra: `OutboxMetricsIntegrationTest` (Testcontainers):
  - una publicación incompleta de hace 2 minutos da `pending = 1` y `age ≥ 60` para su listener;
  - completada, sus dos valores pasan a 0;
  - la etiqueta es el `listener_id`, sin datos del evento.

  El test llama al refresco directamente, sin esperar al planificador.
- Verificar: `./mvnw -Dtest='OutboxMetricsIntegrationTest,ModularityTests' test`
- Nota de la build: la etiqueta `listener` es la clase, el método y el tipo de evento (`NotificationListener.on(CommentAdded)`), sin paquetes, para que se lea en los paneles. Al principio era solo `Clase.método`, y el `spec-verifier` vio que los tres métodos `on` de `NotificationListener` compartían etiqueta y la métrica enseñaba uno al azar: ahora lleva el tipo de evento y, si aun así dos `listener_id` coinciden, se suman (test de regresión). Por el mismo repaso, la consulta lee solo las publicaciones sin completar (con el índice de `completion_date`), para no recorrer la tabla entera cada 15 s mientras se mide. Y por `/code-review`: cada destino tiene sus gauges fijos, en lugar de un `MultiGauge` que los volvía a registrar cada 15 s (una lectura de Prometheus en ese momento perdía la serie); la antigüedad se calcula al leerla, para que no se congele si el refresco se retrasa o falla; y `refresh()` es `synchronized`, para que el planificador y un test no mezclen lecturas. `OutboxMetrics` lleva su propio `@EnableScheduling`, para no depender de que otro módulo lo active.
- [x] Hecho

### 3. Logs estructurados y perfiles (criterios 6 y 7)

- Ficheros:
  - `application.yml`: `logging.structured.format.console` vacío (texto) salvo con `LOGGING_STRUCTURED_FORMAT_CONSOLE`, y `spring.jpa.show-sql: false`.
  - `application-dev.yml`: `show-sql: true`.
  - `application-perf.yml` (nuevo): JSON (`ecs`) y `show-sql: false`, para arrancar con `dev,perf`.
  - El patrón actual con `[%X{requestId:-}]` se queda para el texto. En JSON, el MDC ya incluye `requestId`.
  - (Así quedó tras la nota de la build de abajo; el plan aprobado ponía JSON por defecto y texto en `dev`.)
- Test que lo demuestra:
  - `LoggingProfilesTest`: `show-sql` y el formato según el perfil (ninguno, `dev`, `perf` y `dev,perf`) (criterio 7);
  - `StructuredLogIntegrationTest` con `OutputCaptureExtension`: con `perf`, la línea de log de una petición es JSON válido con `requestId` igual al `X-Request-ID` de la respuesta (criterio 6). El texto con el `requestId` en el patrón ya lo comprueba `ApiExceptionHandlerTest`, que arranca sin perfil.
- Verificar: `./mvnw -Dtest='LoggingProfilesTest,StructuredLogIntegrationTest' test`
- Riesgo: si Spring Boot no permite desactivar el formato estructurado en `dev` con un valor vacío, se invierte: texto por defecto y JSON en `perf` y en el perfil del contenedor. Se anota aquí si pasa.
- Nota de la build: se invirtió. Con JSON por defecto, los tests (que arrancan sin perfil) escriben JSON y `ApiExceptionHandlerTest` busca el `requestId` en el formato de texto. Así que: texto por defecto, JSON con `perf` y con `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`, que pone Docker Compose (paso 4). `LoggingProfilesTest` carga solo la configuración, sin reiniciar el sistema de logs, y `StructuredLogIntegrationTest` cierra su contexto al terminar.
- [x] Hecho

### 4. Prometheus, exportador y Docker Compose (criterios 8, 9, 10 y 12)

- Ficheros:
  - `docker-compose.yml`:
    - `prometheus`, `grafana` y `postgres-exporter` con versión fija y el perfil `observability`. Prometheus y Grafana solo en `127.0.0.1`, y el exportador sin puertos publicados.
    - `GRAFANA_ADMIN_PASSWORD` sin valor por defecto.
    - El *healthcheck* del backend con `/actuator/health` en el 8081.
  - `Dockerfile`: lo mínimo para el *healthcheck* (por ejemplo, `curl` en la imagen final), si la imagen no trae con qué hacerlo.
  - `observability/prometheus/prometheus.yml`: lectura cada 15 s de `backend:8081` y del exportador, y el receptor de *remote write* (flag de arranque).
  - `observability/prometheus/rules.yml`: las alertas de la spec, con nivel y anotaciones de ventana, denominador y umbral propuesto.
  - `observability/prometheus/rules.test.yml`: casos de `promtool test rules` que disparan y que no disparan cada alerta.
  - `.github/workflows/ci.yml`: un paso que ejecuta `promtool check config`, `promtool check rules` y `promtool test rules` con la imagen de Prometheus.
- Test que lo demuestra: `promtool` en local y en el CI (criterios 9 y 10), `docker compose config` con y sin el perfil (criterio 8) y revisión de los puertos (criterio 12).
- Verificar: `docker run --rm -v "$PWD/observability/prometheus:/etc/prometheus" --entrypoint promtool prom/prometheus:<versión> check config /etc/prometheus/prometheus.yml` (y `check rules` y `test rules`), y `docker compose --profile observability config`.
- Nota de la build: versiones fijas `prom/prometheus:v3.5.0`, `grafana/grafana:12.1.1` y `prometheuscommunity/postgres-exporter:v0.17.1` (la de Docker Hub; `quay.io` no es accesible desde el entorno de la build). La imagen del backend ya trae `curl`, así que el `Dockerfile` no cambia. Los tests de `promtool` comparan también las anotaciones; se comprobó que fallan si se cambia un umbral. Grafana no arranca sin `GRAFANA_ADMIN_PASSWORD`: se comprueba en su `entrypoint`, porque `${VAR:?}` haría fallar todo `docker compose`, aunque no se use el perfil. El backend en Docker escribe JSON con `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`. En el CI, un job nuevo, `observability`. Tras `/code-review`: el porcentaje de 5xx no cuenta `/actuator` (las lecturas de Prometheus y el *healthcheck* lo diluían; test incluido), las alertas de conexiones de PostgreSQL filtran `job="postgres"`, y Structurizr Lite pasa al 8090 en `docs/architecture/README.md`, porque el 8081 es ahora el puerto de gestión.
- [x] Hecho

### 5. Grafana: fuente de datos y paneles (criterio 11)

- Ficheros: `observability/grafana/provisioning/datasources/prometheus.yml`, `observability/grafana/provisioning/dashboards/dashboards.yml` y tres paneles en `observability/grafana/dashboards/`: `monolith.json` (servicio), `database.json` (base de datos) y `resilience.json`. Ninguna consulta usa `or vector(0)`, y los paneles muestran "Sin datos" cuando no hay series.
- Test que lo demuestra: revisión de los JSON (ningún `vector(0)` ni ruta con ids, comprobado con `grep` en el CI junto a `promtool`) y arranque manual con capturas de los tres paneles en claro y oscuro.
- Verificar: `docker compose --profile app --profile observability up -d` y abrir `http://127.0.0.1:3000`.
- Nota de la build: el panel del monolito lleva además dos gráficas que ponen juntos el cliente y el servidor (p95 por operación de k6 frente a p95 por ruta, y peticiones por segundo), para el criterio 13. Los paneles se comprobaron con la pila arrancada: con datos en claro y oscuro, y con "Sin datos" en un intervalo sin series. Grafana no es accesible sin iniciar sesión (401).
- [x] Hecho

### 6. Prueba de humo, C4 y documentación (criterios 13 y 14)

- Ficheros:
  - `scripts/performance/smoke/smoke.js`: 10 s con 1 usuario virtual contra unas pocas rutas de lectura, con *remote write* a Prometheus. No es el kit de la #237: solo demuestra que el cliente y el servidor se ven juntos.
  - `docker-compose.yml`: el servicio `k6` (`grafana/k6` a versión fija) en el perfil `loadtest`.
  - `docs/architecture/workspace.dsl`: Prometheus, Grafana, `postgres_exporter` y k6 con el tag `Operación` (estilo propio y vistas actuales sin cambios), validado con la CLI de Structurizr.
  - `docs/development.md`: cómo levantar la observabilidad, abrir Grafana y seguir una petición por su `requestId` con `jq`.
  - `docs/deployment.md`: puerto de gestión, `GRAFANA_ADMIN_PASSWORD`, perfiles `perf`, `observability` y `loadtest`.
  - `CHANGELOG.md`, y la spec a `implementada`.
  - Issues propuestos para Fernando y José con las métricas de negocio: se los paso a Nacho para que los cree.
- Test que lo demuestra: la prueba de humo manual del criterio 13 (capturas de Grafana con k6 y Micrometer y la salida de `jq`) y `./mvnw -B verify` (criterio 14).
- Verificar: `docker compose --profile app --profile observability up -d`, `docker compose --profile loadtest run --rm k6 run /scripts/smoke/smoke.js` y `./mvnw -B verify`.
- Notas de la build:
  - **La salud no depende del correo.** En la prueba de humo, sin Mailpit, el indicador del correo de Actuator dejaba `/actuator/health` en `DOWN` (503) y el backend en `unhealthy`. Con ADR-0013 el correo es un canal secundario, así que `management.health.mail.enabled: false`. Lo cubre `HealthWithoutMailIntegrationTest` (`@Tag("regression")`), en rojo antes del cambio.
  - **k6 escribe siempre en Prometheus:** `K6_OUT=experimental-prometheus-rw` en el servicio, sin flags en el comando.
  - **C4:** los cuatro contenedores con el tag `Operación` salen solo en la vista nueva `Operacion`; las demás vistas excluyen el tag y quedan iguales (comparado con la exportación JSON de Structurizr antes y después).
  - **Prueba de humo (criterio 13):** con la pila arrancada, k6 hizo 8103 peticiones sin fallos; Prometheus leía `backend`, `postgres` y `prometheus`; el p95 de `login` era 0,60 s en k6 y 0,59 s en el servidor; y `jq` encontró por su `X-Request-ID` la línea JSON del aviso de acceso denegado del `setup()`.
  - **Entorno de la build:** `docker compose build` no funciona aquí (Maven, dentro de la imagen, no tiene salida a internet). La prueba de humo usó el `.jar` compilado fuera, montado en `eclipse-temurin:17-jre`. Con `--build` en una máquina normal no hace falta.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde (pega el resumen) y `promtool` sin errores
  - `Tests run: 1704, Failures: 0, Errors: 0, Skipped: 0` · `BUILD SUCCESS` (con `develop` integrado, tras los arreglos del `spec-verifier` y de `/code-review`)
  - `promtool check config`: 11 reglas; `promtool test rules`: `SUCCESS`
  - Con la pila arrancada otra vez: backend `healthy`, k6 con 0 % de fallos, `sli_outbox_*` por destino con la etiqueta nueva, 11 alertas cargadas e inactivas
- [x] Cada criterio de aceptación tiene su test o su prueba manual:
  - Criterios 1 a 4 → `ManagementEndpointsIntegrationTest`
  - Criterio 5 → `OutboxMetricsIntegrationTest`
  - Criterios 6 y 7 → `StructuredLogIntegrationTest`, `LoggingProfilesTest`
  - Criterios 8, 9, 10 y 12 → `promtool` (CI), `docker compose config` y revisión
  - Criterios 11 y 13 → manual con capturas
  - Criterio 14 → verify

## ¿Qué haría fallar esto?

- Que el *healthcheck* nuevo deje al backend en `unhealthy` si la imagen no tiene `curl` → se ve en el paso 4 y se añade lo mínimo a la imagen.
- Que los histogramas o el puerto de gestión choquen con algún test que arranca la aplicación con puerto fijo → los tests usan puertos aleatorios (`management.server.port=0` en el perfil de test si hace falta).
- Que otra PR cambie `docker-compose.yml` o `application.yml` a la vez → se trae `develop` y se resuelve dejando los dos cambios.
