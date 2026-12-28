# Medición · 015 · Caché de los indicadores del panel

Spec: [spec.md](spec.md) (criterios 20 y 21) · Plan: [plan.md](plan.md#la-medición) · Guion: [run.sh](../../../../scripts/performance/panel-cache/run.sh)

**Sin caché, el panel no cumple el objetivo de 500 ms** con un año de periodo y 4 peticiones a la vez. Falta la medición con caché: sus cifras están como _pendiente_, y hasta tenerlas no se sabe si se cumplen los criterios.

## Condiciones

- **Qué se mide:** `GET /api/v1/search/indicators`, a través de la aplicación y con k6. Siempre con la serie semanal, como la pide la pantalla.
- **Datos:** 100.000 incidencias en un año, del 2 de noviembre de 2025 al 1 de noviembre de 2026.
- **Técnico:** de un departamento con 40.013 incidencias asignadas.
- **Máquina:** un portátil con Docker Desktop. La aplicación y PostgreSQL 16 tienen 2 CPU cada uno.

Cada cifra es la mediana de tres repeticiones, con el mínimo y el máximo entre paréntesis.

## Antes: sin caché

Medido el 28 de diciembre de 2026, con repeticiones de 10 s. Ninguna petición falló. Es una medición corta, hecha aparte: el guion enlazado arriba no la repite. Las cifras que se comparan son las de la sección siguiente.

| Consulta | A la vez | p95, ms | p99, ms | Peticiones |
|---|---|---|---|---|
| Operador, un mes | 1 | 48,6 (46,5–53,6) | 62,2 (61,1–74,0) | 255 (246–268) |
| Operador, un mes | 4 | 169,8 (169,0–180,5) | 191,8 (189,1–201,3) | 391 (391–397) |
| Operador, un mes | 10 | 798,7 (594,1–809,3) | 889,7 (626,7–906,9) | 237 (222–283) |
| Operador, un año | 1 | 491,5 (464,6–496,6) | 514,8 (503,4–525,1) | 25 |
| Operador, un año | 4 | 1.484,3 (1.350,9–1.494,1) | 1.486,2 (1.369,4–1.504,2) | 35 (32–36) |
| Operador, un año | 10 | 5.859,1 (4.794,7–6.280,2) | 5.961,9 (4.802,4–6.370,0) | 29 (22–30) |
| Técnico, un mes | 1 | 271,0 (269,8–284,7) | 313,7 (302,8–339,4) | 46 (45–47) |
| Técnico, un mes | 4 | 777,0 (775,0–881,6) | 812,7 (809,0–949,3) | 68 (64–68) |
| Técnico, un mes | 10 | 3.826,5 (2.472,0–4.639,0) | 4.035,2 (2.623,5–4.643,6) | 32 (31–68) |
| Técnico, un año | 1 | 436,4 (421,2–442,0) | 485,2 (470,4–493,9) | 27 (27–28) |
| Técnico, un año | 4 | 1.254,8 (1.194,0–1.297,4) | 1.288,0 (1.241,7–1.351,6) | 40 |
| Técnico, un año | 10 | 5.562,8 (4.104,4–5.715,0) | 5.590,3 (4.163,5–5.861,5) | 27 (20–30) |

- **El operador no cumple** los 500 ms con un año y 4 a la vez, ni con un mes y 10 a la vez.
- **El técnico tampoco** con 4 a la vez. La caché no le ayuda (deuda [D-S5](../deuda-tecnica.md)).
- Con 10 a la vez salen pocas peticiones por repetición. Basta para ver que no se cumple, pero la cifra exacta varía.

### Otras medidas de esa pasada

Con los mismos datos. Son las que usa el [ADR-0033](../../../architecture/adrs/0033-guardar-en-cache-los-indicadores-del-panel.md) para elegir los 30 s y comparar opciones.

Lo que tarda un cambio de estado en llegar a la tabla del panel, con 20 cambios:

| | Mediana | Máximo |
|---|---|---|
| En reposo | 4 ms | 12 ms |
| Con 10 consultas de un año a la vez | 588 ms | 4.690 ms |

Las ocho consultas de hoy frente a una sola pasada por la tabla. Solo SQL, con un año y 6 s por caso, así que orienta pero no decide:

| Consulta | A la vez | p95 de hoy, ms | p95 de una pasada, ms |
|---|---|---|---|
| Operador | 4 | 1.020 | 696 |
| Operador | 10 | 2.910 | 3.228 |
| Técnico | 4 | 1.018 | 420 |
| Técnico | 10 | 3.630 | 2.396 |

`dataAsOf`, la más rápida de las ocho, tarda unos 8 ms.

## Después: sin caché y con ella

La misma imagen de la aplicación, con la caché apagada (`SPRING_CACHE_TYPE=none`) y encendida. Las dos se miden en la misma pasada, para compararlas en las mismas condiciones. Las repeticiones duran más que las de antes; cuánto, en el [plan](plan.md#la-medición).

La columna de consultas cuenta solo las que leen la tabla del panel. Las que buscan los departamentos y las asignaciones del técnico no están.

### Operador, los mismos filtros, un mes

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 1 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |
| 4 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 4 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |
| 10 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 10 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |

### Operador, los mismos filtros, un año

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 1 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |
| 4 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 4 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |
| 10 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 10 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |

### Operador, filtros distintos

Cada petición pide un periodo que no se ha pedido antes en esa ejecución, de entre 8 y 12 meses.

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 1 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |
| 4 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 4 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |
| 10 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 10 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ |

### Técnico, un mes

No pasa por la caché, así que no tiene aciertos ni expulsiones.

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 1 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 4 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 4 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 10 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 10 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |

### Técnico, un año

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 1 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 4 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 4 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 10 | No | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |
| 10 | Sí | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | _pendiente_ | — | — |

## Conclusión

| Criterio | ¿Se cumple? | Cifras |
|---|---|---|
| 20: p95 de 500 ms como mucho, con los mismos filtros de un operador | _pendiente_ | _pendiente_ |
| 20: un cálculo por cada 30 s empezados, como mucho | _pendiente_ | _pendiente_ |
| 21: con filtros distintos y con un técnico, el p95 no empeora más que la variación entre repeticiones | _pendiente_ | _pendiente_ |

## Límites

- **Los mismos filtros son el mejor caso, no el uso real.** Pedir siempre lo mismo y sin pausa da casi un 100 % de aciertos. Los de verdad se miran en Prometheus.
- **Todo corre en el mismo PC:** k6, la aplicación y la base de datos. Sirve para comparar sin caché y con ella, no para predecir los tiempos en producción.
