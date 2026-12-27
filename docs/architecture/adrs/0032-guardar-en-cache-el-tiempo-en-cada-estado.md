---
status: proposed
date: 2026-12-27
---

# Guardar en caché el tiempo en cada estado, en la memoria del servicio de auditoría

Se aplica al servicio de auditoría ([ADR-0020](0020-servicio-de-auditoria-con-base-de-datos-propia.md)). El detalle, en la [spec `lifecycle/025`](../../specs/lifecycle/025-cache-de-indicadores/spec.md).

## Contexto

`GET /api/v1/audit-stats/state-durations` da la mediana y el p90 de las horas que pasan las incidencias en cada estado. Esas cifras no se pueden ir sumando como un contador: cada petición ordena todos los periodos del intervalo.

El objetivo es un p95 de 500 ms (RQ-5 del [DD-003](../../design-docs/DD-003-servicio-auditoria.md)). La [medición](../../specs/lifecycle/024-consultas-de-auditoria/medicion.md) con 100.000 incidencias, un año de periodo y 2 núcleos da este p95:

| Consultas a la vez | Mediana y p90 | Los otros tres indicadores |
|---|---|---|
| 1 | 188 ms | 4 ms o menos |
| 4 | 617 ms | 57 ms o menos |
| 10 | 2.600 ms | 103 ms o menos |

- Solo este indicador es lento, y con cuatro consultas a la vez ya no cumple.
- El [DD-007](../../design-docs/DD-007-observabilidad-sli-slo.md) (N6) y el [ADR-0027](0027-observabilidad-y-pruebas-de-carga.md) no admiten cachés salvo que una medición lo justifique, con su ADR. Esta es la medición.
- Está hecha en la base de datos. A través del servicio y sin caché tampoco se cumple: el p95 es de 1.633 ms con cuatro peticiones a la vez y de 3.490 ms con diez ([medición](../../specs/lifecycle/025-cache-de-indicadores/medicion.md)).
- El servicio tiene una sola instancia, y el panel ya va algo por detrás de la aplicación (consistencia eventual).

## Opciones consideradas

1. **Caché en la memoria del servicio**, con Caffeine y Spring Cache.
2. Sin caché. No añade nada, pero el indicador sigue sin cumplir el objetivo con cuatro consultas a la vez.
3. Redis. Varias instancias compartirían los resultados, pero hay una sola. Sería otro proceso que mantener, y puede caerse.
4. Caché HTTP (`Cache-Control` o `ETag`). En el navegador no sirve entre personas distintas. En un proxy compartido, la respuesta podría salir sin comprobar el permiso. Un `ETag` obliga a calcular para saber si algo ha cambiado.
5. Percentiles aproximados por tramos de duración (R-5 del DD-003, y lo que prevé el ADR-0020 si no se cumple el objetivo). Es la única que también acelera los periodos que nadie ha pedido antes. A cambio, las cifras dejan de ser exactas, y hacen falta otra tabla y otra reconstrucción.

## Decisión

La opción 1, con el patrón **Cache-Aside**: se mira la caché y, si el dato no está, se calcula y se guarda.

- **Solo `state-durations`.** Los demás indicadores ya son rápidos: guardarlos solo los haría ir por detrás.
- **Clave:** el periodo pedido, `from` y `to`. Dos periodos distintos nunca comparten resultado.
- **Duración:** 60 s desde que se calcula. No se borra antes, aunque lleguen eventos.
- **Tamaño:** 100 periodos como mucho. Hay millones de periodos válidos, así que sin límite la memoria crecería con lo que se pida. Cada entrada tiene seis filas como mucho, una por estado del que se puede salir: en total, unos 100 KB (estimación).
- **Un solo cálculo:** si varias peticiones piden a la vez un periodo que no está, una calcula y las demás esperan su resultado.
- **Permiso:** se comprueba antes de llegar a la caché, en cada petición. El permiso no se guarda.
- **Contenido:** estado, horas y número de periodos. Ningún id, nombre ni UUID.
- **Métricas:** aciertos, fallos y expulsiones, las que Micrometer ya da para Caffeine. El periodo nunca va en una etiqueta.
- **Configuración externa:** la duración y el tamaño van en `application.yml`. Con `SPRING_CACHE_TYPE=none` se apaga.
- **Espera por una conexión a la base de datos:** 3 s como mucho, en todo el servicio, en vez de los 30 s por defecto. Quien espera el cálculo de otro puede tener que repetirlo si falla, y esas esperas se suman.

## Consecuencias

- (+) **Rendimiento:** repetir un periodo no llega a la base de datos. Como mucho se calcula una vez por minuto y periodo mientras quepa en la caché.
- (+) **Disponibilidad:** no hay otro proceso que pueda caerse. La caché vive y muere con el servicio.
- (+) **Seguridad:** no hay otra copia de datos personales.
- (−) **Fiabilidad del dato:** el indicador puede ir hasta 60 s por detrás de la base de datos, también después de reconstruir las tablas resumen.
- (−) **Rendimiento, sin resolver:** la primera petición de cada periodo tarda lo mismo que hoy. Con muchos periodos distintos a la vez se sigue sin cumplir el objetivo.
- (−) **Resiliencia:** si la base de datos no responde, las peticiones que esperan el mismo periodo lo reintentan de una en una, así que las últimas tardan más en fallar. Con 10 a la vez, unos 30 s la última.
- (−) **Mantenibilidad:** dos dependencias más en el servicio.
- (−) Al reiniciar, la caché empieza vacía.

**Cuándo revisar la decisión:**

| Si pasa esto | Se estudia |
|---|---|
| Hay más de una instancia del servicio | Redis, porque cada una tendría su caché y podría dar cifras distintas |
| En uso real, menos de la mitad de las peticiones son aciertos | Quitar la caché |
| En uso real, el p95 de la ruta pasa de 500 ms | Los percentiles por tramos |

## Verificación

- **Tests de integración:** un solo cálculo al repetir y con peticiones a la vez, periodos distintos por separado, caducidad, y 401 y 403 con el dato ya guardado.
- **Métricas:** `cache_gets_total` y `cache_evictions_total` salen en el puerto de gestión.
- **Medición con k6**, antes y después, a través del servicio: p95, p99, consultas a la base de datos, aciertos y expulsiones. Con diez peticiones a la vez del mismo periodo, el p95 baja de 3.490 a 63 ms ([medición](../../specs/lifecycle/025-cache-de-indicadores/medicion.md)).
- **C4:** no cambia. La caché es interna al servicio.
