# Exp2 · resultados por configuración y nivel

Tres repeticiones por fila. Percentiles y throughput: mediana de las tres mediciones, sin fusionar distribuciones. p95 y descartes incluyen mínimo–máximo. Unidades ms y peticiones/s. Fuente: summary originales contrastados con validated; no se alteran los originales.

| Configuración | Nivel | p50 | p95 mediana [mín–máx] | p99 | Throughput | Descartes mediana [mín–máx] | SLO de peticiones |
|---|---:|---:|---:|---:|---:|---:|---|
| create-closed | 10 vus | 7.657 | 14.562 [13.619–14.717] | 22.088 | 10.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-closed | 25 vus | 9.696 | 20.413 [19.049–21.410] | 32.425 | 25.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-closed | 50 vus | 14.043 | 31.771 [30.474–31.795] | 40.625 | 50.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-fixed | 10 iterations/s | 5.098 | 7.556 [7.440–7.652] | 8.867 | 10.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-fixed-20 | 20 iterations/s | 4.473 | 6.834 [6.829–6.899] | 8.315 | 20.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-fixed-40 | 40 iterations/s | 4.029 | 6.660 [6.632–6.735] | 9.303 | 40.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-ramping | 10 iterations/s | 5.012 | 6.962 [6.791–7.029] | 8.411 | 10.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-ramping | 20 iterations/s | 4.061 | 4.707 [4.665–4.780] | 6.195 | 20.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| create-ramping | 40 iterations/s | 3.658 | 4.244 [4.194–4.325] | 7.233 | 40.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-closed | 10 vus | 8.288 | 17.676 [16.127–20.608] | 25.630 | 10.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-closed | 25 vus | 7.531 | 23.369 [19.724–25.577] | 35.893 | 25.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-closed | 50 vus | 7.829 | 45.140 [34.318–45.729] | 59.898 | 50.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-closed | 100 vus | 19.795 | 103.655 [93.659–120.788] | 143.156 | 100.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-fixed-40 | 40 iterations/s | 6.298 | 8.900 [8.812–8.949] | 11.571 | 40.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-fixed-80 | 80 iterations/s | 5.893 | 8.061 [7.959–8.116] | 10.711 | 80.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-fixed-160 | 160 iterations/s | 5.611 | 9.629 [9.215–16.613] | 109.787 | 160.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-fixed-320 | 320 iterations/s | 10.382 | 587.140 [574.224–592.094] | 967.319 | 304.250 | 1891.000 [1858.000–2039.000] | 3/3 cumplen |
| map-ramping | 40 iterations/s | 6.268 | 7.835 [7.690–7.908] | 9.131 | 40.000 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-ramping | 80 iterations/s | 5.414 | 6.161 [6.068–6.258] | 7.244 | 80.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-ramping | 160 iterations/s | 5.283 | 6.655 [6.609–6.732] | 7.908 | 160.008 | 0.000 [0.000–0.000] | 3/3 cumplen |
| map-ramping | 320 iterations/s | 5.238 | 7.250 [7.217–7.426] | 10.374 | 320.000 | 0.000 [0.000–0.000] | 3/3 cumplen |

Las63filas de repetición/nivel están en [CSV](exp2-attempt3-levels.csv). Cero errores HTTP y fallos funcionales en los63niveles. Cumplir los SLO de solicitudes realizadas no implica atender toda la tasa ofrecida: mapa fijo320/s tiene descartes. Los campos officialMeasurement=false de los normalizadores se conservan en los originales: no son una certificación ni invalidación automática; el informe identifica explícitamente el conjunto analizado.
