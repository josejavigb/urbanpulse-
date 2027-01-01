---
status: accepted
date: 2026-12-08
---

# Observar los servicios con Actuator, Micrometer, Prometheus y Grafana, y medir con k6

Derivado del [DD-007](../../design-docs/DD-007-observabilidad-sli-slo.md) (6.1 a 6.5, 7.2, 7.5, 7.6 y sección 8), validado el 1 de diciembre. Se aplica a todos los servicios de [ADR-0022](0022-separar-auditoria-y-datos-externos-en-servicios.md).

## Contexto

- La segunda iteración pide un entorno de observabilidad con k6, Micrometer, logs estructurados, Prometheus y Grafana (R4), SLI y SLO con alertas (Q1) y cuatro experimentos de carga (Q3 a Q6).
- Hoy el monolito no tiene Actuator, Micrometer ni Prometheus en el `pom.xml`. Los logs son texto, con el `requestId` en el patrón, y `show-sql` está activado para todos.
- Atributos de calidad medibles (DD-007, sección 4):
  - **RQ-01:** con los perfiles `app` y `observability`, los paneles muestran datos de cada servicio.
  - **RQ-03:** cada SLO se comprueba con un umbral de k6. Los SLO son propuestas (por ejemplo, lecturas con p95 ≤ 500 ms) hasta que los confirme la línea base.
  - **RQ-04:** las líneas de log de una petición se encuentran por su `requestId`.
  - **RQ-05:** `/actuator/*` no responde en el puerto de la API (8080).
  - **RQ-06:** los histogramas y los logs no cambian el p95 más que el rango entre repeticiones.
- Restricciones: sin Spring Security (ADR-0007 rechazado), la solución más sencilla que cumpla y sin trazas distribuidas ni Loki en esta iteración (N3).

## Opciones consideradas

**Cómo se exponen las métricas (DD-007, 6.1)**

1. **Puerto de gestión aparte** que no se publica fuera de Docker.
2. El mismo puerto que la API, con un filtro propio que pida un token. Es código de seguridad nuevo, y un error expone las métricas.
3. Actuator solo con un perfil. Se mide una aplicación distinta de la que se usa.

**Logs (6.2)**

1. **El formato estructurado que trae Spring Boot**, sin librerías.
2. `logstash-logback-encoder` con un `logback-spring.xml` propio. Lo mismo, con una librería y un fichero más.
3. Seguir con texto plano. No cumple "logs estructurados".

**Métricas de k6 (6.3) y su ejecución (6.4)**

1. Solo el resumen final de k6. No muestra la evolución en el tiempo, que es lo que importa en los experimentos 2 y 3.
2. **k6 escribe en Prometheus (*remote write*) y además guarda su resumen**, con la imagen oficial a versión fija.
3. k6 escribe en InfluxDB. Una base de datos más, solo para k6.

**PostgreSQL por dentro (6.5)**

1. Solo el pool de conexiones y `pg_stat_statements` al terminar. No se ve en el tiempo qué pasa dentro de la base de datos.
2. **`postgres_exporter`** sobre las vistas `pg_stat_*`.

## Decisión

Las opciones en negrita.

- **Métricas en cada servicio:** Spring Boot Actuator y Micrometer con el registro de Prometheus (`micrometer-registry-prometheus`).
  - Histogramas de `http.server.requests` y de `hikaricp.connections.acquire`.
  - Métricas de la JVM y de Tomcat.
  - Las propias de la plataforma, en `shared`: publicaciones pendientes del registro de eventos y antigüedad de la más antigua, por destino.
  - Las etiquetas usan la ruta como plantilla (`/api/v1/incidents/{id}`), nunca ids, correos ni ubicaciones.
