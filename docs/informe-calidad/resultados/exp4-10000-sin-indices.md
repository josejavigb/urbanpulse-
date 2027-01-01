### sin-indices

- Código: v0.2.1
- Datos: 10000 incidencias, huella 8ff0b4faa780
- Kit 1.1.0, SLO del 2026-12-08, k6 v1.2.2
- Máquina 3c57d7c27736 (16 CPU, 31 GiB), perfiles dev,perf
- Repeticiones: 20261231T032208Z-r1, 20261231T034522Z-r2, 20261231T040839Z-r3

Mediana de las repeticiones y, entre corchetes, mínimo y máximo, en ms. Fase de medida.

| Operación | SLO p50 / p95 / p99 | p50 | p95 | p99 | pet./s | Errores HTTP | Fallos funcionales | SLO por repetición |
|---|---|---|---|---|---|---|---|---|
| `inbox_default` | 200 / 500 / 1000 | 8.1 [7.9–8.1] | 14.3 [14.0–14.3] | 17.0 [15.4–17.9] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_filtered` | 200 / 500 / 1000 | 7.4 [7.4–7.5] | 10.0 [9.3–12.5] | 15.1 [13.3–15.6] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_cursor` | 200 / 500 / 1000 | 7.1 [6.9–7.1] | 9.0 [8.8–9.8] | 12.4 [10.4–14.5] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_department` | 200 / 500 / 1000 | 24.2 [23.8–24.8] | 30.2 [28.2–41.5] | 35.9 [32.5–45.7] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_center` | 300 / 800 / 1500 | 12.4 [12.3–12.7] | 16.4 [15.5–18.0] | 17.8 [17.4–20.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_city` | 300 / 800 / 1500 | 17.4 [17.4–18.8] | 21.9 [21.8–22.2] | 25.7 [24.1–27.4] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `create_incident` | 300 / 800 / 1500 | 6.1 [6.0–6.2] | 9.1 [8.7–9.3] | 11.6 [10.5–11.7] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |

#### RQ-06: base frente a sin-indices

| Operación | Diferencia de p95 (ms) | Rango entre repeticiones (ms) | Resultado |
|---|---|---|---|
| `inbox_default` | -2.6 | 1.4 | fuera del rango |
| `inbox_filtered` | 3.7 | 3.2 | fuera del rango |
| `inbox_cursor` | -1.7 | 1.0 | fuera del rango |
| `inbox_department` | -10.2 | 13.3 | dentro del rango |
| `map_center` | -0.6 | 5.3 | dentro del rango |
| `map_city` | -10.5 | 0.5 | fuera del rango |
| `mine_filtered_desc` | — | — | no verificable |
| `mine_filtered_asc` | — | — | no verificable |
| `mine_deep` | — | — | no verificable |
| `attachments_first` | — | — | no verificable |
| `attachments_cursor` | — | — | no verificable |
| `comments_first` | — | — | no verificable |
| `comments_cursor` | — | — | no verificable |
| `create_incident` | 0.3 | 1.0 | dentro del rango |
