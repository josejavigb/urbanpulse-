# Medición · 015 · Caché de los indicadores del panel

Spec: [spec.md](spec.md) (criterios 20 y 21) · Plan: [plan.md](plan.md#la-medición) · Guion: [run.sh](../../../../scripts/performance/panel-cache/run.sh)

**Con caché, el operador cumple el objetivo de 500 ms.** Con un año de periodo y 4 peticiones a la vez, el p95 baja de 1.375,2 a 3,3 ms. Con 10 a la vez, de 5.400,4 a 77,7.

**Donde la caché no ayuda, tampoco empeora.** Con filtros siempre distintos hizo falta un arreglo, que se cuenta [más abajo](#operador-filtros-distintos). El técnico se queda igual y sigue sin cumplir con 4 a la vez.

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
| 1 | No | 50,3 (47,8–50,5) | 62,4 (61,9–66,1) | 1.869 (1.810–1.900) | 0 | 1.869 (1.810–1.900) | 14.952 (14.480–15.200) | — | — |
| 1 | Sí | 1,5 (1,4–1,6) | 2,3 (2,2–2,4) | 66.720 (65.584–70.216) | 0 | 3 | 24 | 100 % | 102 |
| 4 | No | 179,9 (175,6–182,3) | 215,7 (204,8–218,9) | 2.856 (2.846–3.000) | 0 | 2.856 (2.846–3.000) | 22.848 (22.768–24.000) | — | — |
| 4 | Sí | 3,5 (3,4–3,6) | 35,7 (35,5–36,5) | 135.244 (124.017–137.801) | 0 | 3 | 24 | 100 % | 58 (57–58) |
| 10 | No | 711,4 (681,4–715,5) | 891,9 (880,7–900,8) | 1.682 (1.644–1.809) | 0 | 1.682 (1.644–1.809) | 13.456 (13.152–14.472) | — | — |
| 10 | Sí | 76,7 (76,2–79,4) | 86,7 (86,7–88,9) | 71.331 (60.527–74.139) | 0 | 3 | 24 | 100 % | 87 (78–93) |

### Operador, los mismos filtros, un año

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | 481,9 (473,0–511,0) | 555,2 (536,1–563,3) | 180 (178–180) | 0 | 180 (178–180) | 1.440 (1.424–1.440) | — | — |
| 1 | Sí | 1,3 (1,3–1,4) | 2,1 (2,0–2,1) | 70.516 (66.991–71.973) | 0 | 3 | 24 | 100 % | 3 |
| 4 | No | 1.375,2 (1.216,0–1.409,3) | 1.487,0 (1.310,4–1.620,2) | 261 (249–283) | 0 | 261 (249–283) | 2.088 (1.992–2.264) | — | — |
| 4 | Sí | 3,3 (3,3–3,9) | 35,7 (35,6–36,0) | 127.644 (127.138–135.695) | 0 | 3 | 24 | 100 % | 3 |
| 10 | No | 5.400,4 (4.400,8–5.648,5) | 5.732,2 (4.520,5–5.869,7) | 160 (155–180) | 0 | 160 (155–180) | 1.280 (1.240–1.440) | — | — |
| 10 | Sí | 77,7 (73,6–78,2) | 87,9 (83,2–88,1) | 67.519 (64.228–83.763) | 0 | 3 | 24 | 100 % | 3 |

### Operador, filtros distintos

Cada petición pide un periodo que no se ha pedido antes en esa ejecución, de entre 8 y 12 meses.

Se midió dos veces, porque la primera no cumplió.

**Primera medición, con la capacidad inicial por defecto.** Con 4 y con 10 a la vez, el p95 con caché queda por encima de todas las repeticiones sin ella:

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | 435,7 (413,1–503,8) | 525,6 (488,1–616,3) | 57 (52–58) | 0 | 57 (52–58) | 456 (416–464) | — | — |
| 1 | Sí | 439,0 (427,7–460,7) | 508,4 (495,0–515,1) | 56 (55–56) | 0 | 56 (55–56) | 448 (440–448) | 0 % | 1 |
| 4 | No | 1.301,4 (1.253,5–1.464,0) | 1.382,3 (1.335,0–1.601,3) | 82 (76–88) | 0 | 82 (76–88) | 656 (608–704) | — | — |
| 4 | Sí | 1.496,4 (1.485,2–1.679,2) | 2.028,6 (1.998,0–2.060,2) | 85 (76–91) | 0 | 85 (76–91) | 680 (608–728) | 0 % | 1 |
| 10 | No | 5.250,0 (4.102,8–5.304,2) | 5.555,6 (4.199,7–5.566,9) | 149 (139–171) | 0 | 149 (139–171) | 1.192 (1.112–1.368) | — | — |
| 10 | Sí | 6.858,2 (6.396,3–6.877,0) | 9.254,4 (8.733,7–9.985,3) | 183 (161–192) | 0 | 183 (161–192) | 1.464 (1.288–1.536) | 0 % | 110 (84–110) |

**Qué fallaba.** Caffeine reparte las claves en huecos internos, y con la capacidad por defecto son 32. Mientras se calcula un filtro, su hueco está bloqueado. Otro filtro distinto que cae en el mismo espera, aunque no tenga nada que ver. Con 10 a la vez es fácil que coincidan.

**Cómo se arregló.** Con `initialCapacity=1024` en `application.yml` son 2.048 huecos, para 100 resultados como mucho. Coincidir pasa a ser raro, aunque no imposible.

**Segunda medición, con el arreglo.** Los mismos datos y periodos, sin caché y con ella. Entre dos ejecuciones se esperan 31 s, para que no queden resultados de la anterior:

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | 395,2 (389,1–416,8) | 421,3 (403,5–436,0) | 60 (57–61) | 0 | 60 (57–61) | 480 (456–488) | — | — |
| 1 | Sí | 397,0 (379,4–408,2) | 422,2 (391,9–429,3) | 60 (59–61) | 0 | 60 (59–61) | 480 (472–488) | 0 % | 99 |
| 4 | No | 1.264,1 (1.080,6–1.265,5) | 1.407,9 (1.095,1–2.236,9) | 84 (81–92) | 0 | 84 (81–92) | 672 (648–736) | — | — |
| 4 | Sí | 1.202,4 (1.193,4–1.312,3) | 1.329,7 (1.293,8–1.463,7) | 88 (79–91) | 0 | 88 (79–91) | 704 (632–728) | 0 % | 61 (60–62) |
| 10 | No | 4.595,7 (4.397,1–4.790,8) | 5.019,5 (4.737,8–5.105,7) | 180 (176–189) | 0 | 180 (176–189) | 1.440 (1.408–1.512) | — | — |
| 10 | Sí | 4.429,9 (4.406,6–5.688,6) | 5.105,3 (4.719,8–5.998,9) | 185 (164–190) | 0 | 185 (164–190) | 1.480 (1.312–1.520) | 0 % | 183 (175–188) |

### Técnico, un mes

No pasa por la caché, así que no tiene aciertos ni expulsiones.

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | 238,3 (220,5–246,2) | 282,6 (270,0–307,1) | 99 (94–100) | 0 | 99 (94–100) | 792 (752–800) | — | — |
| 1 | Sí | 229,9 (227,3–293,0) | 294,5 (292,8–312,6) | 98 (91–98) | 0 | 98 (91–98) | 784 (728–784) | — | — |
| 4 | No | 772,4 (724,1–787,6) | 800,2 (782,6–1.448,7) | 140 (132–152) | 0 | 140 (132–152) | 1.120 (1.056–1.216) | — | — |
| 4 | Sí | 729,1 (708,2–808,8) | 792,0 (768,2–952,7) | 137 (130–143) | 0 | 137 (130–143) | 1.096 (1.040–1.144) | — | — |
| 10 | No | 4.097,6 (3.297,5–4.404,9) | 4.623,3 (3.596,9–4.687,7) | 217 (209–257) | 0 | 217 (209–257) | 1.736 (1.672–2.056) | — | — |
| 10 | Sí | 4.070,8 (3.992,7–4.290,3) | 4.482,3 (4.310,7–4.510,9) | 226 (218–230) | 0 | 226 (218–230) | 1.808 (1.744–1.840) | — | — |

### Técnico, un año

| A la vez | Caché | p95, ms | p99, ms | Peticiones | Fallos | Cálculos | Consultas a la tabla del panel | Aciertos | Expulsiones |
|---|---|---|---|---|---|---|---|---|---|
| 1 | No | 424,7 (389,5–442,9) | 462,4 (433,1–480,9) | 57 (54–57) | 0 | 57 (54–57) | 456 (432–456) | — | — |
| 1 | Sí | 423,2 (405,8–448,9) | 462,9 (452,4–489,3) | 57 (53–57) | 0 | 57 (53–57) | 456 (424–456) | — | — |
| 4 | No | 1.175,0 (1.174,0–1.286,4) | 1.329,5 (1.226,7–1.407,3) | 88 (76–92) | 0 | 88 (76–92) | 704 (608–736) | — | — |
| 4 | Sí | 1.191,8 (1.167,4–1.314,1) | 1.209,0 (1.206,9–1.413,3) | 80 (76–84) | 0 | 80 (76–84) | 640 (608–672) | — | — |
| 10 | No | 5.385,8 (3.934,7–5.467,1) | 5.556,3 (4.180,8–5.847,6) | 143 (142–175) | 0 | 143 (142–175) | 1.144 (1.136–1.400) | — | — |
| 10 | Sí | 5.290,6 (5.082,0–5.327,7) | 5.401,0 (5.255,5–5.491,5) | 141 (140–143) | 0 | 141 (140–143) | 1.128 (1.120–1.144) | — | — |

## Conclusión

| Criterio | ¿Se cumple? | Cifras |
|---|---|---|
| 20: p95 de 500 ms como mucho, con los mismos filtros de un operador | Sí | El p95 más alto de todas las repeticiones es de 79,4 ms |
| 20: un cálculo por cada 30 s empezados, como mucho | Sí | 3 cálculos en cada ejecución de 70 s |
| 21: con filtros distintos, el p95 no empeora más que la variación entre repeticiones | Sí, con el arreglo | Con 4 a la vez, 1.202,4 ms con caché y 1.264,1 sin ella. Con 10, 4.429,9 y 4.595,7 |
| 21: con un técnico, lo mismo | Sí | Con un año y 4 a la vez, 1.191,8 ms con caché; sin ella, entre 1.174,0 y 1.286,4 |

Para el criterio 21 se compara la mediana con caché con el rango de las repeticiones sin ella.

## Límites

- **Los mismos filtros son el mejor caso, no el uso real.** Pedir siempre lo mismo y sin pausa da casi un 100 % de aciertos. Los de verdad se miran en Prometheus.
- **Todo corre en el mismo PC:** k6, la aplicación y la base de datos. Sirve para comparar sin caché y con ella, no para predecir los tiempos en producción.
- **Con 10 a la vez y filtros distintos, una de las tres repeticiones con caché dio 5.688,6 ms**, por encima de las que no la usan. Las otras dos dieron 4.406,6 y 4.429,9. Con tres repeticiones no se puede saber si es ruido o una espera que queda.
- **Los mismos filtros y el técnico se midieron solo antes del arreglo.** No se repitieron: con los mismos filtros hay una sola clave, y el técnico no pasa por la caché.
