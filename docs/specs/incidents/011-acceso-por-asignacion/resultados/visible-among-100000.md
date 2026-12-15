# Coste de visibleAmong con 1001 ids: 100000 incidencias

- Medido el 2026-12-15T11:14:09.142Z con `node scripts/volume-data/visible-among-cost.mjs --size 100000 --raw`.
- Datos: semilla 42, fecha de referencia 2026-11-01, huella `3c9f92d4a1aa9252e85b7bb2327074dfb4d7a8e2baf3b4cee8d3a7f253695a4f`.
- PostgreSQL 16.15 (Debian 16.15-1.pgdg13+2): `shared_buffers` 128MB, `work_mem` 4MB, `random_page_cost` 4.
- Equipo: AMD Ryzen 7 5825U with Radeon Graphics, 16 hilos, 31 GB de RAM.
- Técnico 15, con los departamentos 3, 5.
- 2 ejecuciones de calentamiento descartadas y 30 medidas por caso y plan. Mediana y p95 (rango más cercano) en ms, sobre ejecución más planificación.

## findActiveIncidentIdsIn (las asignaciones vigentes del lote)

| Caso | Plan | Lectura | Filas | Ejecución med. | Ejecución p95 | Planificación med. | Planificación p95 | Total med. | Total p95 |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|
| 1001 ids, todos del técnico | custom | Index Scan (assignments_incident_active_idx) | 1001 | 3.532 | 4.547 | 2.712 | 3.393 | 6.237 | 7.406 |
| 1001 ids, 5 del técnico | custom | Index Scan (assignments_incident_active_idx) | 5 | 3.309 | 3.751 | 2.678 | 3.003 | 5.979 | 6.815 |
| 1001 ids, todos del técnico | generic | Index Scan (assignments_incident_active_idx) | 1001 | 3.673 | 4.132 | 1.788 | 2.070 | 5.462 | 6.020 |
| 1001 ids, 5 del técnico | generic | Index Scan (assignments_incident_active_idx) | 5 | 3.571 | 5.808 | 1.916 | 2.785 | 5.476 | 8.512 |

## departmentIdsOf (los departamentos del técnico)

| Plan | Lectura | Filas | Total med. | Total p95 |
|---|---|---:|---:|---:|
| custom | Seq Scan, Seq Scan, Index Scan (users_pkey) | 2 | 0.441 | 0.616 |
| generic | Seq Scan, Seq Scan, Index Scan (users_pkey) | 2 | 0.116 | 0.161 |

## visibleAmong entero (las dos lecturas, sumadas ejecución a ejecución)

| Caso | Plan | Total med. | Total p95 |
|---|---|---:|---:|
| 1001 ids, todos del técnico | custom | 6.708 | 7.880 |
| 1001 ids, 5 del técnico | custom | 6.417 | 7.255 |
| 1001 ids, todos del técnico | generic | 5.574 | 6.131 |
| 1001 ids, 5 del técnico | generic | 5.603 | 8.637 |

## Medidas ordenadas (ms, ejecución más planificación)

- todos-visibles (custom), findActiveIncidentIdsIn: 5.701 5.781 5.906 5.983 5.987 5.994 6.003 6.016 6.042 6.121 6.122 6.122 6.168 6.23 6.232 6.242 6.294 6.319 6.327 6.337 6.434 6.562 6.594 6.635 6.662 6.676 6.87 7.2 7.406 8.414
- todos-visibles (custom), departmentIdsOf: 0.328 0.335 0.349 0.353 0.36 0.386 0.393 0.394 0.408 0.419 0.428 0.431 0.434 0.44 0.441 0.441 0.442 0.456 0.473 0.474 0.479 0.481 0.489 0.491 0.545 0.555 0.577 0.613 0.616 0.731
- todos-visibles (custom), visibleAmong entero: 6.175 6.182 6.255 6.369 6.409 6.434 6.492 6.521 6.53 6.532 6.55 6.577 6.592 6.599 6.647 6.769 6.775 6.807 6.852 6.892 6.907 6.996 7.035 7.167 7.198 7.251 7.275 7.641 7.88 8.833
- pocos-visibles (custom), findActiveIncidentIdsIn: 5.51 5.631 5.663 5.712 5.728 5.741 5.775 5.777 5.779 5.837 5.907 5.909 5.913 5.95 5.971 5.986 6.006 6.009 6.061 6.075 6.132 6.142 6.206 6.208 6.212 6.277 6.447 6.463 6.815 6.89
- pocos-visibles (custom), departmentIdsOf: 0.328 0.335 0.349 0.353 0.36 0.386 0.393 0.394 0.408 0.419 0.428 0.431 0.434 0.44 0.441 0.441 0.442 0.456 0.473 0.474 0.479 0.481 0.489 0.491 0.545 0.555 0.577 0.613 0.616 0.731
- pocos-visibles (custom), visibleAmong entero: 6.063 6.094 6.12 6.131 6.135 6.186 6.241 6.256 6.27 6.296 6.299 6.324 6.379 6.382 6.391 6.443 6.484 6.489 6.526 6.536 6.619 6.623 6.647 6.668 6.685 6.691 6.889 7.008 7.255 7.364
- todos-visibles (generic), findActiveIncidentIdsIn: 5.042 5.062 5.143 5.218 5.223 5.251 5.27 5.27 5.289 5.302 5.355 5.356 5.384 5.421 5.446 5.478 5.516 5.557 5.635 5.653 5.666 5.688 5.726 5.774 5.787 5.872 5.965 5.981 6.02 6.182
- todos-visibles (generic), departmentIdsOf: 0.087 0.089 0.093 0.097 0.099 0.099 0.099 0.1 0.103 0.103 0.105 0.108 0.111 0.113 0.115 0.117 0.125 0.129 0.132 0.134 0.136 0.137 0.139 0.143 0.144 0.144 0.145 0.147 0.161 0.189
- todos-visibles (generic), visibleAmong entero: 5.162 5.231 5.287 5.321 5.356 5.367 5.37 5.376 5.413 5.415 5.472 5.488 5.492 5.524 5.535 5.612 5.677 5.696 5.765 5.779 5.789 5.833 5.841 5.911 5.916 5.965 6.08 6.09 6.131 6.281
- pocos-visibles (generic), findActiveIncidentIdsIn: 5.188 5.206 5.25 5.265 5.277 5.281 5.341 5.346 5.363 5.37 5.37 5.413 5.441 5.449 5.45 5.502 5.518 5.576 5.594 5.634 5.659 6 6.001 6.017 6.18 6.49 6.557 7.341 8.512 8.593
- pocos-visibles (generic), departmentIdsOf: 0.087 0.089 0.093 0.097 0.099 0.099 0.099 0.1 0.103 0.103 0.105 0.108 0.111 0.113 0.115 0.117 0.125 0.129 0.132 0.134 0.136 0.137 0.139 0.143 0.144 0.144 0.145 0.147 0.161 0.189
- pocos-visibles (generic), visibleAmong entero: 5.305 5.335 5.358 5.364 5.378 5.392 5.476 5.478 5.48 5.499 5.53 5.531 5.555 5.585 5.594 5.611 5.638 5.687 5.733 5.783 5.793 6.088 6.089 6.12 6.317 6.633 6.701 7.441 8.637 8.696

