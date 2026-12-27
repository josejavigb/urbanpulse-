# Plan · 025 · Caché de indicadores

Spec: [spec.md](spec.md) · ADR: [0032](../../../architecture/adrs/0032-guardar-en-cache-el-tiempo-en-cada-estado.md) · Issue: [#388](https://github.com/josejavigb/urbanpulse-/issues/388)

## Contexto

El código va en `services/audit/`. Es poco: dos dependencias, unas líneas de configuración, una clase que activa la caché y una anotación.

**Cómo funciona una petición:**

1. El interceptor comprueba el token y el rol. Si no valen, 401 o 403, y no se sigue.
2. Se validan las fechas.
3. Se mira la caché con el periodo. Si está, se responde.
4. Si no está, se calcula y se guarda. Las demás peticiones del mismo periodo esperan ese resultado.

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| `@Cacheable(cacheNames = "state-durations", sync = true)` en `AuditStatsService.stateDurations` | `sync` hace que un periodo se calcule una sola vez. La clave por defecto es el parámetro, un `record` con las dos fechas |
| Ese método pasa a ser `public` | Spring Cache ignora sin avisar los métodos que no lo son. La clase sigue siendo interna del paquete |
| `@EnableCaching` en una clase de configuración propia | En `AuditApplication`, los tests web también tendrían que cargar la caché |
| El nombre de la caché, fijado en `application.yml` | Así sus métricas existen desde el arranque, y un nombre mal escrito falla en vez de crear otra caché |

```yaml
spring:
  cache:
    type: caffeine
    cache-names: state-durations
    caffeine:
      spec: maximumSize=100,expireAfterWrite=60s,recordStats
  datasource:
    hikari:
      connection-timeout: 3000
```

Sin `recordStats`, las métricas salen a cero.

**Entrega:** una PR con `Refs #388`. Falta la parte del panel de operación (#245). El ADR-0032 va en la misma PR, en `proposed`, y pasa a `accepted` con dos aprobaciones.

## Pasos

Los comandos de test se lanzan desde `services/audit/`.

### 1. Guiones de la medición

- Ficheros: `scripts/performance/audit-cache/state-durations.js`, `token.mjs` y `run.sh`.
- Demuestra: que la medición se puede lanzar con una orden. Aquí no se mide.
- Verificar: una ejecución corta termina sin errores y sin respuestas distintas de 200.
- [x] Hecho

### 2. Guardar el resultado

- Ficheros:
  - `pom.xml`: `spring-boot-starter-cache` y `caffeine`, con la versión que fija Spring Boot
  - `src/main/resources/application.yml`
  - `query/CacheConfiguration.java` (nuevo)
  - `query/AuditStatsService.java`
- Test que lo demuestra: `StateDurationsCacheIntegrationTest` (nuevo), con PostgreSQL real y el repositorio espiado para contar los cálculos. Vacía la caché antes de cada test.
  - Criterios 1, 3, 5, 6, 7, 9 y 12.
  - Criterio 4: el primer cálculo se retiene hasta que las 10 peticiones han salido. El repositorio se llama una vez, y las métricas dan 1 fallo y 9 aciertos.
- Verificar: `./mvnw -q -Dtest='StateDurationsCacheIntegrationTest,AuditStats*Test' test`
- [x] Hecho

### 2 bis. Esperar menos por una conexión

- Ficheros: `src/main/resources/application.yml` y `ConnectionTimeoutIntegrationTest` (nuevo).
- Test que lo demuestra: criterio 13. Se ocupan todas las conexiones y se envía un evento: responde 500 en menos de 5 s.
- Verificar: `./mvnw -q -Dtest=ConnectionTimeoutIntegrationTest test`
- [x] Hecho

### 3. Caducidad y tamaño

- Ficheros: `StateDurationsCacheLimitsIntegrationTest` (nuevo), con la caché configurada a 1 s y 2 periodos.
- Test que lo demuestra:
  - Criterio 2: se consulta, llega un evento y se espera, con un límite de 5 s, a que la respuesta lo cuente.
  - Criterio 8: se piden 5 periodos, todos responden bien y quedan 2 como mucho.
- Verificar: `./mvnw -q -Dtest=StateDurationsCacheLimitsIntegrationTest test`
- [x] Hecho

### 4. Permisos y métricas

- Ficheros: `AuditReadAccessIntegrationTest` y `MetricsIntegrationTest`, con casos nuevos. Los que hay no se tocan.
- Test que lo demuestra:
  - Criterios 10 y 11: un `ADMIN` guarda el periodo; después, el mismo periodo con cada rol y sin token.
  - Criterios 14 y 15: las métricas se comparan antes y después de dos peticiones iguales, y las fechas pedidas no aparecen.
  - Criterio 16: `OpenApiContractTest`, sin regenerar el contrato.
- Verificar: `./mvnw -q -Dtest='AuditReadAccessIntegrationTest,MetricsIntegrationTest,OpenApiContractTest' test`
- [x] Hecho

### 5. Medir antes y después

- Ficheros: `docs/specs/lifecycle/025-cache-de-indicadores/medicion.md`, con las condiciones, las cifras y la conclusión.
- Qué se hace: medir con la caché apagada y encendida, seguidas, en la misma máquina y con los mismos datos.
- Demuestra: criterios 17 y 18.
- Verificar: `bash scripts/performance/audit-cache/run.sh`, desde la raíz.
- **Si con la caché apagada ya se cumplen los 500 ms** con 4 y 10 a la vez, la caché no se integra.
- **Si no se cumple el criterio 17 o el 18, se para** y se decide con las cifras delante.
- [x] Hecho

### 6. Documentos

- Ficheros:
  - Las [notas con fecha](#notas-con-fecha) en el DD-007 y el ADR-0027. El enlace a `medicion.md` se añade en el paso 5, cuando existe
  - Índices: `docs/architecture/adrs/README.md`, `docs/specs/lifecycle/README.md` y la lista de ADR de `AGENTS.md`
  - `docs/architecture.md`, que hoy dice que no hay cachés
  - `services/audit/README.md`: la cifra puede tener 60 s, también tras reconstruir
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L24, la caché no se comparte si hay varias instancias
  - `scripts/performance/README.md`: cómo repetir la medición
  - `CHANGELOG.md`
- Verificar: los enlaces relativos existen.
- La spec pasa a `implementada` cuando esté la medición del paso 5.
- [x] Hecho

## La medición

Se mide **a través del servicio**, con k6. La [medición de la spec 024](../024-consultas-de-auditoria/medicion.md) se hizo solo en la base de datos, así que sus cifras no sirven como "antes".

**Contenedores propios**, en una red propia. No usan Docker Compose ni tocan las bases de desarrollo:

| Contenedor | Imagen | CPU |
|---|---|---|
| `audit-cache-db` | `postgres:16`, con `pg_stat_statements` | 2 |
| `audit-cache-service` | La del servicio, construida desde esta rama | 2 |
| `audit-cache-k6` | `grafana/k6:1.2.2` | 2 |

- **Código:** el del último commit, no los cambios sin guardar.
- **Datos:** los de la spec 024, con sus mismos guiones: 100.000 incidencias en un año, 550.000 eventos y 300.000 periodos. Las tablas ya están creadas al arrancar el servicio, así que en la medición va con `SPRING_FLYWAY_ENABLED=false`.
- **Antes y después:** la misma imagen, con `SPRING_CACHE_TYPE=none` y con la caché. Así solo cambia la caché.
- **Índices:** todos los del servicio.
- **Token:** `token.mjs` crea un par de claves de usar y tirar y firma un token de `AUDITOR` con 4 horas de validez. No se guarda en ningún fichero, y no hace falta arrancar la aplicación.

**Casos:** 2 formas de pedir × 3 cargas = 6, sin caché y con ella, y 3 repeticiones de cada uno. Son 36 ejecuciones, alrededor de 1 h 40 min.

| Forma de pedir | Qué se pide |
|---|---|
| El mismo periodo | Siempre del 1 de diciembre de 2025 al 30 de noviembre de 2026 |
| Periodos distintos | El inicio avanza de 0 a 59 días y el final retrocede de 0 a 59: 3.600 periodos de entre 8 y 12 meses, sin repetir ninguno |

Las cargas son 1, 4 y 10 peticiones a la vez, sin pausa entre ellas.

**Cada ejecución:**

1. Arranca el servicio de nuevo, para empezar con la caché vacía.
2. Calienta 30 s con periodos que luego no se miden.
3. Pone a cero `pg_stat_statements` y anota los contadores de la caché.
4. Mide 2 minutos, para que el dato caduque al menos una vez.
5. Anota otra vez los contadores.

**Qué se compara**, con la mediana y el rango de las tres repeticiones:

| Cifra | De dónde sale |
|---|---|
| p95 y p99 | Resumen de k6 |
| Peticiones atendidas y errores | Resumen de k6 |
| Consultas a la base de datos | `calls` de la consulta del indicador en `pg_stat_statements` |
| Tiempo de base de datos | `total_exec_time` de esa consulta |
| Porcentaje de aciertos | `cache_gets_total`: aciertos entre aciertos más fallos. "Antes" no tiene |
| Expulsiones | `cache_evictions_total`. Incluye los periodos del calentamiento que caducan mientras se mide |

`medicion.md` publica una tabla como esta por cada forma de pedir:

| A la vez | p95 antes | p95 después | Consultas antes | Consultas después | Aciertos |
|---|---|---|---|---|---|
| 1 | | | | | |
| 4 | | | | | |
| 10 | | | | | |

**Cómo leer el resultado:**

- **El mismo periodo es el mejor caso.** Sin pausas, el porcentaje de aciertos será casi del 100 %. No es el que habrá en uso real: ese se mira en Prometheus.
- **Periodos distintos es el peor.** No habrá aciertos, y sirve para ver cuánto cuesta la caché cuando no ayuda.
- **"Antes" y "después" atienden distinto número de peticiones**, porque cada una sale cuando acaba la anterior. Las consultas a la base de datos se dan también por cada 1.000 peticiones.

## Notas con fecha

No cambian el texto que ya hay. Las del ADR-0020 (criterio de revisión) y del DD-003 (R-5) se añaden con la spec: explican por qué se empieza por una caché exacta y no por los tramos. Estas dos se añaden en el paso 6, con la fecha de ese día.

**DD-007, bajo la N6:**

```markdown
  - *(fecha)* Primera caché: el tiempo en cada estado, en el servicio de auditoría. La medición la justifica, porque con cuatro consultas a la vez su p95 pasa de 500 ms. La decisión, en el [ADR-0032](../architecture/adrs/0032-guardar-en-cache-el-tiempo-en-cada-estado.md), y las cifras de antes y después, en su [medición](../specs/lifecycle/025-cache-de-indicadores/medicion.md). El resto sigue sin caché.
```

**ADR-0027, bajo "Sin cachés":**

```markdown
  - *(fecha)* El [ADR-0032](0032-guardar-en-cache-el-tiempo-en-cada-estado.md) añade la primera, solo para un indicador del servicio de auditoría y con su medición. La regla no cambia para lo demás.
```

## Verificación final

- [ ] `./mvnw -B verify` del servicio en verde, en el CI de la PR
- [ ] Cada criterio de aceptación tiene su prueba:

| Criterio | Prueba |
|---|---|
| 1, 3 a 7, 9 y 12 | `StateDurationsCacheIntegrationTest` |
| 2 y 8 | `StateDurationsCacheLimitsIntegrationTest` |
| 10 y 11 | `AuditReadAccessIntegrationTest` |
| 13 | `ConnectionTimeoutIntegrationTest` |
| 14 y 15 | `MetricsIntegrationTest` |
| 16 | `OpenApiContractTest` |
| 17 y 18 | `medicion.md` |

- [ ] `workspace.dsl` no cambia: no hay contenedores ni relaciones nuevas

## ¿Qué haría fallar esto?

| Riesgo | Cómo se evita | Cómo se detecta |
|---|---|---|
| La caché no actúa y nadie lo nota | El método es público | El test del criterio 1 cuenta los cálculos |
| Un test pide un periodo ya guardado y ve datos viejos | Cada test usa sus propios años, como hasta ahora | El test falla al comparar cifras |
| Calcular un periodo hace esperar a otro distinto. Caffeine puede bloquear dos claves que caen en el mismo hueco interno | No se evita de antemano: primero se mide | Criterio 18, con 4 y 10 a la vez |
| Con la base de datos caída, las peticiones que esperan fallan de una en una | Cada una espera 3 s como mucho por una conexión (criterio 13), no los 30 por defecto | El p95 de la ruta y los errores 500 en Prometheus |

## Riesgos y notas

- **Los periodos distintos a la vez seguirán siendo lentos, y se acepta.** Si en uso real pesan, el ADR-0032 dice qué se estudia.
- **El retraso total puede pasar de un minuto:** a los 60 s de la caché se suma lo que tarde el evento en llegar desde la aplicación.
