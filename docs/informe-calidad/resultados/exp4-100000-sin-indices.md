### sin-indices

- Código: v0.2.1
- Datos: 100000 incidencias, huella 09acb86afc01
- Kit 1.1.0, SLO del 2026-12-08, k6 v1.2.2
- Máquina 3c57d7c27736 (16 CPU, 31 GiB), perfiles dev,perf
- Repeticiones: 20261231T064954Z-r1, 20261231T071306Z-r2, 20261231T073622Z-r3

Mediana de las repeticiones y, entre corchetes, mínimo y máximo, en ms. Fase de medida.

| Operación | SLO p50 / p95 / p99 | p50 | p95 | p99 | pet./s | Errores HTTP | Fallos funcionales | SLO por repetición |
|---|---|---|---|---|---|---|---|---|
| `inbox_default` | 200 / 500 / 1000 | 31.8 [31.3–31.9] | 39.5 [37.7–40.2] | 43.4 [40.9–47.3] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_filtered` | 200 / 500 / 1000 | 32.8 [32.5–33.1] | 40.3 [38.9–47.6] | 49.8 [44.8–55.0] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_cursor` | 200 / 500 / 1000 | 36.5 [34.7–37.4] | 47.1 [46.0–49.7] | 51.7 [51.5–56.1] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_department` | 200 / 500 / 1000 | 256.5 [255.6–269.7] | 299.0 [298.3–344.2] | 318.5 [316.1–364.3] | 10.00 | 0.00 % | 0 | no cumple, no cumple, no cumple |
| `map_center` | 300 / 800 / 1500 | 48.6 [46.2–48.8] | 59.0 [57.9–62.0] | 67.1 [63.0–73.1] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_city` | 300 / 800 / 1500 | 111.2 [110.6–112.8] | 137.9 [135.4–148.4] | 155.3 [150.6–166.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `create_incident` | 300 / 800 / 1500 | 6.0 [6.0–6.1] | 8.6 [8.1–9.6] | 11.0 [10.4–11.2] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |

#### RQ-06: base frente a sin-indices

| Operación | Diferencia de p95 (ms) | Rango entre repeticiones (ms) | Resultado |
|---|---|---|---|
| `inbox_default` | -27.0 | 2.6 | fuera del rango |
| `inbox_filtered` | -32.2 | 8.8 | fuera del rango |
| `inbox_cursor` | -39.5 | 3.8 | fuera del rango |
| `inbox_department` | -242.5 | 45.9 | fuera del rango |
| `map_center` | -36.4 | 4.0 | fuera del rango |
| `map_city` | -117.9 | 13.0 | fuera del rango |
| `mine_filtered_desc` | — | — | no verificable |
| `mine_filtered_asc` | — | — | no verificable |
| `mine_deep` | — | — | no verificable |
| `attachments_first` | — | — | no verificable |
| `attachments_cursor` | — | — | no verificable |
| `comments_first` | — | — | no verificable |
| `comments_cursor` | — | — | no verificable |
| `create_incident` | 0.6 | 1.5 | dentro del rango |
