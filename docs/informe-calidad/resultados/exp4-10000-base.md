### base

- Código: v0.2.1
- Datos: 10000 incidencias, huella 8ff0b4faa780
- Kit 1.1.0, SLO del 2026-12-08, k6 v1.2.2
- Máquina 3c57d7c27736 (16 CPU, 31 GiB), perfiles dev,perf
- Repeticiones: 20261231T010409Z-r1, 20261231T015009Z-r2, 20261231T023608Z-r3

Mediana de las repeticiones y, entre corchetes, mínimo y máximo, en ms. Fase de medida.

| Operación | SLO p50 / p95 / p99 | p50 | p95 | p99 | pet./s | Errores HTTP | Fallos funcionales | SLO por repetición |
|---|---|---|---|---|---|---|---|---|
| `inbox_default` | 200 / 500 / 1000 | 6.1 [5.9–6.1] | 11.6 [10.8–12.2] | 13.2 [12.4–13.3] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_filtered` | 200 / 500 / 1000 | 7.6 [7.3–7.8] | 13.7 [13.4–13.9] | 15.5 [15.4–16.3] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_cursor` | 200 / 500 / 1000 | 5.7 [5.4–5.9] | 7.3 [7.0–7.9] | 9.5 [8.7–12.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_department` | 200 / 500 / 1000 | 14.9 [14.9–15.0] | 20.0 [18.7–22.8] | 25.0 [22.5–25.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_center` | 300 / 800 / 1500 | 12.6 [12.4–12.7] | 15.7 [15.6–20.9] | 18.9 [18.0–26.1] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_city` | 300 / 800 / 1500 | 9.2 [9.1–9.3] | 11.4 [11.4–11.9] | 12.9 [12.7–13.2] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `mine_filtered_desc` | 200 / 500 / 1000 | 3.0 [3.0–3.1] | 4.1 [4.1–4.5] | 5.1 [4.7–6.2] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `mine_filtered_asc` | 200 / 500 / 1000 | 2.6 [2.6–2.7] | 3.6 [3.5–3.9] | 4.5 [4.3–4.7] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `mine_deep` | 200 / 500 / 1000 | 2.3 [2.2–2.3] | 3.1 [3.0–3.2] | 3.5 [3.3–3.9] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `attachments_first` | 200 / 500 / 1000 | 2.8 [2.5–2.8] | 3.9 [3.4–3.9] | 4.5 [3.9–4.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `attachments_cursor` | 200 / 500 / 1000 | 2.7 [2.5–2.9] | 3.4 [3.4–3.8] | 4.3 [3.7–4.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `comments_first` | 200 / 500 / 1000 | 2.5 [2.3–2.5] | 3.2 [3.2–3.3] | 4.4 [3.4–5.1] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `comments_cursor` | 200 / 500 / 1000 | 2.6 [2.5–2.7] | 3.6 [3.3–3.7] | 4.4 [4.1–5.0] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `create_incident` | 300 / 800 / 1500 | 6.0 [6.0–6.5] | 9.3 [9.0–10.0] | 11.2 [10.6–11.9] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