- **Puerto de gestión** (`management.server.port`, 8081): solo en la red interna de Docker, sin publicar. Expone únicamente `health` y `prometheus`; nada de `env`, `heapdump`, `loggers` ni `beans`. `/actuator/health` también va ahí, y Docker Compose lo usa en el *healthcheck* del backend.
- **Logs:** el formato estructurado de Spring Boot (`logging.structured.format.console`), con el `requestId` del MDC.
  - JSON en Docker y en las mediciones, y texto en el perfil `dev` local.
  - En los listeners del registro de eventos, también el `eventId`, cuando llegue con la base común del DD-001 (#241).
  - Nunca el UUID de la incidencia, ubicaciones ni datos de personas (DD-001, 7.5).
  - `show-sql` solo en `dev`.
  - Perfil de medición `perf`: se arranca como `dev,perf`, para conservar los usuarios de ejemplo de `dev` sin `show-sql` y con los logs en JSON.
- **Prometheus y Grafana** en el perfil `observability` de Docker Compose, con versión fija y la configuración versionada en `observability/`:
  - lectura cada 15 s;
  - las alertas como reglas de Prometheus, que se ven en Grafana sin avisar a nadie;
  - los paneles y la fuente de datos cargados al arrancar (*provisioning*), nunca creados a mano;
  - Prometheus con el receptor de *remote write* activado;
  - publicados solo en `127.0.0.1` (9090 y 3000); Grafana sin acceso anónimo y con la contraseña del administrador en una variable de entorno, sin valor por defecto.
- **`postgres_exporter`** (versión fija), uno por base de datos observada, en el perfil `observability`: al menos la del monolito y, para el panel de auditoría, `audit-db` (DD-003).
- **k6:** la imagen `grafana/k6` con versión fija, en el perfil `loadtest`. Escribe en Prometheus por *remote write* y guarda su resumen JSON y las muestras en bruto. El resumen es la fuente de los percentiles del informe. El kit vive en `scripts/performance/`.
- **Sin cachés** salvo que una medición lo justifique (con su ADR), y **sin trazas distribuidas ni Loki**: una petición se sigue por `X-Request-ID` con `docker compose logs | jq`.
  - *(27 de diciembre de 2026)* El [ADR-0032](0032-guardar-en-cache-el-tiempo-en-cada-estado.md) añade la primera, solo para un indicador del servicio de auditoría (60 s) y con su medición. La regla no cambia para lo demás.
  - *(28 de diciembre de 2026)* El [ADR-0033](0033-guardar-en-cache-los-indicadores-del-panel.md) añade la segunda, en el monolito, para los indicadores del panel sin límite de departamento (30 s), también con su medición.
- **C4:** Prometheus, Grafana, `postgres_exporter` y k6 se dibujan con el tag `Operación`: son herramientas de operación, no parte de la aplicación.

## Consecuencias

- (+) Métricas del cliente, del servidor y de la base de datos en el mismo eje de tiempo, sin tocar el código de los módulos.
- (+) Métricas cerradas sin Spring Security: el puerto de gestión no sale de la red interna.
- (+) El arranque normal no cambia: nada de esto se levanta sin `--profile observability` o `--profile loadtest`.
- (−) Dos dependencias nuevas en cada servicio (Actuator y el registro de Prometheus) y cuatro contenedores de operación.
- (−) Los logs en JSON se leen peor a simple vista; en `dev` siguen en texto.
- (−) Quien arranque sin el perfil `dev` deja de ver las consultas SQL.
- (−) Si k6 corre en la misma máquina que la aplicación, compiten por la CPU: se limita la CPU de cada contenedor y se dice en el informe (R-1 del DD-007).
- Criterio para revisar la decisión: si el experimento 1 muestra que los histogramas o los logs en JSON cambian el p95 más que el rango entre repeticiones (RQ-06), se reducen; si hace falta seguir peticiones entre servicios más allá del `requestId`, se propone el trazado distribuido con un ADR nuevo.

## Verificación

- **RQ-05:** test de integración: `/actuator/prometheus` responde en el puerto de gestión y no en el 8080.
- **RQ-04:** test: con el perfil `perf`, una línea de log de una petición es JSON y lleva el `requestId`.
- **RQ-01:** con `docker compose --profile app --profile observability up`, los paneles muestran datos del monolito y de su base de datos, y distinguen la ausencia de datos del cero.
- **RQ-06:** la comparación del experimento 1 con y sin histogramas y `show-sql`.
- **C4:** los contenedores de operación están en `workspace.dsl` con el tag `Operación`.
