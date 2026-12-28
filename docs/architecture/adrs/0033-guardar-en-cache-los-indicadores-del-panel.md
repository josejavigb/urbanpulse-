---
status: proposed
date: 2026-12-28
---

# Guardar en caché los indicadores del panel, en la memoria de la aplicación

El detalle, en la [spec `search/015`](../../specs/search/015-cache-de-indicadores/spec.md).

## Contexto

`GET /api/v1/search/indicators` repite ocho consultas sobre la tabla de resumen cada vez que alguien abre el panel. El objetivo es un p95 de 500 ms con 100.000 incidencias (RQ-02 del [DD-006](../../design-docs/DD-006-panel-operacion.md)).

p95 medido a través de la aplicación, sin caché:

| Consulta | 1 a la vez | 4 a la vez | 10 a la vez |
|---|---|---|---|
| Operador, un mes | 49 ms | 170 ms | **799 ms** |
| Operador, un año | 492 ms | **1.484 ms** | **5.859 ms** |
| Técnico, un mes | 271 ms | **777 ms** | **3.827 ms** |
| Técnico, un año | 436 ms | **1.255 ms** | **5.563 ms** |

En negrita, lo que no cumple. Condiciones: aplicación y PostgreSQL 16 con 2 CPU cada uno, siempre con la serie semanal, y mediana de tres repeticiones de 10 s. El técnico es de un departamento con 40.013 incidencias asignadas. Con 10 a la vez, las consultas lentas dan solo entre 20 y 68 peticiones por repetición: basta para ver que no cumplen, pero la cifra exacta varía.

- El [DD-007](../../design-docs/DD-007-observabilidad-sli-slo.md) (N6) y el [ADR-0027](0027-observabilidad-y-pruebas-de-carga.md) solo admiten una caché si una medición la justifica. Esta es la medición.
- Un cambio de estado tiene que verse en menos de 60 s (RQ-03), y un técnico solo puede ver lo asignado ahora a sus departamentos (RQ-07).
- La aplicación tiene una sola instancia.

## Opciones consideradas

1. **Caché en memoria para las consultas sin límite de departamento**, con Caffeine y Spring Cache.
2. Lo mismo, y también las del técnico, con sus incidencias asignadas dentro de la clave. Es seguro, porque si cambia el ámbito cambia la clave. A cambio, cada clave lleva decenas de miles de ids, y cada asignación del departamento obliga a calcular otra vez.
3. Juntar las ocho consultas en una sola pasada. En una prueba solo de SQL, con un año y 4 a la vez, el técnico baja de 1.018 a 420 ms. El operador apenas mejora: con 10 a la vez sigue en unos 3 s. Cambia cómo se calculan los indicadores.
4. Redis. Compartiría los resultados entre instancias, pero hay una sola, y es otro proceso que mantener y que puede caerse.
5. Sin caché. No añade nada, pero el operador sigue sin cumplir el objetivo.

## Decisión

La opción 1, con el patrón **Cache-Aside**: se mira la caché y, si el dato no está, se calcula y se guarda. Es la misma solución que propone el ADR-0032 para el servicio de auditoría, con otra duración.

- **Qué se guarda:** la respuesta para `OPERATOR` y `ADMIN` cuando no filtran por departamento. Lo que lleva límite de departamento se calcula siempre: el técnico, y el operador que filtra por uno.
- **Permiso:** el rol y el ámbito se resuelven en cada petición, antes de mirar la caché.
- **Clave:** todos los filtros. Los estados son un conjunto, así que su orden no cuenta.
- **Duración:** 30 s desde que se calcula. No se borra antes, aunque lleguen eventos.
- **Tamaño:** 100 resultados como mucho, en torno a 1 MB (estimación).
- **Un solo cálculo** cuando varias peticiones piden a la vez lo mismo.
- **Capacidad inicial:** 1.024. Con la de Caffeine por defecto, calcular un filtro podía hacer esperar a otro distinto; con esta es raro.
- **Coherencia:** las ocho consultas de un cálculo van en una transacción `REPEATABLE_READ`, así que ven los mismos datos.
- **Conexiones:** la caché se mira antes de abrir la transacción. Quien acierta o espera no ocupa una conexión.
- **Configuración externa:** duración y tamaño en `application.yml`. Con `SPRING_CACHE_TYPE=none` se apaga.

**Por qué 30 s y no 60.** Los plazos se suman, y RQ-03 da 60 s en total:

| Parte | Peor caso medido |
|---|---|
| El evento llega a la tabla | 5 s con la base de datos cargada (4 ms de mediana en reposo) |
| El cálculo | 6 s |
| La caché | 30 s |
| **Total** | **41 s** |

## Consecuencias

- (+) **Rendimiento:** con los mismos filtros, un año y 4 peticiones a la vez, el p95 del operador baja de 1.375 a 3 ms; con 10, de 5.400 a 78 ([medición](../../specs/search/015-cache-de-indicadores/medicion.md)). Repetir una consulta no llega a la base de datos. Cada filtro se calcula como mucho una vez cada 30 s mientras quepa en la caché.
- (+) **Seguridad:** el resultado de un técnico nunca se guarda, así que no puede llegarle a otro.
- (+) **Disponibilidad:** no hay otro proceso que pueda caerse.
- (−) **Rendimiento, sin resolver:** el técnico sigue sin cumplir los 500 ms con 4 peticiones a la vez. La opción 3 es la candidata, en su propio cambio.
- (−) **Rendimiento, sin resolver:** la primera petición de cada filtro tarda lo mismo que hoy, y muchos filtros distintos a la vez siguen siendo lentos: con 10, el p95 ronda los 4,5 s con caché y sin ella.
- (−) **Fiabilidad del dato:** la cifra puede ir 30 s por detrás de la tabla. `dataAsOf` dice de cuándo es.
- (−) **Fiabilidad del dato:** si falla la entrega de un evento, se reenvía entre 30 y 45 s después. En ese caso se pueden pasar los 60 s, como ya puede pasar hoy con un segundo fallo.
- (−) **Resiliencia:** si la base de datos no responde, las peticiones que esperan el mismo resultado fallan de una en una, y cada una puede esperar una conexión hasta 30 s.
- (−) **Mantenibilidad:** dos dependencias más en la aplicación.

**Cuándo revisar la decisión:**

| Si pasa esto | Se estudia |
|---|---|
| Hay más de una instancia de la aplicación | Redis, porque cada una daría cifras de momentos distintos |
| En uso real hay pocos aciertos y el p95 cumple aun sin ellos | Quitar la caché |
| En uso real, el p95 de la ruta pasa de 500 ms | La opción 3 |

## Verificación

- **Tests de integración:** un solo cálculo al repetir y con peticiones a la vez, filtros distintos por separado, técnicos sin caché, caducidad, y totales y grupos que cuadran con un cambio a mitad del cálculo.
- **Métricas:** `cache_gets_total` y `cache_evictions_total`, con `cache="indicators"`, en el puerto de gestión.
- **Medición con k6**, antes y después, con los mismos datos: [medicion.md](../../specs/search/015-cache-de-indicadores/medicion.md).
- **C4:** no cambia. La caché es interna a la aplicación.
