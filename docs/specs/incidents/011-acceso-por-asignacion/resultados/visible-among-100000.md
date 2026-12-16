# Coste de visibleAmong con 1001 ids: 100000 incidencias

- Medido el 2026-12-15T11:29:06.247Z con `node scripts/volume-data/visible-among-cost.mjs --size 100000 --raw`.
- Datos: semilla 42, fecha de referencia 2026-11-01, huella `3c9f92d4a1aa9252e85b7bb2327074dfb4d7a8e2baf3b4cee8d3a7f253695a4f`.
- PostgreSQL 16.15 (Debian 16.15-1.pgdg13+2): `shared_buffers` 128MB, `work_mem` 4MB, `random_page_cost` 4.
- Equipo: AMD Ryzen 7 5825U with Radeon Graphics, 16 hilos, 31 GB de RAM.
- Técnico 15, con los departamentos 3, 5.
- 2 ejecuciones de calentamiento descartadas y 30 medidas por caso y plan. Mediana y p95 (rango más cercano) en ms, sobre ejecución más planificación.

## findActiveIncidentIdsIn (las asignaciones vigentes del lote)

| Caso | Plan | Lectura | Filas | Ejecución med. | Ejecución p95 | Planificación med. | Planificación p95 | Total med. | Total p95 |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|
| 1001 ids, todos del técnico | custom | Index Scan (assignments_incident_active_idx) | 1001 | 3.267 | 3.804 | 2.727 | 3.161 | 6.024 | 6.911 |
| 1001 ids, 5 del técnico | custom | Index Scan (assignments_incident_active_idx) | 5 | 2.942 | 3.247 | 2.516 | 2.804 | 5.452 | 5.989 |
| 1001 ids, todos del técnico | generic | Index Scan (assignments_incident_active_idx) | 1001 | 3.875 | 5.903 | 1.976 | 3.321 | 5.867 | 9.736 |
| 1001 ids, 5 del técnico | generic | Index Scan (assignments_incident_active_idx) | 5 | 3.265 | 3.728 | 1.791 | 2.080 | 5.077 | 5.754 |

## departmentIdsOf (los departamentos del técnico)

| Plan | Lectura | Filas | Total med. | Total p95 |
|---|---|---:|---:|---:|
| custom | Seq Scan, Seq Scan, Index Scan (users_pkey) | 2 | 0.424 | 0.603 |
| generic | Seq Scan, Seq Scan, Index Scan (users_pkey) | 2 | 0.133 | 0.287 |

## visibleAmong entero (las dos lecturas, sumadas ejecución a ejecución)

| Caso | Plan | Total med. | Total p95 |
|---|---|---:|---:|
| 1001 ids, todos del técnico | custom | 6.370 | 7.427 |
| 1001 ids, 5 del técnico | custom | 5.884 | 6.491 |
| 1001 ids, todos del técnico | generic | 6.023 | 9.932 |
| 1001 ids, 5 del técnico | generic | 5.216 | 5.997 |

## Medidas ordenadas (ms, ejecución más planificación)

- todos-visibles (custom), findActiveIncidentIdsIn: 5.389 5.403 5.416 5.468 5.475 5.723 5.751 5.793 5.801 5.804 5.814 5.851 5.956 5.963 6.023 6.025 6.033 6.052 6.057 6.078 6.216 6.261 6.376 6.386 6.441 6.494 6.545 6.581 6.911 7.19
- todos-visibles (custom), departmentIdsOf: 0.315 0.327 0.339 0.348 0.353 0.362 0.367 0.368 0.385 0.387 0.397 0.41 0.41 0.41 0.412 0.435 0.444 0.455 0.471 0.473 0.475 0.502 0.511 0.516 0.551 0.552 0.561 0.57 0.603 0.823
- todos-visibles (custom), visibleAmong entero: 5.799 5.891 5.923 5.948 5.955 6.091 6.161 6.186 6.211 6.238 6.283 6.295 6.311 6.315 6.362 6.378 6.464 6.492 6.531 6.636 6.648 6.753 6.786 6.822 6.938 6.943 6.992 7.368 7.427 7.661
- pocos-visibles (custom), findActiveIncidentIdsIn: 5.085 5.165 5.176 5.244 5.255 5.26 5.274 5.291 5.311 5.338 5.345 5.385 5.412 5.414 5.447 5.456 5.465 5.515 5.515 5.529 5.571 5.649 5.666 5.713 5.74 5.806 5.831 5.865 5.989 6.113
- pocos-visibles (custom), departmentIdsOf: 0.315 0.327 0.339 0.348 0.353 0.362 0.367 0.368 0.385 0.387 0.397 0.41 0.41 0.41 0.412 0.435 0.444 0.455 0.471 0.473 0.475 0.502 0.511 0.516 0.551 0.552 0.561 0.57 0.603 0.823
- pocos-visibles (custom), visibleAmong entero: 5.552 5.558 5.571 5.575 5.627 5.65 5.665 5.692 5.757 5.776 5.78 5.813 5.832 5.843 5.86 5.908 5.911 5.912 6.033 6.066 6.09 6.184 6.241 6.25 6.251 6.252 6.275 6.394 6.491 6.548
- todos-visibles (generic), findActiveIncidentIdsIn: 4.72 5.356 5.445 5.468 5.518 5.572 5.623 5.628 5.659 5.693 5.719 5.742 5.849 5.853 5.856 5.877 5.894 5.936 6.012 6.073 6.258 6.495 6.887 6.899 6.902 7.012 7.042 8.187 9.736 11.09
- todos-visibles (generic), departmentIdsOf: 0.119 0.12 0.121 0.123 0.123 0.123 0.125 0.125 0.125 0.128 0.128 0.13 0.13 0.131 0.131 0.135 0.135 0.137 0.137 0.138 0.139 0.14 0.142 0.142 0.148 0.196 0.229 0.271 0.287 0.356
- todos-visibles (generic), visibleAmong entero: 4.843 5.495 5.58 5.589 5.653 5.702 5.758 5.76 5.818 5.861 5.867 5.888 5.979 6.001 6.015 6.031 6.067 6.12 6.135 6.198 6.398 6.623 7.03 7.143 7.161 7.174 7.255 8.329 9.932 11.21
- pocos-visibles (generic), findActiveIncidentIdsIn: 4.34 4.397 4.411 4.465 4.585 4.594 4.613 4.689 4.721 4.847 4.918 4.951 5.016 5.066 5.075 5.078 5.099 5.147 5.183 5.253 5.26 5.281 5.44 5.488 5.518 5.563 5.637 5.71 5.754 5.83
- pocos-visibles (generic), departmentIdsOf: 0.119 0.12 0.121 0.123 0.123 0.123 0.125 0.125 0.125 0.128 0.128 0.13 0.13 0.131 0.131 0.135 0.135 0.137 0.137 0.138 0.139 0.14 0.142 0.142 0.148 0.196 0.229 0.271 0.287 0.356
- pocos-visibles (generic), visibleAmong entero: 4.471 4.534 4.59 4.64 4.727 4.733 4.741 4.826 4.851 4.978 5.06 5.086 5.151 5.189 5.213 5.218 5.247 5.277 5.378 5.385 5.409 5.454 5.563 5.611 5.683 5.714 5.758 5.949 5.997 6.11

