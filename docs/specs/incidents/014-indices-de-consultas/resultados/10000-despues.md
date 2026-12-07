# Planes de incidents: 10000 incidencias, despues

- Script: explain-1. Medido el 2026-12-05T16:19:24.871Z.
- Datos: semilla 42, fecha de referencia 2026-11-01, huella `9622d5d370f6cbe3e936dd83c1ddfa72b6bf0fb674440c23bd29f4ce931172ad`.
- PostgreSQL 16.15 (Debian 16.15-1.pgdg13+2): `shared_buffers` 128MB, `work_mem` 4MB, `random_page_cost` 4.
- Equipo: AMD Ryzen 7 5825U with Radeon Graphics, 16 hilos, 31 GB de RAM.
- Mediana de 3 ejecuciones tras 1 de calentamiento.
- La migración de índices tardó 1.2 s.

| Consulta | Plan | Mediana (ms) | Planificación (ms) | Lectura | Sort aparte | Filas |
|---|---|---:|---:|---|---|---:|
| c1-staff-first | custom | 0.138 | 0.353 | Index Scan (incidents_open_priority_rank_created_idx) | no | 21 |
| c1-staff-first | generic | 0.756 | 0.081 | Index Scan (incidents_priority_rank_created_idx) | no | 21 |
| c1-staff-filtered | custom | 0.907 | 0.468 | Bitmap Heap Scan | sí | 16 |
| c1-staff-filtered | generic | 8.881 | 0.073 | Index Scan (incidents_priority_rank_created_idx) | no | 16 |
| c1-staff-cursor | custom | 0.658 | 0.635 | Index Scan (incidents_open_priority_rank_created_idx) | no | 21 |
| c1-staff-cursor | generic | 3.341 | 0.067 | Index Scan (incidents_priority_rank_created_idx) | no | 21 |
| c2-map-center | custom | 1.361 | 0.591 | Bitmap Heap Scan | sí | 329 |
| c2-map-center | generic | 7.411 | 0.083 | Seq Scan | sí | 329 |
| c2-map-city | custom | 1.385 | 0.605 | Index Scan (incidents_open_priority_rank_created_idx) | no | 501 |
| c2-map-city | generic | 26.982 | 0.135 | Seq Scan | sí | 501 |
| c2-map-center-filtered | custom | 1.033 | 0.781 | Bitmap Heap Scan | sí | 1 |
| c2-map-center-filtered | generic | 13.17 | 0.252 | Seq Scan | sí | 1 |
| c3-open-in-bounding-box | custom | 0.093 | 0.916 | Index Scan (incidents_open_location_idx) | no | 0 |
| c4-desc-none-first | custom | 0.095 | 0.194 | Index Scan (incidents_reporter_created_idx) | no | 21 |
| c4-desc-none-cursor | custom | 0.309 | 0.438 | Bitmap Heap Scan | sí | 21 |
| c4-desc-status-first | custom | 0.251 | 0.235 | Bitmap Heap Scan | sí | 21 |
| c4-desc-status-category-first | custom | 0.329 | 0.395 | Bitmap Heap Scan | sí | 7 |
| c4-asc-none-first | custom | 0.095 | 0.162 | Index Scan (incidents_reporter_created_idx) | no | 21 |
| c4-asc-status-first | custom | 0.261 | 0.247 | Bitmap Heap Scan | sí | 21 |
| c5-attachments-first | custom | 0.079 | 0.167 | Index Scan (attachments_incident_created_idx) | no | 21 |
| c5-attachments-cursor | custom | 0.716 | 0.372 | Index Scan (attachments_incident_created_idx) | no | 21 |
| c5-comments-first | custom | 0.065 | 0.125 | Index Scan (comments_incident_created_idx) | no | 21 |
| c5-comments-cursor | custom | 0.432 | 0.271 | Index Scan (comments_incident_created_idx) | no | 21 |

Escrituras: insertar 10000 incidencias tarda 251.412 ms (se deshace).

| Índice de incidents | Tamaño (MB) |
|---|---:|
| incidents_open_location_idx | 0.2 |
| incidents_open_priority_rank_created_idx | 0.2 |
| incidents_pkey | 0.4 |
| incidents_priority_rank_created_idx | 0.8 |
| incidents_reporter_created_idx | 0.8 |
