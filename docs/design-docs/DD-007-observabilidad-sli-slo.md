# DD-007 — Observabilidad, SLI y SLO

| Metadato | Valor |
|---|---|
| Estado | En revisión (validado por el profesor el 1 de diciembre; faltan los ADR derivados) |
| Autoría | Nacho |
| Fecha / última revisión | 2026-11-26 / 2026-12-08 |
| Iteración | Segunda iteración: poder medir los atributos de calidad de la aplicación y fijar los objetivos que se comprueban en la práctica de k6 |
| Revisores | José y Juanjo; validado por el profesor en la sesión del 1 de diciembre (versión preliminar entregada en el Campus Virtual el 30 de noviembre) |
| Enlaces | Issue #217 · PR #220 · [Reparto de los DD](README.md) · [Reparto del trabajo](../reparto.md) (Q1, Q2, Q3, Q8 y R4) · [DD-001](DD-001-arquitectura-segunda-iteracion.md) · ADR [0001](../architecture/adrs/0001-arquitectura-base-y-stack-tecnologico.md), [0011](../architecture/adrs/0011-estrategia-de-pruebas-y-ci.md) |

> Cómo leerlo: **[Hecho]** es algo comprobado en el código, en el enunciado o en el temario; **[Propuesta]** es lo que proponemos. **Todos los SLI, SLO y umbrales de alerta de este documento son propuestas.** Este DD se entrega antes de ejecutar ninguna prueba de carga, así que ningún valor está medido. Se toman como punto de partida y la línea base del experimento 1 los confirma o los corrige (sección 11, H-1).

## 1. Resumen ejecutivo

El profesor pide un entorno de observabilidad con k6, Micrometer, logs estructurados, Prometheus y Grafana para evaluar los atributos de calidad. Hoy la aplicación no expone ninguna métrica y no tiene objetivos de rendimiento escritos.

Proponemos:
- **Spring Boot Actuator con Micrometer** en cada servicio, expuesto en **un puerto de gestión que solo se ve dentro de la red de Docker**;
- **logs en JSON** con el formato estructurado que ya trae Spring Boot;
- **Prometheus y Grafana** en un perfil de Docker Compose aparte, con los paneles guardados en el repositorio;
- que **k6 envíe sus métricas al mismo Prometheus**, para ver en el mismo panel lo que ve el cliente y lo que pasa dentro;
- unos **SLI y SLO por tipo de operación**, que son una propuesta hasta que la línea base los confirme.

La razón principal: casi todo viene con Spring Boot y no hay que tocar el código de los módulos. El riesgo principal es medir en portátiles, donde la propia máquina mete ruido. Por eso se repite cada prueba tres veces y se fija el entorno.

## 2. Contexto y problema

**Situación actual verificable** **[Hecho]**

- **No hay métricas.** El `pom.xml` no tiene Actuator, Micrometer ni Prometheus. No hay ningún objetivo de rendimiento escrito: `docs/architecture.md` nombra los atributos de calidad, pero sin umbrales.
- **Hay trazabilidad por petición.** `RequestIdFilter` (`shared/web`) pone la cabecera `X-Request-ID` en cada respuesta y el identificador en el MDC. `logging.pattern.level` lo añade a cada línea de log (spec `identity/002`).
- **Los logs no son estructurados:** texto plano con el patrón por defecto de Spring Boot.
- **`spring.jpa.show-sql: true` con `format_sql`** en `application.yml`, para todos los perfiles. Cada consulta se escribe en la salida estándar, lo que estorba en los logs y añade coste en una prueba de carga.
- **Sin Spring Security** (ADR-0001; ADR-0007 rechazado). Si se añade Actuator, nada protege sus rutas: no se puede dejar `/actuator` abierto en el puerto de la API.
- **El pool de conexiones** es HikariCP con la configuración por defecto de Spring Boot (10 conexiones). No hay ajuste propio.
- **Docker Compose** publica PostgreSQL (5432), el backend (8080), el frontend (5173) y Mailpit. El backend del perfil `app` arranca con el perfil de Spring `dev`.
- **Pruebas de carga:** las PR #183 y #185 de Juanjo, aún abiertas, preparan en `scripts/performance/block2/` los escenarios de los experimentos 2 y 3 y el análisis de resultados. Quedan a la espera de un kit común (inicio de sesión, ejecución, salida). No hay ningún script de k6 ejecutable.
- **Lo que pide el temario** (documento de SLI, SLO y SLA): latencia por percentiles (p50, p95 y p99), nunca por media; disponibilidad en "nueves"; presupuesto de error; y alertas de advertencia y críticas. Sus ejemplos son p50 ≤ 200 ms y p95 ≤ 800 ms para las peticiones HTTP, p50 ≤ 80 ms para las consultas a PostgreSQL, y una alerta crítica si el p95 pasa de 3 s durante 2 min.
- **Lo que pide la práctica de k6:**
  - cuatro experimentos: línea base, capacidad, pico de incidencias, y lectura y escritura o volumen de datos;
  - repetir cada configuración al menos tres veces;
  - representar la variabilidad;
  - explicar `dropped_iterations`.

**Problema**

- Sin métricas del servidor, k6 solo dice cuánto tarda una petición, no por qué: si el tiempo se va en la base de datos, en esperar una conexión libre del pool o en la JVM.
- Sin SLO escritos, los experimentos 2 y 3 no pueden decir cuándo el sistema "deja de cumplir sus objetivos", que es justo lo que pide la práctica.
- Con la segunda iteración habrá tres servicios (DD-001). Si cada uno mide a su manera, no se pueden comparar ni seguir una petición entre ellos.

**Motivación**

La etapa 3 del reparto (métricas y atributos de calidad) depende de esto. El kit de k6 es lo primero que necesitan Juanjo (experimento 2), Javi (experimento 3) y José y Fernando (experimento 4).

## 3. Objetivos, no objetivos y alcance

**Objetivos**

- O1. Saber, para cada operación de la API, **cuánto tarda (p50, p95 y p99), cuántas peticiones atiende por segundo y cuántas fallan**, desde el cliente (k6) y desde el servidor (Micrometer).
- O2. Poder explicar **dónde se va el tiempo**: base de datos, pool de conexiones, hilos de Tomcat o JVM.
- O3. Tener **SLO escritos por tipo de operación**, con alertas de advertencia y críticas, que sirvan de criterio de aprobado en los experimentos.
- O4. Seguir una petición en **los logs de todos los servicios** con su `X-Request-ID`, y un evento con su `eventId`. Los logs no llevan el UUID de la incidencia ni datos de personas (regla común del DD-001, 7.5).
- O5. Que cualquiera del equipo pueda **lanzar un experimento con un solo comando** y obtener resultados comparables (mismo kit, mismos datos, tres repeticiones).

