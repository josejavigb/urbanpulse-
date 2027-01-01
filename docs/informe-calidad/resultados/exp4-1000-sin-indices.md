### sin-indices

- Código: v0.2.1
- Datos: 1000 incidencias, huella 1d31eae5d68d
- Kit 1.1.0, SLO del 2026-12-08, k6 v1.2.2
- Máquina 3c57d7c27736 (16 CPU, 31 GiB), perfiles dev,perf
- Repeticiones: 20261230T235424Z-r1, 20261231T001737Z-r2, 20261231T004054Z-r3

Mediana de las repeticiones y, entre corchetes, mínimo y máximo, en ms. Fase de medida.

| Operación | SLO p50 / p95 / p99 | p50 | p95 | p99 | pet./s | Errores HTTP | Fallos funcionales | SLO por repetición |
|---|---|---|---|---|---|---|---|---|
| `inbox_default` | 200 / 500 / 1000 | 6.2 [5.7–6.3] | 10.9 [10.8–11.2] | 12.3 [12.2–12.3] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_filtered` | 200 / 500 / 1000 | 5.6 [5.6–5.7] | 7.7 [7.3–7.9] | 10.7 [8.8–11.0] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_cursor` | 200 / 500 / 1000 | 5.0 [4.8–5.1] | 6.4 [6.3–6.4] | 9.2 [9.2–9.5] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_department` | 200 / 500 / 1000 | 8.6 [8.6–9.5] | 11.2 [11.1–13.3] | 13.2 [13.0–14.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_center` | 300 / 800 / 1500 | 6.5 [6.1–6.6] | 8.9 [8.8–9.1] | 10.3 [10.0–10.9] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_city` | 300 / 800 / 1500 | 9.8 [9.7–10.0] | 12.2 [12.2–12.5] | 13.4 [13.0–13.5] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `create_incident` | 300 / 800 / 1500 | 6.5 [6.1–6.5] | 9.6 [9.6–9.7] | 11.4 [10.8–11.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |

#### RQ-06: base frente a sin-indices

| Operación | Diferencia de p95 (ms) | Rango entre repeticiones (ms) | Resultado |
|---|---|---|---|
| `inbox_default` | 0.1 | 1.5 | dentro del rango |
| `inbox_filtered` | -0.2 | 1.4 | dentro del rango |
| `inbox_cursor` | 0.2 | 0.8 | dentro del rango |
| `inbox_department` | 2.7 | 3.5 | dentro del rango |
| `map_center` | 0.3 | 1.1 | dentro del rango |
| `map_city` | 0.6 | 0.7 | dentro del rango |
| `mine_filtered_desc` | — | — | no verificable |
| `mine_filtered_asc` | — | — | no verificable |
| `mine_deep` | — | — | no verificable |
| `attachments_first` | — | — | no verificable |
| `attachments_cursor` | — | — | no verificable |
| `comments_first` | — | — | no verificable |
| `comments_cursor` | — | — | no verificable |
| `create_incident` | -0.4 | 0.9 | dentro del rango |
