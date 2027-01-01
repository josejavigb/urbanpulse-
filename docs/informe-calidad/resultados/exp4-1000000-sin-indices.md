### sin-indices

- Código: v0.2.1
- Datos: 1000000 incidencias, huella 9ac3780283f0
- Kit 1.1.0, SLO del 2026-12-08, k6 v1.2.2
- Máquina 3c57d7c27736 (16 CPU, 31 GiB), perfiles dev,perf
- Repeticiones: 20261231T101840Z-r1, 20261231T104209Z-r2, 20261231T110538Z-r3

Mediana de las repeticiones y, entre corchetes, mínimo y máximo, en ms. Fase de medida.

| Operación | SLO p50 / p95 / p99 | p50 | p95 | p99 | pet./s | Errores HTTP | Fallos funcionales | SLO por repetición |
|---|---|---|---|---|---|---|---|---|
| `inbox_default` | 200 / 500 / 1000 | 416.1 [409.9–424.9] | 502.1 [483.3–522.6] | 557.4 [525.0–562.1] | 10.00 | 0.00 % | 0 | no cumple, no cumple, no cumple |
| `inbox_filtered` | 200 / 500 / 1000 | 404.8 [404.1–416.0] | 475.1 [467.3–504.6] | 516.6 [501.7–571.1] | 10.00 | 0.00 % | 0 | no cumple, no cumple, no cumple |
| `inbox_cursor` | 200 / 500 / 1000 | 485.2 [483.9–500.8] | 581.1 [561.5–594.6] | 626.7 [593.7–630.9] | 10.00 | 0.00 % | 0 | no cumple, no cumple, no cumple |
| `inbox_department` | 200 / 500 / 1000 | 3115.1 [3090.5–3284.6] | 4824.7 [4755.1–5052.0] | 5128.2 [5055.6–5313.7] | 3.08 | 0.00 % | 0 | no cumple, no cumple, no cumple |
| `map_center` | 300 / 800 / 1500 | 509.9 [313.0–511.6] | 602.7 [594.7–681.1] | 638.7 [627.5–969.4] | 10.00 | 0.00 % | 0 | no cumple, no cumple, no cumple |
| `map_city` | 300 / 800 / 1500 | 893.3 [884.6–918.7] | 1731.5 [1714.5–1733.1] | 1827.2 [1790.1–1852.7] | 7.96 | 0.00 % | 0 | no cumple, no cumple, no cumple |
| `create_incident` | 300 / 800 / 1500 | 6.2 [6.1–6.3] | 9.2 [9.0–9.8] | 11.2 [11.0–12.3] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |

#### RQ-06: base frente a sin-indices

| Operación | Diferencia de p95 (ms) | Rango entre repeticiones (ms) | Resultado |
|---|---|---|---|
| `inbox_default` | -487.8 | 39.3 | fuera del rango |
| `inbox_filtered` | -464.1 | 37.2 | fuera del rango |
| `inbox_cursor` | -570.9 | 33.1 | fuera del rango |
| `inbox_department` | -4026.1 | 297.0 | fuera del rango |
| `map_center` | -494.3 | 86.3 | fuera del rango |
| `map_city` | -1624.9 | 18.7 | fuera del rango |
| `mine_filtered_desc` | — | — | no verificable |
| `mine_filtered_asc` | — | — | no verificable |
| `mine_deep` | — | — | no verificable |
| `attachments_first` | — | — | no verificable |
| `attachments_cursor` | — | — | no verificable |
| `comments_first` | — | — | no verificable |
| `comments_cursor` | — | — | no verificable |
| `create_incident` | 0.7 | 2.0 | dentro del rango |
