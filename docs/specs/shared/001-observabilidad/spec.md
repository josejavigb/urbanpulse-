---
estado: implementada    # borrador | aprobada | implementada
modulo: shared          # transversal: configuración del monolito, shared y Docker Compose
rf: []                  # R4 y Q1 del reparto; DD-007
autor: Ignacio
fecha: 2026-12-06
---

# 001 · Entorno de observabilidad del monolito

Issue: #236 · ADR: [0027](../../../architecture/adrs/0027-observabilidad-y-pruebas-de-carga.md) (propuesto, en esta misma PR) · Diseño: [DD-007](../../../design-docs/DD-007-observabilidad-sli-slo.md), pasos 1 a 4 de su sección 9

## Objetivo

Que el monolito exponga sus métricas y escriba logs estructurados, y que haya un entorno reproducible (Prometheus, Grafana y `postgres_exporter`) con paneles y alertas basados en los SLI del DD-007. Es lo que necesitan el kit de k6 (#237) y los experimentos de la etapa 3 para medir la primera versión.

## Alcance

- Incluye:
  - **Métricas del monolito:** Actuator, Micrometer y el registro de Prometheus. Puerto de gestión 8081, con solo `health` y `prometheus`. Histogramas de `http.server.requests` y de `hikaricp.connections.acquire`, métricas de la JVM y de Tomcat.
  - **Métricas del registro de eventos** en `shared`: `sli_outbox_pending` y `sli_outbox_oldest_age_seconds`, por destino (cada listener).
  - **Logs:** JSON con el formato estructurado de Spring Boot con el perfil `perf` y en Docker; texto en el resto, `dev` incluido. `show-sql` solo en `dev`. El perfil `perf` para medir (`dev,perf`).
  - **Entorno, en `observability/`, con el perfil `observability` de Docker Compose:** Prometheus (con el receptor de *remote write* para k6), Grafana y `postgres_exporter` de la base de datos del monolito.
  - **Reglas de alerta** de los SLI que ya existen y **paneles** de servicio, de base de datos y de resiliencia, este último con lo que hay hoy.
  - **Docker Compose:** el *healthcheck* del backend con `/actuator/health` en el puerto de gestión.
  - **C4:** los contenedores de operación con el tag `Operación`.
  - **Documentación:** `docs/development.md` y `docs/deployment.md`.
- Fuera de alcance:
  - **El kit de k6** (fases, umbrales, muestras, `meta.json`, restauración y reposo) y el experimento 1: son la #237. Aquí solo va lo mínimo para la prueba de humo del criterio 13.
  - **`sli_failed_events_total`, `sli_outbox_auth_errors_total` y las métricas de Resilience4j:** sus fuentes no existen todavía (llegan con la base común del DD-001, #241). Sus reglas y paneles entran con ellas.
  - **Las métricas de negocio** (`incidents_created_total` e `incident_status_changes_total`): son de `incidents` (Fernando) y `lifecycle` (José), cada uno en su módulo. Se proponen como issues aparte.
  - **Los servicios nuevos y el exportador de `audit-db`:** entran con cada servicio, en la etapa 4.
  - **El panel del experimento:** k6 sobre el servidor, con el kit de la #237.
  - **Avisos a personas** (correo o chat): las alertas solo se ven en Grafana (N3).
  - **El `eventId` en los logs de los listeners:** llega con el sobre común de los eventos de la base común (#241).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test, salvo los marcados como manuales.

**Métricas**

1. Dado el monolito arrancado, cuando se pide `/actuator/prometheus` o `/actuator/health` en el puerto de gestión (8081), entonces responden `200`; en el puerto de la API (8080) responden `404`. *Integración (RQ-05).*
2. Dado el puerto de gestión, cuando se piden `/actuator/env`, `/actuator/heapdump`, `/actuator/loggers` o `/actuator/beans`, entonces responden `404`. *Integración.*
3. Dado una petición a `GET /api/v1/incidents/{id}`, cuando se leen las métricas, entonces hay buckets de `http_server_requests_seconds` con la etiqueta `uri="/api/v1/incidents/{id}"` (la plantilla, nunca el id). *Integración.*
4. Dado el monolito arrancado, cuando se leen las métricas, entonces están los buckets de `hikaricp_connections_acquire_seconds` y las métricas de la JVM (`jvm_memory_used_bytes` y `jvm_gc_memory_allocated_bytes_total`; `jvm_gc_pause_seconds` solo aparece tras la primera pausa del GC, ajuste de la build) y de Tomcat (`tomcat_threads_busy_threads`). *Integración.*
5. Dado una publicación incompleta del registro de eventos con más de 1 minuto de antigüedad, cuando se leen las métricas, entonces `sli_outbox_pending{listener="…"}` vale 1 para su destino y `sli_outbox_oldest_age_seconds` de ese destino es al menos 60. Sin publicaciones incompletas, los dos valen 0 para cada destino con publicaciones registradas. La etiqueta identifica al listener (clase, método y tipo de evento), nunca datos del evento. *Integración.*

**Logs**

6. Dado el perfil `perf`, o la variable `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` (la que pone Docker Compose al backend), cuando una petición escribe una línea de log, entonces la línea es un objeto JSON con el mensaje, el nivel y el `requestId` de la petición. Sin perfil o con `dev`, sigue en texto con el `requestId` en el patrón, como hoy. *Integración con `OutputCaptureExtension`.* (Ajuste de la build: el JSON por defecto rompía los tests que leen el log en texto, así que se aplicó la alternativa prevista en el plan.)
7. Dado ningún perfil, o el perfil `perf`, entonces `spring.jpa.show-sql` es `false`; con `dev` solo, `true`. Con `dev,perf`, `false`, porque `perf` va detrás y manda. El formato es texto sin perfil y con `dev`, y JSON (`ecs`) con `perf` o con la variable. *Test de configuración.*

**Entorno**

8. Dado `docker compose --profile app up`, entonces no arranca Prometheus, Grafana ni `postgres_exporter`. Con `--profile observability`, sí, con versiones fijas. *Manual, y `docker compose config` en el CI si cabe.*
9. Dado `observability/prometheus/prometheus.yml` y `rules.yml`, cuando se validan con `promtool check config` y `promtool check rules`, entonces no hay errores. Prometheus lee el backend (`backend:8081`) y el exportador cada 15 s y tiene activado el receptor de *remote write*. *Comando en el CI (contenedor de Prometheus).*
10. Dado las reglas de alerta, entonces hay una por cada fila del DD-007 (7.2) cuya métrica ya existe: latencia p95 del servidor, 5xx, `sli_monitoring_up`, pool de conexiones, antigüedad del registro de eventos y conexiones de PostgreSQL. Cada una tiene su nivel (advertencia o crítica) y, en sus anotaciones, la ventana, el denominador y el umbral propuesto. *`promtool test rules` con series de ejemplo.*
11. Dado Grafana con su *provisioning*, cuando arranca, entonces carga la fuente de datos de Prometheus y tres paneles: el del servicio (latencia p50/p95/p99 por ruta, peticiones/s, errores, pool, JVM y Tomcat), el de base de datos (conexiones, esperas, bloqueos, aciertos de caché y recorridos por índice frente a secuenciales) y el de resiliencia (`sli_monitoring_up` y el registro de eventos por destino). Ningún panel convierte la ausencia de datos en cero: no hay `or vector(0)`, y "Sin datos" se ve como tal. *Manual, con capturas, y revisión de los JSON.*
12. Dado Prometheus, Grafana y el exportador, entonces Prometheus y Grafana solo se publican en `127.0.0.1` (9090 y 3000), el exportador y el puerto de gestión no se publican, y Grafana no admite acceso anónimo y toma la contraseña del administrador de `GRAFANA_ADMIN_PASSWORD`, sin valor por defecto en el repositorio. *Revisión de `docker-compose.yml`, y manual.*

**Prueba de humo (criterio de cierre de la #236)**

13. Dado `--profile app --profile observability` y una prueba de humo de k6 de 10 s con 1 usuario virtual, que escribe en Prometheus por *remote write*, entonces Grafana muestra a la vez las métricas del cliente (k6) y las del servidor (Micrometer) de esas peticiones. Además, tomando el `X-Request-ID` de una respuesta, `docker compose logs backend | jq` encuentra sus líneas. *Manual, con capturas y la salida.*

**General**

14. `ModularityTests`, `OpenApiContractTest` (la API no cambia) y `./mvnw -B verify` pasan enteros. El arranque normal sin perfiles de Compose sigue igual.

## Contrato

La API REST no cambia: `/actuator` está solo en el puerto de gestión y no sale en el contrato OpenAPI.

**Configuración nueva**

| Propiedad o variable | Valor | Dónde |
|---|---|---|
| `management.server.port` | `8081` (`MANAGEMENT_PORT`; `0` en los tests) | `application.yml` |
| `management.endpoints.web.exposure.include` | `health,prometheus` | `application.yml` |
| `management.health.mail.enabled` | `false`: la salud no depende del correo, un canal secundario (ADR-0013) | `application.yml` |
| `management.metrics.distribution.percentiles-histogram` | `http.server.requests` y `hikaricp.connections.acquire` | `application.yml` |
| `server.tomcat.mbeanregistry.enabled` | `true`, para las métricas de Tomcat | `application.yml` |
| `logging.structured.format.console` | vacío (texto) por defecto; `ecs` (JSON) con `perf` o con `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` | `application.yml` y `application-perf.yml`; la variable, en `docker-compose.yml` |
| `spring.jpa.show-sql` | `false`; `true` en `dev` | `application.yml` y `application-dev.yml` |
| `GRAFANA_ADMIN_PASSWORD` | sin valor por defecto | `.env`, documentada en `docs/deployment.md` |

**Métricas propias (en `shared`)**

| Métrica | Tipo | Etiquetas | Fuente |
|---|---|---|---|
| `sli_outbox_pending` | *gauge* | `listener` | Publicaciones de `event_publication` con `completion_date` nula, por `listener_id` |
| `sli_outbox_oldest_age_seconds` | *gauge* | `listener` | Segundos desde la `publication_date` más antigua sin completar, por `listener_id`; 0 si no hay |

Se leen cada 15 s, con su propio planificador, con una consulta agregada (`group by listener_id`) que solo lee las publicaciones sin completar (las completadas no se borran y no se recorren). Cada destino tiene sus dos gauges fijos, y la antigüedad se calcula al leerla Prometheus: si un refresco se retrasa o falla, sigue creciendo. La etiqueta `listener` es la clase, el método y el tipo de evento, sin paquetes ni datos del evento: `NotificationListener.on(CommentAdded)`. Si dos `listener_id` dieran la misma etiqueta, se suman los pendientes y se toma la mayor antigüedad.

## Eventos (ADR-0004)

No publica ni consume eventos: solo lee `event_publication`.

## Datos (ADR-0005)

Sin migraciones. `event_publication` ya existe (ADR-0004). Prometheus guarda sus series en su volumen durante 15 días, y Grafana guarda su estado en el suyo, con los paneles en el repositorio.

## Impacto en otros módulos

- **`shared` (Nacho):** las métricas del registro de eventos.
- **Configuración común (`application*.yml`, `pom.xml`, `docker-compose.yml`, `Dockerfile` si hace falta):** las dependencias de Actuator y del registro de Prometheus, el puerto de gestión, los logs y el perfil `perf`.
- **Todos:** quien arranque el backend sin el perfil `dev` deja de ver las consultas SQL. En Docker, el backend sigue con `dev` y los logs pasan a JSON por la variable; para medir se arranca con `dev,perf`.
- **Fernando y José:** las métricas de negocio quedan para sus módulos, como issues aparte.
- **Juanjo y Javi:** el panel y el *remote write* son los que usarán sus experimentos (#237).

## Supuestos

- `[CONFIRMADO]` Las decisiones de diseño son las del DD-007, validado el 1 de diciembre, y las recoge el ADR-0027.
- `[INFERIDO]` La carpeta de specs transversales es `docs/specs/shared/`, porque lo que cambia es de P1 (`shared` y la configuración común).
- `[INFERIDO]` El formato JSON es `ecs` (Elastic Common Schema), uno de los que trae Spring Boot. Cualquiera de los tres vale para `jq`.
- `[CONFIRMADO]` Por defecto los logs siguen en texto, para no cambiar los tests ni el desarrollo local. El JSON lo activan el perfil `perf` y la variable `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`, que pone Docker Compose y que tendrá que poner el despliegue (ajuste de la build, alternativa prevista en el plan).

## Preguntas abiertas

Ninguna.
