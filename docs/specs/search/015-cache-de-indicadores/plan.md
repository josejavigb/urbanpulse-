# Plan · 015 · Caché de los indicadores del panel

Spec: [spec.md](spec.md) · ADR: [0033](../../../architecture/adrs/0033-guardar-en-cache-los-indicadores-del-panel.md) · Issue: [#388](https://github.com/josejavigb/urbanpulse-/issues/388)

## Cómo queda una petición

1. `IndicatorsService` comprueba el rol y los filtros, y resuelve el ámbito.
2. **Con límite de departamento:** pide a `lifecycle` las incidencias asignadas ahora y llama al cálculo sin caché.
3. **Sin límite:** llama al método con caché. Si el resultado está, se responde. Si no, una petición calcula y las demás esperan.
4. El cálculo hace las ocho consultas en una transacción `REPEATABLE_READ` de solo lectura.

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| El cálculo pasa a una clase nueva, `IndicatorsCalculator`, con dos métodos públicos: uno con caché y otro sin ella | Spring solo aplica la caché y la transacción cuando la llamada viene de otra clase y el método es público |
| `@Cacheable(cacheNames = "indicators", sync = true)`, con `IndicatorsFilters` como único parámetro | `sync` hace que se calcule una sola vez. La clave por defecto es ese `record`, que ya guarda los estados como conjunto |
| `IndicatorsService.indicators` deja de ser `@Transactional` | Si ya hay una transacción abierta, la de dentro se une a ella y `REPEATABLE_READ` se ignora sin avisar. Además, ocuparía una conexión durante la espera |
| `@EnableCaching` con un orden anterior al de las transacciones | Por defecto los dos tienen el mismo orden, y no está garantizado que la caché vaya por fuera |
| El nombre de la caché, fijado en `application.yml` | Sus métricas existen desde el arranque, y un nombre mal escrito falla |

```yaml
spring:
  cache:
    type: caffeine
    cache-names: indicators
    caffeine:
      spec: initialCapacity=1024,maximumSize=100,expireAfterWrite=30s,recordStats
```

- Sin `recordStats`, las métricas salen a cero.
- Sin `initialCapacity`, calcular un filtro puede hacer esperar a otro distinto (criterio 21). La causa, en [medicion.md](medicion.md#operador-filtros-distintos).

**Entrega:** una PR con `Refs #388`. Falta la parte de los indicadores de auditoría.

## Pasos

### 1. Separar el cálculo, con los mismos datos en todas las consultas

- Ficheros: `search/IndicatorsCalculator.java` (nuevo), `search/IndicatorsService.java` e `IndicatorsServiceTest` (solo cómo se construye el servicio).
- Test que lo demuestra: `IndicatorsConsistencyIntegrationTest` (nuevo), criterio 16. Tras calcular los totales, otra transacción cambia un estado y confirma; los grupos tienen que sumar lo mismo. Con operador y con técnico. Sin `REPEATABLE_READ`, falla.
- Verificar: `./mvnw -q -Dtest='Indicators*Test' test`
- [x] Hecho

### 2. Guardar el resultado

- Ficheros: `pom.xml` (`spring-boot-starter-cache` y `caffeine`, con la versión que fija Spring Boot), `application.yml`, `search/config/IndicatorsCacheConfiguration.java` (nuevo), `IndicatorsCalculator.java`. `IndicatorsIntegrationTest` vacía la caché antes de cada test.
- Test que lo demuestra: `IndicatorsCacheIntegrationTest` (nuevo), con PostgreSQL real y el repositorio espiado para contar los cálculos.
  - Criterios 1 a 3, 5 y 6.
  - Criterio 4: el primer cálculo se retiene hasta que han salido las 10 peticiones. Un solo cálculo.
  - Criterio 17: se ocupan todas las conexiones y se pide un resultado guardado.
- Verificar: `./mvnw -q -Dtest='Indicators*Test,ModularityTests' test`
- [x] Hecho

### 3. Permisos y ámbito

- Ficheros: `IndicatorsCacheScopeIntegrationTest` (nuevo).
- Test que lo demuestra: criterios 9 a 14, siempre con el resultado de un operador ya guardado. En el 13 la incidencia se reasigna de verdad con `lifecycle`, sin simular la asignación. En 11, 12 y 14 se comprueba además que el tamaño de la caché no cambia.
- Verificar: `./mvnw -q -Dtest=IndicatorsCacheScopeIntegrationTest test`
- [x] Hecho

### 4. Caducidad, tamaño, apagado y métricas

- Ficheros: `IndicatorsCacheLimitsIntegrationTest` (1 s y 2 resultados), `IndicatorsCacheDisabledIntegrationTest` (`spring.cache.type=none`) e `IndicatorsCacheMetricsIntegrationTest`, nuevos.
- Test que lo demuestra: criterios 7 y 15, el 8 y el 18. El 19, con `OpenApiContractTest` sin regenerar el contrato.
- Verificar: `./mvnw -q -Dtest='IndicatorsCache*Test,OpenApiContractTest' test`
- [x] Hecho

### 5. Medir antes y después

- Ficheros: `scripts/performance/panel-cache/`, `medicion.md` junto a la spec y `initialCapacity` en `application.yml`.
- Demuestra: criterios 20 y 21.
- Test que lo demuestra: `IndicatorsCacheIntegrationTest` retiene el cálculo de un filtro y pide otro que con la capacidad por defecto cae en el mismo hueco. Sin `initialCapacity`, falla.
- Verificar: `bash scripts/performance/panel-cache/run.sh`, y con `--distinct` para repetir solo los filtros distintos
- **Si no se cumple alguno de los dos, se para** y se decide con las cifras delante.
- [x] Hecho

### 6. Documentos

- Ficheros:
  - los de la [tabla de la spec](spec.md#documentos-que-dejan-de-ser-ciertos)
  - `docs/architecture/adrs/README.md` y la lista de ADR de `AGENTS.md`
  - `docs/specs/search/deuda-tecnica.md`: D-S6, D-S7 y D-S8
  - `docs/specs/search/spec.md`, `scripts/performance/README.md` y `CHANGELOG.md`
- Verificar: los enlaces relativos existen.
- [x] Hecho

## La medición

**Contenedores, red y volumen propios.** No usa Docker Compose ni las bases de desarrollo.

- **Datos:** 100.000 incidencias con los guiones de `scripts/volume-data/` (semilla 42, fecha 2026-11-01). La tabla del panel la llena el relleno de la aplicación. Los distritos se copian de la carga, porque la base de medición no tiene el catálogo municipal.
- **Límites:** 2 CPU para la aplicación, 2 para PostgreSQL y 2 para k6.
- **Antes y después:** la misma imagen, con `SPRING_CACHE_TYPE=none` y con la caché.
- **Repeticiones:** tres, una detrás de otra, y se da la mediana y el rango.
- **Duración:** 70 s por ejecución con los mismos filtros, para que el resultado caduque dos veces. En los demás casos, 20 s con 1 y 4 a la vez y 60 s con 10, porque salen pocas peticiones. En total, alrededor de 1 h 35 min.

| Caso | Qué se pide | Para qué |
|---|---|---|
| Mismos filtros | Operador, un mes y un año | El mejor caso: criterio 20 |
| Filtros distintos | Operador, unos once meses, con fechas que no se repiten | El peor: cuánto cuesta la caché cuando no ayuda |
| Técnico | El del departamento con más asignadas, un mes y un año | Que no empeora |

De cada caso se publican p95, p99, peticiones, errores, cálculos, consultas a la tabla del panel, aciertos y expulsiones. El porcentaje de aciertos con los mismos filtros no es el que habrá en uso real: ese se mira en Prometheus.

## Verificación final

- [ ] `./mvnw -B verify` en verde, en el CI de la PR
- [ ] Cada criterio de aceptación tiene su prueba:

| Criterio | Prueba |
|---|---|
| 1 a 6 y 17 | `IndicatorsCacheIntegrationTest` |
| 7 y 15 | `IndicatorsCacheLimitsIntegrationTest` |
| 8 | `IndicatorsCacheDisabledIntegrationTest` |
| 9 a 14 | `IndicatorsCacheScopeIntegrationTest` |
| 16 | `IndicatorsConsistencyIntegrationTest` |
| 18 | `IndicatorsCacheMetricsIntegrationTest` |
| 19 | `OpenApiContractTest` |
| 20 y 21 | `medicion.md`. Que dos filtros distintos no se esperan, también en `IndicatorsCacheIntegrationTest` |

- [x] `docs/api/openapi.json` y `workspace.dsl` no cambian

## ¿Qué haría fallar esto?

| Riesgo | Cómo se detecta |
|---|---|
| Alguien llama al método con caché desde una consulta con límite de departamento, y un técnico recibe los datos de toda la ciudad | Criterios 11 a 14 |
| La caché no actúa y nadie lo nota | El criterio 1 cuenta los cálculos |
| La transacción se abre antes que la caché y las esperas agotan las conexiones | Criterio 17 |
| Un test ve el resultado guardado por otro | Cada test vacía la caché antes de empezar |
| Calcular un filtro hace esperar a otro distinto: Caffeine puede bloquear dos claves que caen en el mismo hueco interno | Criterio 21, con filtros distintos. Pasó en la primera medición, y se evita con `initialCapacity=1024` |
