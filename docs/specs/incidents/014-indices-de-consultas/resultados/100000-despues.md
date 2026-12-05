# Planes de incidents: 100000 incidencias, despues

- Script: explain-1. Medido el 2026-12-05T16:20:27.877Z.
- Datos: semilla 42, fecha de referencia 2026-11-01, huella `261fb774e28040b45b02d50cc7d622c76c52ff93c6f08c6c59f8917165a030fc`.
- PostgreSQL 16.15 (Debian 16.15-1.pgdg13+2): `shared_buffers` 128MB, `work_mem` 4MB, `random_page_cost` 4.
- Equipo: AMD Ryzen 7 5825U with Radeon Graphics, 16 hilos, 31 GB de RAM.
- Mediana de 3 ejecuciones tras 1 de calentamiento.
- La migración de índices tardó 1.8 s.

| Consulta | Plan | Mediana (ms) | Planificación (ms) | Lectura | Sort aparte | Filas |
|---|---|---:|---:|---|---|---:|
| c1-staff-first | custom | 0.394 | 0.515 | Index Scan (incidents_open_priority_rank_created_idx) | no | 21 |
| c1-staff-first | generic | 4.388 | 0.063 | Index Scan (incidents_priority_rank_created_idx) | no | 21 |
| c1-staff-filtered | custom | 0.811 | 0.346 | Index Scan (incidents_open_priority_rank_created_idx) | no | 21 |
| c1-staff-filtered | generic | 24.338 | 0.067 | Index Scan (incidents_priority_rank_created_idx) | no | 21 |
| c1-staff-cursor | custom | 6.65 | 0.638 | Index Scan (incidents_open_priority_rank_created_idx) | no | 21 |
| c1-staff-cursor | generic | 41.462 | 0.067 | Index Scan (incidents_priority_rank_created_idx) | no | 21 |
| c2-map-center | custom | 4.693 | 0.474 | Index Scan (incidents_open_priority_rank_created_idx) | no | 501 |
| c2-map-center | generic | 43.192 | 0.083 | Seq Scan | sí | 501 |
| c2-map-city | custom | 0.936 | 0.343 | Index Scan (incidents_open_priority_rank_created_idx) | no | 501 |
| c2-map-city | generic | 67.318 | 0.128 | Seq Scan | sí | 501 |
| c2-map-center-filtered | custom | 9.094 | 0.756 | Bitmap Heap Scan | sí | 26 |
| c2-map-center-filtered | generic | 33.05 | 0.081 | Seq Scan | sí | 26 |
| c3-open-in-bounding-box | custom | 0.164 | 0.374 | Bitmap Heap Scan | no | 3 |
| c4-desc-none-first | custom | 0.119 | 0.654 | Index Scan (incidents_reporter_created_idx) | no | 21 |
| c4-desc-none-cursor | custom | 0.147 | 0.298 | Bitmap Heap Scan | sí | 21 |
| c4-desc-status-first | custom | 0.162 | 0.296 | Index Scan (incidents_reporter_created_idx) | no | 21 |
| c4-desc-status-category-first | custom | 0.144 | 0.201 | Bitmap Heap Scan | sí | 9 |
| c4-asc-none-first | custom | 0.063 | 0.15 | Index Scan (incidents_reporter_created_idx) | no | 21 |
| c4-asc-status-first | custom | 0.092 | 0.185 | Index Scan (incidents_reporter_created_idx) | no | 21 |
| c5-attachments-first | custom | 0.08 | 0.153 | Index Scan (attachments_incident_created_idx) | no | 21 |
| c5-attachments-cursor | custom | 0.341 | 0.195 | Index Scan (attachments_incident_created_idx) | no | 21 |
| c5-comments-first | custom | 0.085 | 0.164 | Index Scan (comments_incident_created_idx) | no | 21 |
| c5-comments-cursor | custom | 0.694 | 0.59 | Index Scan (comments_incident_created_idx) | no | 21 |

Escrituras: insertar 10000 incidencias tarda 384.476 ms (se deshace).

| Índice de incidents | Tamaño (MB) |
|---|---:|
| incidents_open_location_idx | 1.0 |
| incidents_open_priority_rank_created_idx | 1.3 |
| incidents_pkey | 2.4 |
| incidents_priority_rank_created_idx | 5.1 |
| incidents_reporter_created_idx | 5.0 |
