# Medición · 025 · Caché de indicadores

Spec: [spec.md](spec.md) (criterios 17 y 18) · Plan: [plan.md](plan.md#la-medición) · Guion: [run.sh](../../../../scripts/performance/audit-cache/run.sh). Medido el 27 de diciembre de 2026.

**La caché cumple los dos criterios.** Con 10 peticiones a la vez del mismo periodo, el p95 baja de 3.490 a 63 ms. Con periodos distintos no mejora, como se esperaba.

## Condiciones

- **Qué se mide:** `GET /api/v1/audit-stats/state-durations`, a través del servicio y con k6.
- **Datos:** 100.000 incidencias en un año, con 300.000 periodos.
- **Antes y después:** la misma imagen del servicio, con la caché apagada (`SPRING_CACHE_TYPE=none`) y encendida.
- **Cada ejecución:** servicio recién arrancado, 30 s de calentamiento con otros periodos y 2 minutos de medida. Las peticiones van sin pausa entre ellas.
- **Repeticiones:** tres de cada caso, 36 ejecuciones en total. Ninguna petición falló.
- **Máquina:** un portátil con un Intel Core i7-12650H, 16 GB de memoria y Docker Desktop. k6, el servicio y PostgreSQL 16 tienen 2 CPU cada uno.

Cada cifra es la mediana de las tres repeticiones, con el mínimo y el máximo entre paréntesis. Si solo hay una cifra, las tres dieron lo mismo.

## El mismo periodo

Todos piden siempre el mismo año.

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Consultas a la base de datos | Aciertos |
|---|---|---|---|---|---|---|
| 1 | No | 183,7 (181,1–191,7) | 217,8 (205,4–220,7) | 736 (727–746) | 736 (727–746) | — |
| 1 | Sí | 0,6 | 1,0 (0,9–1,1) | 278.183 (274.278–280.787) | 2 | 100 % |
| 4 | No | 1.632,8 (1.588,8–1.713,6) | 1.896,0 (1.778,9–1.903,3) | 435 (425–446) | 435 (425–446) | — |
| 4 | Sí | 1,5 | 9,9 (7,3–10,8) | 476.130 (473.118–505.258) | 2 | 100 % |
| 10 | No | 3.490,3 (3.367,4–3.799,0) | 3.842,4 (3.623,9–4.258,8) | 453 (433–467) | 453 (433–467) | — |
| 10 | Sí | 62,9 (62,6–73,9) | 83,6 (82,9–86,9) | 197.829 (154.856–202.427) | 2 | 100 % |

- **Sin caché no se cumplen los 500 ms** con 4 ni con 10 peticiones a la vez.
- **Con caché, dos consultas en 2 minutos:** una por cada plazo de 60 s. Suman 0,3 s de trabajo de la base de datos, frente a 1.190 s sin caché con 10 a la vez.
- Los aciertos están redondeados: las únicas peticiones que no acertaron son las que hicieron esas dos consultas.
- **Expulsiones:** 101 en cada ejecución. Casi todas son periodos del calentamiento que caducan mientras se mide.
- Con 10 a la vez, el p95 con caché sube a 63 ms y se atienden menos peticiones que con 4. No se ha medido la causa.

## Periodos distintos

Cada petición pide un periodo que no se ha pedido antes en esa ejecución, de entre 8 y 12 meses.

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Consultas a la base de datos | Aciertos |
|---|---|---|---|---|---|---|
| 1 | No | 176,5 (170,6–176,7) | 200,7 (198,7–200,7) | 806 (804–812) | 806 (804–812) | — |
| 1 | Sí | 174,7 (174,4–177,3) | 205,4 (203,7–208,2) | 800 (799–802) | 800 (799–802) | 0 % |
| 4 | No | 1.498,5 (1.470,9–1.517,4) | 1.695,5 (1.606,6–1.773,2) | 490 (474–493) | 490 (474–493) | — |
| 4 | Sí | 1.490,1 (1.392,9–1.595,1) | 1.633,6 (1.598,7–1.823,3) | 490 (463–496) | 490 (463–496) | 0 % |
| 10 | No | 3.204,2 (2.897,7–3.294,1) | 3.475,4 (3.206,9–3.588,9) | 516 (510–530) | 516 (510–530) | — |
| 10 | Sí | 3.086,4 (2.902,8–3.206,0) | 3.559,1 (3.113,7–3.790,8) | 510 (501–548) | 510 (501–548) | 0 % |

- **La caché no ayuda**, porque nunca hay un resultado guardado que sirva. Con 4 y con 10 a la vez se siguen superando los 500 ms.
- **Tampoco empeora el p95:** la mediana es algo menor en las tres cargas y los rangos se solapan.
- **Expulsiones:** una por petición, porque cada resultado nuevo echa a otro de los 100 que caben.
- Con una petición a la vez, el p99 sube unos 5 ms y ahí los rangos no se solapan. El criterio 18 solo mira el p95.

## Conclusión

| Criterio | ¿Se cumple? | Cifras |
|---|---|---|
| 17: p95 de 500 ms como mucho, con el mismo año | Sí | 0,6 ms con 1 a la vez, 1,5 con 4 y 62,9 con 10. La repetición más lenta, 73,9 |
| 17: una consulta por cada 60 s empezados, como mucho | Sí | 2 consultas en 2 minutos, en las nueve ejecuciones con caché |
| 18: con periodos distintos, el p95 no empeora más que la variación entre repeticiones | Sí | Sin y con caché: 176,5 y 174,7 ms con 1 a la vez, 1.498,5 y 1.490,1 con 4, 3.204,2 y 3.086,4 con 10 |

Sin caché no se llega al objetivo y con ella sí, así que la caché se queda.

## Límites

- **Es el mejor caso, no el uso real.** Pedir siempre lo mismo y sin pausa da casi un 100 % de aciertos. Los de verdad se miran en Prometheus.
- **Todo corre en el mismo PC:** k6, el servicio y la base de datos. Había además otros contenedores en marcha, ajenos a la medición. Sirve para comparar sin caché y con ella, no para predecir los tiempos en producción.
- **No es la medición final del RQ-5** del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md): esa se hace con la versión congelada.