**No objetivos**

- N1. **No hay trazas distribuidas** (OpenTelemetry, Zipkin o Jaeger). Con el `X-Request-ID` propagado (DD-001) basta para seguir una petición entre tres servicios. Se reconsidera si no basta.
- N2. **No hay centralización de logs en Grafana** (Loki) en esta iteración. Los logs se consultan con `docker compose logs` y `jq` (Q-1, decidida: Loki queda como mejora opcional al final, con su ADR).
- N3. **No hay avisos a nadie** (correo, Slack o guardias). Las alertas se ven en Grafana y Prometheus; no hay nadie de guardia.
- N4. **No hay SLA:** no hay clientes externos ni penalizaciones, como explica el temario.
- N5. **No hay observabilidad de AWS** (CloudWatch). Se decide al desplegar.
- N6. **No hay cachés** (Redis, Caffeine ni cachés HTTP) en esta iteración. Como dice el temario, una caché solo se añade si una medición lo justifica. Si los experimentos señalan una lectura cara y repetida (por ejemplo, los indicadores del panel o los catálogos), se propone con su ADR y se mide antes y después: aciertos, p95 y p99, carga de la base de datos y evicciones.
  - *(27 de diciembre de 2026)* Primera caché: el tiempo en cada estado, en el servicio de auditoría, 60 s. La medición la justifica, porque con cuatro consultas a la vez su p95 pasa de 500 ms en la base de datos. La decisión, en el [ADR-0032](../architecture/adrs/0032-guardar-en-cache-el-tiempo-en-cada-estado.md), y las cifras de antes y después, en su [medición](../specs/lifecycle/025-cache-de-indicadores/medicion.md).
  - *(28 de diciembre de 2026)* Segunda caché: los indicadores del panel, en el monolito, 30 s y solo para el operador y el administrador sin filtro de departamento, porque sin ella no cumplen los 500 ms. La medición y la decisión, en el [ADR-0033](../architecture/adrs/0033-guardar-en-cache-los-indicadores-del-panel.md). Lo demás sigue sin caché.

**Dentro del alcance:** métricas, logs y alertas del monolito y de los dos servicios nuevos; el entorno de Prometheus y Grafana; los SLI y SLO; el kit común de k6; y el experimento 1.

**Fuera del alcance:** el diseño de los experimentos 2, 3 y 4 (cada responsable en su spec, con este kit) y las pruebas de resiliencia de cada servicio (Q7, en su DD).

## 4. Requisitos y drivers arquitectónicos

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| RQ-01 | Calidad (observabilidad) | Entorno que combine k6, Micrometer, logs estructurados, Prometheus y Grafana (enunciado) | Con `docker compose --profile app --profile observability up`, Grafana muestra latencia, errores y peticiones por segundo de cada servicio, y las métricas de k6 de la última prueba | Alta |
| RQ-02 | Calidad (rendimiento) | Caracterizar cada operación con poca carga (experimento 1) | Tabla de p50, p95, p99, peticiones/s y errores por operación, con la mediana y el rango de tres repeticiones | Alta |
| RQ-03 | Calidad (rendimiento) | Saber cuándo el sistema deja de cumplir sus objetivos (experimentos 2 y 3) | SLO escritos por operación (sección 7.2), que el kit usa como umbrales (`thresholds`) de k6 | Alta |
| RQ-04 | Calidad (trazabilidad) | Seguir una petición en los logs de varios servicios | Dado un `X-Request-ID`, aparecen todas sus líneas en los logs JSON de los servicios por los que pasó | Media |
| RQ-05 | Calidad (seguridad) | Las métricas no deben quedar expuestas a cualquiera | Desde fuera de la red de Docker, `/actuator/*` no responde en ningún puerto publicado. Test de integración | Alta |
| RQ-06 | Calidad (rendimiento) | Medir no debe cambiar lo medido de forma apreciable | Las mediciones usan el perfil `perf`: sin `show-sql` y con logs JSON. Coste del registro de métricas comparado en el experimento 1, con y sin histogramas (H-2) | Media |
| RC-01 | Restricción | La solución más sencilla que cumpla (enunciado). Tecnología nueva con ADR (AGENTS.md) | Un ADR de observabilidad y pruebas de carga. Solo librerías de Spring Boot y Micrometer en el código | Alta |
| RC-02 | Restricción | Sin Spring Security (ADR-0007 rechazado) | La protección de `/actuator` no usa Spring Security | Alta |
| RC-03 | Restricción | Mediciones en portátiles del equipo, no en la nube, hasta el final | Entorno y máquina descritos en cada informe. Tres repeticiones | Alta |

## 5. Arquitectura actual y dependencias

