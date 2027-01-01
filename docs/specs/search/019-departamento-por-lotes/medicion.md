# Medición · 019 · La bandeja por departamento, por lotes

Spec: [spec.md](spec.md) (criterio 8) · Plan: [plan.md](plan.md#la-medición) · Guion: [run.sh](../../../../scripts/performance/inbox-department/run.sh)

**Con 1.000.000 de incidencias, la bandeja por departamento pasa de incumplir el SLO de lectura a cumplirlo.** En el caso del experimento 4, el p50 baja de 1.704,9 a 24,3 ms y el p95, de 2.371,8 a 74,0.

**Con 100.000 ya se cumplía antes del cambio.** Ahí solo mejora: el p50 baja de 29,4 a 15,8 ms.

## Cómo se midió

El 1 de enero de 2027, con las dos versiones en el mismo PC y sobre los mismos datos. Las dos son anteriores a la #446, que cambia los estados por defecto del operador ([límites](#límites)).

- **Qué se mide:** `GET /api/v1/search/incidents` a través de la aplicación, con k6. Son 10 usuarios y una petición por segundo cada uno, durante 60 s.
- **Repeticiones:** tres por caso, alternando qué versión va primero.
- **Dos pasadas de las mismas versiones**, una por tamaño. La primera completó las tres repeticiones con 100.000 y se cortó por falta de memoria al cargar 1.000.000. La segunda midió las tres con 1.000.000.
- **Departamento:** el que tiene más incidencias asignadas, 40.013 y 400.231 según el tamaño.
- **Máquina:** un portátil (i7-12650H, 16 GB) con Docker Desktop. La aplicación, PostgreSQL 16 y k6 tienen 2 CPU cada uno.
- **Memoria de PostgreSQL:** sin límite en la pasada de 100.000 y limitada a 2,5 GB en la de 1.000.000. Dentro de cada pasada es igual antes y después.
- **Respuestas:** las dos versiones devolvieron lo mismo en 10 páginas por rol y orden, con los dos tamaños.

Cada cifra es la mediana, con el mínimo y el máximo entre paréntesis. Ninguna petición falló. El SLO se cumple si lo cumplen las tres repeticiones.

## Antes y después

### 1.000.000 de incidencias

| Caso | Versión | p50, ms (SLO 200) | p95, ms (SLO 500) | p99, ms (SLO 1.000) | ¿Cumple? |
|---|---|---|---|---|---|
| Operador, sin estados, página de 20 | antes | 1.704,9 (1.679,6–1.785,2) | 2.371,8 (2.268,4–2.398,6) | 2.603,8 (2.480,9–2.639,8) | no |
| | después | 24,3 (23,1–24,7) | 74,0 (47,3–135,8) | 179,3 (170,3–309,5) | **sí** |
| Operador, asignadas y en curso, página de 20 | antes | 1.534,8 (1.519,1–1.630,4) | 2.050,9 (1.995,4–2.209,7) | 2.369,1 (2.202,5–2.619,0) | no |
| | después | 11,1 (7,7–12,3) | 23,7 (16,6–54,8) | 99,1 (42,2–122,7) | **sí** |
| Técnico, sin filtros, página de 20 | antes | 1.586,3 (1.500,1–1.706,8) | 2.144,0 (2.055,8–2.202,3) | 2.343,6 (2.257,2–2.468,5) | no |
| | después | 10,4 (10,0–11,7) | 27,3 (23,8–28,0) | 62,9 (45,8–98,5) | **sí** |
| Operador, sin estados, página de 100 | antes | 1.646,4 (1.605,0–1.799,3) | 2.191,9 (2.155,9–2.488,2) | 2.527,9 (2.430,1–2.976,3) | no |
| | después | 31,2 (29,5–32,2) | 185,1 (76,2–216,3) | 311,3 (245,6–322,0) | **sí** |

Antes, la aplicación no llegaba a las 10 peticiones por segundo: atendió entre 333 y 393 de las 600 de cada repetición. Ahora atiende las 600.

### 100.000 incidencias

| Caso | Versión | p50, ms | p95, ms | p99, ms | ¿Cumple? |
|---|---|---|---|---|---|
| Operador, sin estados, página de 20 | antes | 29,4 (29,2–31,4) | 159,5 (64,0–217,4) | 222,8 (152,9–404,2) | sí |
| | después | 15,8 (14,4–15,8) | 79,2 (31,6–94,5) | 210,5 (162,7–227,1) | sí |
| Operador, asignadas y en curso, página de 20 | antes | 24,4 (22,0–25,2) | 120,2 (39,4–207,3) | 229,6 (124,8–353,8) | sí |
| | después | 8,4 (8,1–9,4) | 26,3 (19,7–75,6) | 50,1 (34,6–96,1) | sí |
| Técnico, sin filtros, página de 20 | antes | 26,6 (23,5–31,9) | 138,9 (76,4–205,7) | 290,1 (164,1–405,2) | sí |
| | después | 9,5 (9,0–10,7) | 35,2 (28,3–52,7) | 72,9 (35,7–100,7) | sí |
| Operador, sin estados, página de 100 | antes | 34,5 (33,0–36,1) | 180,3 (120,4–252,4) | 303,5 (210,2–598,4) | sí |
| | después | 21,8 (21,0–21,9) | 40,3 (31,8–100,2) | 187,9 (42,2–291,2) | sí |

## `EXPLAIN`

Tiempo de ejecución con 1.000.000 de incidencias. «A medida» es el plan hecho para esos valores; «genérico», el que PostgreSQL puede reutilizar con cualquiera.

| Consulta | Filas | A medida, ms | Genérico, ms | Cómo lee |
|---|---:|---:|---:|---|
| Antes: todos los ids del departamento | 400.231 | 88,4 | 90,8 | Por índice |
| Ahora: un lote de 20 | 9 | 0,05 | 0,07 | Por índice (`assignments_incident_active_idx`) |
| Ahora: un lote de 100 | 45 | 0,19 | 0,22 | Por índice (`assignments_incident_active_idx`) |
| Ahora: ¿tiene algo? Sí | 1 | 0,01 | 0,01 | Recorre la tabla y para en la primera fila |
| Ahora: ¿tiene algo? No | 0 | 0,01 | **53,4** | A medida, por índice; genérico, recorre la tabla entera |

El lote tarda casi lo mismo con 100.000 incidencias (0,04 ms con 20 ids) que con 1.000.000: depende de la página, no del departamento.

## ¿Era cargar la lista?

**Sí.** Entre las dos versiones solo cambia eso, y el p50 baja un 98 % con 1.000.000.

**PostgreSQL es la parte pequeña.** La consulta de la lista tarda 88 ms sola, y la petición, unos 1.700 con 10 usuarios. El resto se va en llevar 400.231 ids a la aplicación, montarlos en memoria y esperar turno de CPU. Cuánto pesa cada cosa no se ha medido.

## Lo que no mejora

- **El panel de indicadores.** Sigue cargando la lista entera para el técnico y para el filtro por departamento (deuda [D-L8](../../lifecycle/deuda-tecnica.md) y [D-S6](../deuda-tecnica.md)).
- **Un departamento sin nada asignado, en el peor caso.** Con el plan genérico, comprobarlo cuesta 53,4 ms con 1.000.000. Cabe en el SLO, pero crece con la tabla. No se ha medido con k6.
- **El p99 del caso del experimento 4 con 100.000.** Pasa de 222,8 a 210,5 ms, dentro de la variación entre repeticiones.

## Límites

- **El caso «sin estados» del operador salía vacío al medir.** Pedía solo `REPORTED` y `VALIDATED`, que no tienen departamento. Desde la #446 busca en todos los estados y devuelve resultados. Esa combinación no está medida; la más parecida es la de asignadas y en curso.
- **No se compara con los 694,7 ms del [experimento 4](../../../informe-calidad/exp4-volumen.md#bandeja-por-departamento)**, que son de otra máquina. Solo valen juntos el antes y el después de este documento.
- **Todo corre en el mismo PC, con Kubernetes de Docker Desktop en marcha.** Compite por la CPU con las dos versiones. Sirve para comparar las dos versiones, no para predecir los tiempos en producción.
