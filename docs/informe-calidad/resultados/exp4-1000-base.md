### base

- Código: v0.2.1
- Datos: 1000 incidencias, huella 1d31eae5d68d
- Kit 1.1.0, SLO del 2026-12-08, k6 v1.2.2
- Máquina 3c57d7c27736 (16 CPU, 31 GiB), perfiles dev,perf
- Repeticiones: 20261230T213625Z-r1, 20261230T222224Z-r2, 20261230T230825Z-r3

Mediana de las repeticiones y, entre corchetes, mínimo y máximo, en ms. Fase de medida.

| Operación | SLO p50 / p95 / p99 | p50 | p95 | p99 | pet./s | Errores HTTP | Fallos funcionales | SLO por repetición |
|---|---|---|---|---|---|---|---|---|
| `inbox_default` | 200 / 500 / 1000 | 6.3 [6.3–6.9] | 11.0 [10.6–12.1] | 14.3 [14.0–14.7] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_filtered` | 200 / 500 / 1000 | 5.7 [5.5–6.7] | 7.5 [7.2–8.6] | 12.4 [9.7–12.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_cursor` | 200 / 500 / 1000 | 5.0 [4.9–5.6] | 6.6 [6.4–7.2] | 10.6 [9.1–10.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `inbox_department` | 200 / 500 / 1000 | 9.7 [9.6–11.0] | 13.9 [11.8–15.4] | 16.0 [13.4–19.0] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_center` | 300 / 800 / 1500 | 6.5 [6.1–6.7] | 9.3 [8.7–9.8] | 10.5 [10.4–10.9] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `map_city` | 300 / 800 / 1500 | 10.0 [9.9–10.1] | 12.8 [12.3–13.0] | 13.8 [13.8–15.2] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `mine_filtered_desc` | 200 / 500 / 1000 | 2.9 [2.7–3.0] | 4.0 [3.9–4.8] | 4.6 [4.4–5.8] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `mine_filtered_asc` | 200 / 500 / 1000 | 2.8 [2.6–2.8] | 3.7 [3.5–3.8] | 4.2 [3.8–4.4] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `mine_deep` | 200 / 500 / 1000 | 2.1 [2.0–2.2] | 2.9 [2.9–3.0] | 3.2 [3.2–3.6] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `attachments_first` | 200 / 500 / 1000 | 2.7 [2.6–2.7] | 3.5 [3.4–3.7] | 4.2 [3.9–4.2] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `attachments_cursor` | 200 / 500 / 1000 | 2.8 [2.7–2.9] | 3.6 [3.5–3.8] | 4.9 [4.5–5.0] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `comments_first` | 200 / 500 / 1000 | 2.5 [2.4–2.5] | 3.3 [3.2–3.4] | 4.0 [3.7–4.3] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `comments_cursor` | 200 / 500 / 1000 | 2.7 [2.6–2.7] | 3.4 [3.3–3.6] | 3.9 [3.7–5.4] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
| `create_incident` | 300 / 800 / 1500 | 6.3 [6.1–6.4] | 9.2 [8.8–9.7] | 10.7 [10.4–11.2] | 10.00 | 0.00 % | 0 | cumple, cumple, cumple |