- **C4 Contenedores:** [`workspace.dsl`](../architecture/workspace.dsl). Hoy no hay ningún contenedor de observabilidad. Con el DD-001 habrá tres servicios Spring Boot.
- **Flujo actual de medición:** no existe. Los tiempos se ven a mano en el navegador o en Swagger.
- **Dependencias:**
  - el kit de k6 necesita usuarios de cada rol, que ya crea el perfil `dev`, y una base de datos precargada, que viene de la carga por SQL del experimento 4 (José; D4 del reparto);
  - los escenarios de Juanjo (#183, #185) se apoyan en el kit.

## 6. Alternativas consideradas

### 6.1. Cómo se exponen las métricas sin dejarlas abiertas

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | **Puerto de gestión aparte** (`management.server.port`, por ejemplo 8081) que no se publica fuera de Docker. Prometheus lo lee por la red interna | Una línea de configuración. No toca el código. Fuera de Docker no se ve. En AWS, lo mismo con la red privada | Para mirarlo a mano desde el portátil hay que entrar al contenedor o publicar el puerto en local |
| B | Mismo puerto que la API, con un filtro propio que exige un token para `/actuator` | Un solo puerto | Código de seguridad nuevo que mantener, sin Spring Security. Un error en el filtro expone las métricas |
| C | Activar Actuator solo con un perfil (`observability`) | No existe en el arranque normal | Se mide una aplicación distinta de la que se usa. Si alguien activa el perfil en el puerto público, queda expuesto |

**Elección propuesta:** **A.** `/actuator/health` se queda también en el puerto de gestión. Docker Compose lo usa para `depends_on` (DD-001, 7.4).

### 6.2. Logs estructurados

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | **Formato estructurado de Spring Boot** (`logging.structured.format.console`, por ejemplo `ecs` o `logstash`), con el MDC (`requestId`) incluido | Viene con Spring Boot desde la 3.4: sin librerías nuevas. Un JSON por línea, fácil de filtrar con `jq` | Menos legible a simple vista en desarrollo. Se puede dejar el texto en el perfil `dev` |
| B | `logstash-logback-encoder` con un `logback-spring.xml` propio | Muy configurable | Librería y fichero nuevos para lo mismo que A |
| C | Seguir con texto plano | Nada que hacer | No cumple "logs estructurados" |

**Elección propuesta:** **A.**

- **Formato:** JSON en Docker y en las mediciones, y texto en el perfil `dev` local.
- **Qué lleva cada línea:** el `requestId` y, en los listeners del registro de eventos, el `eventId`, los dos en el MDC. Nunca el UUID de la incidencia, ubicaciones ni datos de personas (DD-001, 7.5).
- **Perfil de medición `perf`:** hoy el backend de Docker arranca con `dev`, que trae los usuarios de ejemplo pero también `show-sql`. Por eso las mediciones arrancan con los perfiles **`dev,perf`**: `dev` conserva los usuarios y `perf`, que va detrás y manda, quita `show-sql` y pone los logs en JSON. Así la medición tiene los usuarios que necesita y no paga el coste de escribir cada consulta.

### 6.3. Cómo llegan las métricas de k6 a Grafana

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | Solo el **resumen final de k6** (JSON con `handleSummary`) | Lo más sencillo | No se ve la evolución en el tiempo, que es lo que importa en los experimentos 2 y 3 (degradación, pico y recuperación) |
| B | **k6 escribe en Prometheus** (salida *remote write*) además del resumen | Las métricas del cliente y del servidor en el mismo panel y en el mismo eje de tiempo. Sin base de datos nueva | Hay que activar el receptor de *remote write* en Prometheus. k6 calcula los percentiles por su lado (H-3) |
| C | k6 escribe en InfluxDB | Es la integración clásica de k6 con Grafana | Una base de datos más, solo para k6 |

**Elección propuesta:** **B,** con el resumen JSON de A para las tablas del informe. El resumen es la fuente de los p50, p95 y p99 que se informan. Prometheus sirve para ver la evolución en el tiempo.

### 6.4. Cómo se ejecuta k6

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | Cada uno con k6 instalado en su máquina | Nada que montar | Versiones distintas. Resultados menos comparables |
| B | **Imagen oficial `grafana/k6` con versión fija**, lanzada con Docker Compose (perfil `loadtest`) y el kit montado como volumen | La misma versión para todos y en el CI. Llega a los servicios por la red de Docker | Si k6 corre en la misma máquina que la aplicación, compiten por la CPU (R-1) |

**Elección propuesta:** **B.** La máquina de medición se decide en la etapa 3. Si se puede, k6 corre en otra máquina distinta de la aplicación; si no, se limita la CPU de cada contenedor y se dice en el informe.

### 6.5. Cómo se observa PostgreSQL por dentro

El temario enlaza un [mapa de la observabilidad de PostgreSQL](https://github.com/meob/pg-observability-map) que relaciona cada parte interna de la base de datos con la vista que la mide.

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | Solo desde la aplicación (el pool de conexiones) y `pg_stat_statements` consultado al terminar cada repetición | Nada que añadir | No se ve en el tiempo qué pasa dentro de la base de datos durante la carga: esperas, bloqueos, aciertos de su caché o si las consultas usan los índices |
| B | **`postgres_exporter`** (exportador oficial de la comunidad de Prometheus) leyendo las vistas `pg_stat_*`, con un panel de base de datos en Grafana | Las métricas de la base de datos en el mismo eje de tiempo que las de k6 y las de la aplicación. Muy útil para el experimento 4: recorridos secuenciales frente a recorridos por índice, antes y después de añadir índices | Un contenedor más en el perfil `observability` |

**Elección propuesta:** **B.** Hay un exportador para cada base de datos que se quiera observar; en las mediciones, al menos la del monolito, que es la que se carga. Las vistas que se usan, y para qué, están en la tabla de SLI (7.2).

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** sin cambios.
- **Contenedores (L2):** aparecen Prometheus, Grafana, `postgres_exporter` y k6, en sus perfiles de Docker Compose. No forman parte de la aplicación: son herramientas de operación. En `workspace.dsl` se dibujan con un tag `Operación`, en el hito H4.

```mermaid
flowchart LR
    K6[k6<br/>perfil loadtest] -->|peticiones HTTP| M[Monolito :8080]
    K6 -->|peticiones HTTP| A[Auditoría]
    K6 -->|peticiones HTTP| E[Datos externos]
    K6 -->|remote write| P[Prometheus<br/>perfil observability]
    P -->|lee /actuator/prometheus<br/>puerto de gestión, red interna| M
    P -->|lee| A
    P -->|lee| E
    G[Grafana<br/>perfil observability] -->|consulta| P
    X[postgres_exporter<br/>perfil observability] -->|lee vistas pg_stat_*| DB[(PostgreSQL del monolito)]
    P -->|lee| X
    M -.->|logs JSON en stdout| L[docker compose logs + jq]
    A -.-> L
    E -.-> L
```

### 7.2. Interfaces y contratos: SLI, SLO y alertas

> **Importante: todo lo de esta sección es una propuesta.** Este DD se entrega antes de ejecutar ninguna prueba, así que ningún SLI, SLO ni umbral de alerta está medido todavía. Qué se mide (SLI), qué objetivo se fija (SLO) y cuándo salta una alerta se confirmarán o corregirán con la línea base del experimento 1. Si un valor cambia, se registra en la sección 12 con el motivo y la medición que lo justifica, y el kit de k6 usa el valor corregido.

**Operaciones que se miden** (los nombres son la etiqueta `operation` de k6)

| Tipo | Operación | Ruta |
|---|---|---|
| Lectura | `incident_detail` | `GET /api/v1/incidents/{id}` |
| Lectura | `my_incidents` | `GET /api/v1/incidents?reporter=me` |
| Lectura | `staff_inbox` | `GET /api/v1/search/incidents` |
| Lectura | `incident_map` | `GET /api/v1/search/map-incidents`, cuando entre la #181 |
| Lectura | `notifications` | `GET /api/v1/notifications` |
| Escritura | `create_incident` | `POST /api/v1/incidents`, sin adjuntos |
| Escritura | `validate_incident` | `POST /api/v1/incidents/{id}:validate` |
| Autenticación | `login` | `POST /api/v1/auth/login` |

El inicio de sesión va aparte porque BCrypt es lento a propósito. Si se mezclara con el resto, falsearía las latencias.

En k6, `setup()` se ejecuta **una vez por prueba**, no por usuario virtual:
- inicia sesión una vez con cada cuenta de prueba (un conjunto de ciudadanos y de operadores de la base de referencia, que pueden entrar con la contraseña del perfil `dev`; 7.3) y devuelve sus tokens;
- cada usuario virtual toma el suyo según su número (`__VU`);
- el token dura 1 h y ninguna prueba dura tanto: el kit rechaza una ejecución de más de 50 minutos. Si un experimento lo necesitase, el kit renovaría el token antes de que caduque, con la etiqueta `operation=setup`, fuera de las operaciones medidas (spec `shared/002`, decisión 4).

**SLI** **[Propuesta]**

| SLI | Qué mide | De dónde sale |
|---|---|---|
| `sli_http_latency_p50/p95/p99` por operación | Tiempo de respuesta que ve el cliente | k6 (`http_req_duration`, por la etiqueta `operation`) |
| `sli_server_latency_p95` por ruta | Tiempo dentro del servidor, sin la red | Micrometer (`http.server.requests`, con histograma, por `uri`) |
| `sli_error_rate` | Porcentaje de respuestas 5xx o sin respuesta (error de red o tiempo agotado) sobre el total. Por defecto, `http_req_failed` de k6 cuenta también los 4xx; el kit lo evita declarando como esperadas las respuestas de 200 a 499 (`http.setResponseCallback(http.expectedStatuses({ min: 200, max: 499 }))`). Así esta tasa es solo de 5xx y de red, y las respuestas no esperadas de cada operación van a `sli_functional_failures` | k6 (`http_req_failed`, con esa clasificación) y Micrometer (`status`) |
| `sli_functional_failures` | Respuestas que no son las esperadas para esa operación y ese caso. Por ejemplo, un `409` o un `422` en un alta que debía ser válida. Cada operación declara sus respuestas esperadas en el kit; nada se da por bueno en bloque | k6 (`checks` por operación, aparte de `http_req_failed`) |
| `sli_throughput` | Peticiones por segundo completadas | k6 (`http_reqs`) |
| `sli_availability` | Disponibilidad de la API: peticiones sin 5xx ni error de red sobre el total | k6 en los experimentos; Micrometer en el servidor |
| `sli_monitoring_up` | Si Prometheus puede leer las métricas del servicio. **No es la disponibilidad de la API:** una API que falla puede seguir exponiendo métricas | Prometheus (`up`) |
| `sli_db_pool_pending` y `sli_db_pool_acquire_p95` | Peticiones esperando una conexión del pool y cuánto esperan (p95, con su histograma activado) | Micrometer (`hikaricp.connections.pending` y `hikaricp.connections.acquire`) |
| Diagnóstico de consultas (no es un SLI) | Tiempo medio y total, y número de llamadas, de cada consulta en PostgreSQL. Sirve para encontrar las consultas caras (experimento 4), **no para un percentil**: `pg_stat_statements` solo da agregados | `pg_stat_statements`, consultado al terminar cada repetición (H-4) |
| `sli_jvm` | CPU, memoria, GC e hilos ocupados de Tomcat | Micrometer (JVM y Tomcat) |
| `sli_pg_*`: conexiones, esperas y bloqueos | Conexiones activas y en espera, y por qué esperan; bloqueos entre transacciones | `postgres_exporter` (`pg_stat_activity`, `pg_locks`) |
| `sli_pg_cache_hit_ratio` | Porcentaje de lecturas que PostgreSQL resuelve desde su memoria (*buffer cache*) sin ir a disco | `postgres_exporter` (`pg_stat_database`) |
| `sli_pg_seq_vs_idx_scans` | Recorridos secuenciales frente a recorridos por índice, por tabla. Es la medida clave del experimento 4 antes y después de los índices | `postgres_exporter` (`pg_stat_user_tables` y `pg_stat_user_indexes`) |
| `sli_resilience_*` | Estado de cada *Circuit Breaker* (cerrado, abierto o semiabierto), reintentos, y rechazos del *Rate Limiter* y del *Bulkhead* si se llegan a usar (DD-001) | Métricas de Resilience4j por Micrometer |
| `sli_outbox_pending` y `sli_outbox_oldest_age_seconds` | Por destino (cada listener del registro de eventos: auditoría, contexto, duplicados…): cuántas publicaciones hay incompletas y **cuánto lleva esperando la más antigua** | Métricas propias en `shared`, leídas de `event_publication` |
| `sli_failed_events_total` | Eventos que otro servicio rechazó de forma definitiva, por destino (tabla de eventos fallidos del DD-001) | Métrica propia en `shared` |
| `sli_outbox_auth_errors_total` | Rechazos por la clave de servicio (`401`/`403`), que el DD-001 trata como error de configuración | Métrica propia en `shared` |
| Métricas de negocio | Incidencias creadas (`incidents_created_total`) y cambios de estado por estado de destino (`incident_status_changes_total`) | Micrometer, en `incidents` (Fernando) y `lifecycle` (José) |

**SLO** **[Propuesta]**

Punto de partida: los ejemplos del temario (p50 ≤ 200 ms y p95 ≤ 800 ms en HTTP). Se ajustan por tipo de operación y, tras la línea base, por operación. Todas son **hipótesis** que confirma o corrige el experimento 1.

| SLO | Objetivo |
|---|---|
| Lecturas | p50 ≤ 200 ms, p95 ≤ 500 ms, p99 ≤ 1 s |
| Mapa | p50 ≤ 300 ms, p95 ≤ 800 ms, p99 ≤ 1,5 s (devuelve hasta 1.000 incidencias, #181). No hereda los de las lecturas: tiene los suyos |
| Escrituras | p50 ≤ 300 ms, p95 ≤ 800 ms, p99 ≤ 1,5 s |
| Inicio de sesión | p50 ≤ 400 ms, p95 ≤ 800 ms, p99 ≤ 1,5 s |
| Errores | `sli_error_rate` < 1 % en cada ventana de medida; 0 % en la línea base |
| Fallos funcionales | `sli_functional_failures` = 0 en la línea base. En los demás experimentos se informan aparte, no se mezclan con los errores HTTP |
| Base de datos | `sli_db_pool_acquire_p95` ≤ 50 ms y sin peticiones esperando conexión en la línea base. El ejemplo del temario (p50 de las consultas ≤ 80 ms) no se puede verificar con `pg_stat_statements`, así que no se usa como SLO (Q-5, decidida) |
| Disponibilidad | `sli_availability` ≥ 99,5 % mensual cuando esté desplegada (unas 3 h 40 min al mes). Presupuesto de error: 0,5 %. En local solo se informa, no se exige |
| Auditoría y contexto | Con los servicios en pie, `sli_outbox_oldest_age_seconds` < 60 s en cada destino |

**Cómo se aplican los SLO según el experimento**

- **Línea base (experimento 1):** 10 usuarios virtuales y la base de datos de referencia. Cada operación debe cumplir sus SLO en la fase de medida de cada repetición.
- **Capacidad (experimento 2):** cada nivel de carga se evalúa por separado, con sus propias muestras. Se informan **dos puntos distintos**:
  - **Inicio de la degradación:** el primer nivel en que la latencia o los errores empeoran respecto a la línea base más de lo que fije la política de comparación. Esa política es relativa a la línea base y configurable (por ejemplo, un porcentaje sobre su p95); sus valores se fijan en la spec del experimento 2. Puede ocurrir antes de incumplir ningún SLO.
  - **Capacidad:** el último nivel en que se cumplen todos los SLO en las tres repeticiones. El primer nivel que incumple alguno es el **límite**.
- **Pico (experimento 3):** se evalúa por ventanas de tiempo. Interesa cuánto suben la latencia y los errores durante el pico, y la recuperación, que se separa en tres medidas:
  - **Vuelta a los SLO:** la primera ventana después del pico en que vuelven a cumplirse.
  - **Recuperación HTTP:** cuándo las altas y el mapa, ya con la carga basal, vuelven a la línea base según la política de comparación, durante varias ventanas válidas seguidas. Una sola ventana buena no basta.
  - **Recuperación interna:** cuándo el trabajo pendiente de cada destino del registro de eventos vuelve a cero (`sli_outbox_pending` y `sli_outbox_oldest_age_seconds`).

  Las tolerancias y el número de ventanas se fijan en la spec del experimento 3, con Javi.
- **En ningún caso se promedian percentiles** de varias ventanas para obtener otro: cada percentil se calcula con las muestras de su ventana o de su nivel.
- **Si faltan muestras o métricas** para decidir alguno de estos puntos, se informa como **no verificable**, nunca como recuperación inmediata ni como cero.
- **`dropped_iterations`** se informa junto a la tasa pedida y la real, nunca sumado a los errores HTTP.

¿Por qué 99,5 % y no 99,9 %? La aplicación corre en una sola instancia de cada servicio y de cada base de datos (DD-001). Cada despliegue o reinicio ya cuesta minutos, así que tres nueves no son realistas sin réplicas.

**Alertas** **[Propuesta]**

Son reglas de Prometheus que se ven en Grafana, sin avisos a nadie (N3).

| SLI | Advertencia | Crítica |
|---|---|---|
| Latencia del servidor p95 | > 800 ms durante 5 min | ≥ 3 s durante 2 min (temario) |
| Errores 5xx | > 1 % durante 5 min | > 5 % durante 2 min |
| Métricas no disponibles | — | `sli_monitoring_up == 0` durante 1 min (Prometheus no puede leer el servicio; no dice por sí solo que la API esté caída) |
| Pool de conexiones | `pending > 0` durante 2 min | `pending > 5` durante 2 min |
| Registro de eventos | `sli_outbox_oldest_age_seconds > 60` durante 5 min | `> 600` (10 min) |
| Eventos fallidos (4xx, DD-001) | — | Cualquier aumento de `sli_failed_events_total` |
| Clave de servicio mal configurada | — | Cualquier aumento de `sli_outbox_auth_errors_total` |
| *Circuit Breaker* abierto | Abierto durante 1 min | Abierto durante 10 min |
| Conexiones de PostgreSQL | Más del 80 % de `max_connections` durante 5 min | Más del 95 % durante 2 min |

**Contrato del kit de k6 (Q2)**

- **Dónde vive:** `scripts/performance/`, donde ya trabaja Juanjo:
  - `kit/` con el código común (inicio de sesión, etiquetas, umbrales a partir de esta tabla y lectura de la configuración por variables de entorno);
  - una carpeta por experimento.
- **Ejecución:** `scripts/performance/run.sh <experimento> [repeticiones=3]` lanza el contenedor de k6 tantas veces como se pida. Antes de **cada** repetición, y antes de cada configuración que se compare (por ejemplo, control frente a mixto en el experimento 3):
  1. **restaura la base de datos de referencia** desde la misma copia (la prepara José; 7.3). Una pausa no basta: las escrituras de la repetición anterior y su trabajo asíncrono cambiarían lo medido;
  2. **espera al reposo:** el registro de eventos sin publicaciones pendientes (`sli_outbox_pending` = 0) y sin peticiones en curso;
  3. **si no puede comprobar la restauración o el reposo, no arranca la repetición.**
- **Qué guarda cada repetición,** en `scripts/performance/results/<experimento>/<fecha>-<n>/`:
  - `summary.json`: el resumen de k6;
  - las **muestras en bruto** de k6, comprimidas, con sus etiquetas (`operation`, `phase` y nivel de carga). Son la fuente para calcular percentiles por ventana aunque falle Prometheus;
  - `meta.json`: commit o etiqueta probada, conjunto de datos y su suma de comprobación, versión del kit y de k6, máquina, parámetros, versión de los SLO usados, número de repetición, e inicio y fin en UTC. Con el inicio y el fin se cruza con las métricas del servidor en Prometheus.

  Los resultados no se suben al repositorio: solo las tablas finales del informe.
- **Fases:** el calentamiento (30 s) y la medida son **escenarios distintos** de k6, con la etiqueta `phase=warmup` o `phase=measure`. Etiquetar no basta para sacar el calentamiento del resumen global. Por eso los umbrales y el resumen se calculan sobre **submétricas filtradas** por operación y fase, por ejemplo `http_req_duration{operation:create_incident,phase:measure}`, y el kit pide expresamente `med`, `p(95)` y `p(99)` (`summaryTrendStats`).
- **Ventanas de tiempo:** para los experimentos 2 y 3, las muestras en bruto se agrupan en ventanas de 10 s desde el inicio de la prueba. Por cada ventana se guardan la carga, la fase, la duración, el número de muestras, p50, p95, p99, errores y `dropped_iterations`. Es el formato que consume el análisis de Juanjo (#185): solo hay que acordar el nombre de las etiquetas, sin otro *runner* ni otra autenticación.
- **Umbrales:** los SLO de la tabla como `thresholds` de las submétricas. Si alguno no se cumple, k6 lo marca en el resumen, pero la prueba no se aborta: en un experimento de capacidad se quiere ver hasta dónde llega.
- **`dropped_iterations`:** en los ejecutores de tasa de llegada (`constant-arrival-rate` y `ramping-arrival-rate`) cuenta las iteraciones que k6 no pudo empezar porque no tenía usuarios virtuales libres. Si sube, el sistema (o k6) no da abasto para la tasa pedida y la tasa real es menor que la nominal: el kit la muestra siempre junto a la tasa real.

### 7.3. Modelo y gestión de datos

- **Métricas:** Prometheus las guarda en su volumen, con 15 días de retención (la de por defecto). Bastan para la etapa 3, y no son datos de la aplicación.
- **Paneles de Grafana:** se versionan en `observability/grafana/dashboards/*.json` y se cargan solos al arrancar (*provisioning*). Nadie los crea a mano en la interfaz.
- **Resultados de k6:** JSON en `scripts/performance/results/`, ignorado por git.
- **Datos de prueba:** la base de datos de referencia tiene **10.000 incidencias repartidas a lo largo de un año**. La prepara José con la carga por SQL del experimento 4 y se restaura antes de cada repetición (7.2). Unos cuantos usuarios generados (ciudadanos y personal) pueden iniciar sesión con la contraseña del perfil `dev`, que ya es pública, para que el kit reparta la carga entre varias cuentas (spec `shared/002`). Para ensayar sirve el generador de la demo.
- **Datos personales:** las métricas no llevan ids de usuario, correos ni ubicaciones. Las etiquetas son la ruta como plantilla (`/api/v1/incidents/{id}`), nunca la ruta con el id dentro, para no multiplicar las series. Los logs JSON siguen la regla del DD-001: ni coordenadas ni datos de personas.

### 7.4. Fallos, concurrencia y resiliencia

- Si Prometheus o Grafana se caen, la aplicación no se entera: el puerto de gestión solo responde a quien lo lee. Se pierden las métricas de ese intervalo, nada más.
- Si k6 satura la máquina, los resultados dejan de ser válidos. El informe lo detecta mirando la CPU del propio k6 y `dropped_iterations` (R-1).
- Las alertas de esta sección son también las señales de las pruebas de resiliencia del DD-001 (Q7). Con un servicio parado:
  - `sli_monitoring_up` de ese servicio baja a 0;
  - `sli_outbox_pending` y `sli_outbox_oldest_age_seconds` de su destino suben.

  Cuando el servicio vuelve, la antigüedad del pendiente más antiguo tiene que volver a 0, y el tiempo que tarda es la medida de la recuperación.

### 7.5. Seguridad

- **Frontera:** el puerto de gestión (8081) no se publica en `docker-compose.yml`, solo existe en la red interna. En los perfiles de Actuator se exponen solo `health` y `prometheus`; nada de `env`, `heapdump`, `loggers` ni `beans`.
- **Grafana:** se publica en `localhost:3000`, solo en la máquina local. La contraseña del administrador va en una variable de entorno, sin valor por defecto en el repositorio. Sin acceso anónimo.
- **Prometheus:** se publica solo en `localhost:9090`.
- **Tokens del kit:** los usuarios de prueba son los del perfil `dev`, que ya existen. El kit nunca escribe el token en el resumen ni en el log.

### 7.6. Operación y despliegue

**Docker Compose propuesto**

| Contenedor | Perfil | Puertos publicados |
|---|---|---|
| `prometheus` (versión fija) | `observability` | `127.0.0.1:9090` |
| `grafana` (versión fija) | `observability` | `127.0.0.1:3000` |
| `postgres-exporter` (versión fija, uno por base de datos observada) | `observability` | ninguno |
| `k6` (`grafana/k6`, versión fija) | `loadtest` | ninguno |

- **Configuración, en `observability/`:**
  - `prometheus/prometheus.yml`, con los tres servicios por su nombre en la red de Docker y cada 15 s;
  - `prometheus/rules.yml`, con las alertas;
  - `grafana/provisioning/`, con la fuente de datos y los paneles.
- **Arranque normal sin cambios:** `docker compose --profile app up` no levanta nada de esto.
- **Para medir:** `--profile observability`, y k6 con `--profile loadtest`.
- **Paneles previstos:**
  - uno por servicio: latencia p50/p95/p99 por ruta, peticiones/s, errores, pool de conexiones, JVM y Tomcat;
  - uno de experimento: las métricas de k6 sobre las del servidor;
  - uno de resiliencia: `sli_monitoring_up`, el registro de eventos por destino (pendientes y antigüedad del más antiguo), los eventos fallidos y los errores de clave de servicio, y los estados y rechazos de Resilience4j;
  - uno de base de datos: conexiones, esperas, bloqueos, aciertos de caché y recorridos por índice frente a secuenciales.
- **Servicios nuevos (DD-002 y DD-003):** traen lo mismo desde el primer día: Actuator, el puerto de gestión, los logs JSON y el registro de Prometheus. Es parte de la base común del DD-001.
- **AWS (al final):** Prometheus y Grafana se pueden llevar tal cual en un contenedor, o sustituir por los servicios gestionados. Se decide al desplegar (N5).

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Actuator y Micrometer con el registro de Prometheus en cada servicio | Métricas del servidor sin tocar los módulos | Dos dependencias nuevas | Sí: observabilidad y pruebas de carga |
| Puerto de gestión solo en la red interna | Métricas no expuestas, sin Spring Security | Para verlas a mano hay que pasar por Prometheus o Grafana | En el mismo ADR |
| Logs JSON con el formato de Spring Boot; `show-sql` solo en `dev` | Logs filtrables sin librerías | Menos legibles en crudo | En el mismo ADR |
| Prometheus y Grafana en perfiles de Compose, con la configuración versionada | Entorno reproducible, sin estorbar al arranque normal | Dos contenedores más al medir | En el mismo ADR |
| `postgres_exporter` y un panel de base de datos | Ver dentro de PostgreSQL durante la carga, sobre todo en el experimento 4 | Un contenedor más al medir | En el mismo ADR |
| Sin cachés salvo que la medición lo justifique | Ninguna complejidad que no se haya demostrado útil | Si alguna lectura es cara, se nota en los experimentos antes de arreglarla | No; si se añade una caché, con su ADR |
| k6 en contenedor con versión fija, con resumen JSON y *remote write* | Resultados comparables y evolución en el tiempo | k6 compite por CPU si va en la misma máquina | En el mismo ADR |
| SLI y SLO por tipo de operación, propuestos hasta que la línea base los confirme | Criterio de aprobado para los experimentos | Puede que haya que corregirlos | No: se documentan aquí y en el informe |
| Restaurar la base de datos y esperar al reposo antes de cada repetición; muestras en bruto y `meta.json` por repetición | Repeticiones comparables y análisis por ventanas aunque falle Prometheus | Cada repetición tarda algo más (H-5) | No: es parte del kit |
| Sin trazas distribuidas ni Loki en esta iteración | Menos piezas | Seguir una petición entre servicios es por `X-Request-ID` y `jq` | No (se reconsidera con un ADR si hace falta) |

## 9. Plan de implementación y migración

El orden sigue la etapa 3 del reparto, sobre la etiqueta de la primera versión terminada (etapa 2).

1. **ADR de observabilidad y pruebas de carga** (hito H4).
2. **Métricas en el monolito:**
   - Actuator, Micrometer y Prometheus;
   - el puerto de gestión;
   - los histogramas de `http.server.requests`;
   - las métricas del registro de eventos (`sli_outbox_pending`, `sli_outbox_oldest_age_seconds`, `sli_failed_events_total` y `sli_outbox_auth_errors_total`);
   - el histograma de `hikaricp.connections.acquire`;
   - las métricas de negocio, con Fernando (`incidents`) y José (`lifecycle`);
   - un test de integración que comprueba que `/actuator/prometheus` responde en el puerto de gestión y no en el de la API.
3. **Logs y perfil de medición:** JSON fuera de `dev`, `show-sql` solo en `dev` y el perfil `perf`. Un test comprueba que una línea lleva `requestId` y no lleva el UUID de la incidencia.
4. **Entorno:** Prometheus, Grafana, `postgres_exporter`, reglas y paneles en `observability/`, con los perfiles de Compose.
5. **Kit de k6** (fases, submétricas, muestras en bruto, `meta.json`, restauración y espera al reposo) y una prueba de humo de 10 s con 1 usuario virtual, que también se ejecuta en el CI contra el backend del job. Con esto se desbloquean los experimentos 2, 3 y 4 (D3 del reparto).
6. **Experimento 1, la línea base:** 10 usuarios virtuales y 2 min por operación, tres repeticiones, tabla y revisión de los SLO. Para RQ-06, `staff_inbox` y `create_incident` se repiten sin histogramas.
7. **Servicios nuevos:** lo mismo, cuando existan (etapa 4). Cada base de datos nueva lleva también su `postgres_exporter`: el DD-003 (sección 5) lo pide sobre `audit-db` para medir el panel de auditoría (RQ-5).

**Dependencias:** el paso 6 necesita la base de datos de referencia (José) y la etiqueta de la etapa 2.

**Impacto en versiones anteriores:**
- Ningún contrato de la API cambia.
- Los logs en Docker pasan a ser JSON.
- Con `show-sql` solo en `dev`, quien arranque sin perfil deja de ver las consultas.

**Reversión:** quitar el perfil `observability` deja la aplicación como estaba. El puerto de gestión no afecta a la API.

## 10. Estrategia de verificación y evaluación

| Requisito | Prueba / experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| RQ-01 | Levantar los perfiles `app` y `observability` y hacer unas peticiones | Docker Compose local | Los paneles muestran datos de los tres servicios | Capturas de Grafana |
| RQ-02 | Experimento 1 | Máquina de medición, base de datos de referencia, tres repeticiones | Tabla por operación con la mediana y el rango de las tres repeticiones (nunca la media de percentiles) | Informe (Q8) |
| RQ-03 | Umbrales de k6 a partir de los SLO | Experimentos 1 a 3 | Cumple o no cada SLO | Resumen de k6 e informe |
| RQ-04 | Una petición que cruza dos servicios (cuando existan) | Docker Compose local | Sus líneas aparecen con el mismo `requestId` | Salida de `docker compose logs \| jq` |
| RQ-05 | Test de integración del puerto de gestión. `curl` a los puertos publicados | CI y local | `/actuator/*` no responde en 8080 | Test en el CI |
| RQ-06 | Experimento 1: las ocho operaciones con histogramas, y `staff_inbox` y `create_incident` (una lectura y una escritura) también sin ellos. `show-sql` no se compara: el perfil `perf` lo apaga siempre | Máquina de medición | Diferencia de p95 por debajo del rango entre repeticiones | Tabla en el informe |

**Qué solo se puede validar en la nube:** la disponibilidad mensual y la latencia con la red real. En local se mide la aplicación y su base de datos, no la red ni el balanceador.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | Los SLO propuestos son alcanzables con 10 usuarios virtuales en un portátil | Si no, el experimento 1 los corrige y se documenta por qué | Experimento 1 (Nacho) |
| H-2 | Hipótesis | Los histogramas de Micrometer no cambian la latencia de forma apreciable | Si la cambian, se dejan solo percentiles en el cliente (k6) | RQ-06 (Nacho) |
| H-3 | Hipótesis | La salida *remote write* de k6 y el receptor de Prometheus funcionan con las versiones que fijemos | Si no, se pierde la vista en directo en Grafana, pero no el análisis: las ventanas y los percentiles se calculan con las muestras en bruto de cada repetición (7.2) | Paso 4 (Nacho) |
| H-4 | Hipótesis | `pg_stat_statements` se puede activar en la imagen `postgres:16` con una opción de arranque | Si no, el diagnóstico de consultas del experimento 4 se hace con `EXPLAIN ANALYZE` de las consultas principales y con las vistas que ya lee `postgres_exporter`. No afecta a ningún SLO | Paso 4 (Nacho) |
| H-5 | Hipótesis | Restaurar la base de datos de referencia antes de cada repetición tarda poco (por ejemplo, con una base de plantilla de PostgreSQL) | Si tarda mucho, las tres repeticiones alargan cada experimento | Paso 5 (Nacho y José) |
| R-1 | Riesgo | Medir en portátiles, con k6 y la aplicación en la misma máquina | Resultados con ruido y poco comparables entre personas | Cada experimento entero en una sola máquina, descrita en su informe, sin comparar valores absolutos entre experimentos (decisión del equipo del 2026-12-18; antes, una sola máquina para todo el informe); CPU limitada por contenedor en los experimentos de carga; tres repeticiones con rango |
| R-2 | Riesgo | Los experimentos dependen de la carga por SQL y del kit | Retraso en cadena de la etapa 3 | El kit va primero, con la prueba de humo. Para ensayar, el generador de la demo |
| R-3 | Riesgo | Demasiadas series en Prometheus si se etiqueta mal | Prometheus lento o sin memoria | Solo rutas como plantilla y sin ids en las etiquetas (7.3) |

## 12. Revisión y resultado

- **Comentarios de revisión (PR #220):**
  - **Juanjo** pidió cambios:
    - el p50 de la base de datos no se puede sacar de `pg_stat_statements`;
    - el calentamiento hay que separarlo de verdad del resumen, y hacen falta ventanas de tiempo exportables;
    - restaurar la base de datos y registrar los metadatos de cada repetición;
    - cómo se aplican los SLO en capacidad y pico, y las respuestas esperadas por operación;
    - y cuatro aclaraciones: `setup()`, perfil de medición, UUID en los logs y `up`.
  - **José** aprobó con comentarios: la base de datos por el pool, la antigüedad del pendiente más antiguo, la métrica de eventos fallidos, una métrica de negocio y 10.000 incidencias como referencia.
- **Problemas resueltos en la revisión:**
  - **Base de datos:** el SLO pasa al tiempo de espera de una conexión del pool; `pg_stat_statements` queda como diagnóstico; el percentil de las consultas no se mide (Q-5, decidida después de la validación).
  - **Kit:** fases como escenarios distintos, submétricas por operación y fase, muestras en bruto, ventanas de 10 s, `meta.json`, restauración y espera al reposo antes de cada repetición (7.2).
  - **SLO:** los tres percentiles para cada tipo de operación, cómo se aplican en cada experimento, fallos funcionales aparte y `dropped_iterations` aparte (7.2).
  - **Logs:** sin UUID; `requestId` y `eventId`; perfil `dev,perf` para medir (6.2).
  - **Disponibilidad:** `up` pasa a ser `sli_monitoring_up` y no cuenta como disponibilidad de la API (7.2).
  - **Registro de eventos:** la antigüedad del pendiente más antiguo por destino, los eventos fallidos y los errores de clave de servicio, con sus alertas (7.2).
  - **Q-3, base de datos de referencia:** 10.000 incidencias repartidas en un año, restauradas antes de cada repetición (José, 7.3).
  - **Segunda revisión de Juanjo:** se separan el inicio de la degradación (respecto a la línea base) y la capacidad (por SLO); la recuperación tras el pico se divide en vuelta a los SLO, recuperación HTTP frente a la línea base y recuperación interna, y lo que no se pueda medir se informa como no verificable; `sli_error_rate` declara su clasificación en k6; H-3 se actualiza (7.2 y sección 11).
- **Validación del profesor (sesión del 1 de diciembre de 2026):**
  - **Q-4, experimento 4:** sobre todo volumen de datos, pero los dos enfoques le valen. La práctica es una guía de experimentos, no una lista cerrada. Se mantiene como volumen, con la carga por SQL de José.
  - El resto de preguntas abiertas las decide el equipo.
- **Temario nuevo (3 de diciembre):** con el mapa de la observabilidad de PostgreSQL y los documentos de resiliencia y cachés, el DD-007 añade `postgres_exporter` y un panel de base de datos (6.5), las métricas de Resilience4j del DD-001, y deja las cachés condicionadas a la medición (N6).
- **Decididas por el equipo después de la validación (1 de diciembre):**
  - **Q-1, logs:** JSON consultables con `jq`. Loki queda como mejora opcional si sobra tiempo al final, con su ADR (N2).
  - **Q-2, SLO:** se mantienen los propuestos como hipótesis, con el 99,5 % de disponibilidad. Los confirma o corrige la línea base del experimento 1 (7.2).
  - **Q-5, base de datos:** basta con el tiempo de espera de una conexión del pool como SLO y `pg_stat_statements` como diagnóstico. No se añade ninguna librería para medir el percentil de las consultas.
- **Decididas al escribir el kit de k6 (spec `shared/002`, 8 de diciembre):**
  - **RQ-06:** solo se comparan los histogramas, con una lectura y una escritura (`staff_inbox` y `create_incident`). `show-sql` no se compara porque nunca se mide con él encendido. Ahorra unas dos horas de medición y sigue comprobando H-2.
  - **Cuentas de prueba:** unos cuantos usuarios generados de la base de referencia pueden iniciar sesión con la contraseña del perfil `dev` (cambio en la carga por SQL de José), para tener varios ciudadanos y operadores en vez de una sola cuenta por rol (7.2 y 7.3).
- **Resolución:** revisado por el equipo y validado en la sesión del 1 de diciembre.
- **Decisiones registradas:** ninguna todavía. ADR previsto en la sección 8.
- **SLI y SLO tras la línea base:** pendiente del experimento 1. Aquí se anotará, por cada valor, si se confirma o se corrige y por qué.
- **Diferencias observadas tras implementar:** —

## Checklist de aprobación

- [x] Problema y alcance delimitados.
- [x] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [x] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [x] Diagramas, datos y contratos coherentes.
- [x] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [x] Criterios de aceptación verificables y plan de pruebas reproducible.
- [x] Riesgos y cuestiones abiertas explícitos.
- [x] Revisión técnica realizada; ADR enlazados cuando corresponde (el de la sección 8 se escribe ahora, tras la validación del 1 de diciembre).
