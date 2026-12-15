# Coste de visibleAmong con 501 ids: 100000 incidencias

- Medido el 2026-12-15T11:29:29.625Z con `node scripts/volume-data/visible-among-cost.mjs --size 100000 --batch 501 --raw`.
- Datos: semilla 42, fecha de referencia 2026-11-01, huella `3c9f92d4a1aa9252e85b7bb2327074dfb4d7a8e2baf3b4cee8d3a7f253695a4f`.
- PostgreSQL 16.15 (Debian 16.15-1.pgdg13+2): `shared_buffers` 128MB, `work_mem` 4MB, `random_page_cost` 4.
- Equipo: AMD Ryzen 7 5825U with Radeon Graphics, 16 hilos, 31 GB de RAM.
- Técnico 15, con los departamentos 3, 5.
- 2 ejecuciones de calentamiento descartadas y 30 medidas por caso y plan. Mediana y p95 (rango más cercano) en ms, sobre ejecución más planificación.

## findActiveIncidentIdsIn (las asignaciones vigentes del lote)

| Caso | Plan | Lectura | Filas | Ejecución med. | Ejecución p95 | Planificación med. | Planificación p95 | Total med. | Total p95 |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|
| 501 ids, todos del técnico | custom | Index Scan (assignments_incident_active_idx) | 501 | 1.991 | 2.541 | 1.416 | 1.703 | 3.447 | 4.135 |
| 501 ids, 5 del técnico | custom | Index Scan (assignments_incident_active_idx) | 5 | 2.136 | 2.651 | 1.772 | 2.298 | 3.958 | 4.768 |
| 501 ids, todos del técnico | generic | Index Scan (assignments_incident_active_idx) | 501 | 2.535 | 4.057 | 1.154 | 1.924 | 3.723 | 5.787 |
| 501 ids, 5 del técnico | generic | Index Scan (assignments_incident_active_idx) | 5 | 2.035 | 2.413 | 0.922 | 1.109 | 2.956 | 3.470 |

## departmentIdsOf (los departamentos del técnico)

| Plan | Lectura | Filas | Total med. | Total p95 |
|---|---|---:|---:|---:|
| custom | Seq Scan, Seq Scan, Index Scan (users_pkey) | 2 | 0.462 | 0.608 |
| generic | Seq Scan, Seq Scan, Index Scan (users_pkey) | 2 | 0.166 | 0.856 |

## visibleAmong entero (las dos lecturas, sumadas ejecución a ejecución)

| Caso | Plan | Total med. | Total p95 |
|---|---|---:|---:|
| 501 ids, todos del técnico | custom | 3.883 | 4.459 |
| 501 ids, 5 del técnico | custom | 4.400 | 5.255 |
| 501 ids, todos del técnico | generic | 4.020 | 5.970 |
| 501 ids, 5 del técnico | generic | 3.178 | 3.964 |

## Medidas ordenadas (ms, ejecución más planificación)

- todos-visibles (custom), findActiveIncidentIdsIn: 2.825 2.943 2.961 3.165 3.227 3.281 3.293 3.319 3.334 3.336 3.352 3.353 3.386 3.409 3.422 3.471 3.483 3.488 3.489 3.534 3.628 3.68 3.725 3.774 3.779 3.814 3.863 4.078 4.135 4.146
- todos-visibles (custom), departmentIdsOf: 0.313 0.345 0.349 0.356 0.37 0.39 0.406 0.419 0.424 0.436 0.44 0.442 0.445 0.456 0.458 0.465 0.466 0.487 0.497 0.502 0.509 0.519 0.525 0.528 0.53 0.543 0.543 0.551 0.608 0.86
- todos-visibles (custom), visibleAmong entero: 3.486 3.486 3.571 3.646 3.683 3.685 3.809 3.81 3.838 3.839 3.84 3.849 3.861 3.861 3.88 3.887 3.901 3.953 3.976 3.986 4.146 4.149 4.171 4.219 4.227 4.25 4.393 4.423 4.459 4.591
- pocos-visibles (custom), findActiveIncidentIdsIn: 3.32 3.345 3.391 3.409 3.427 3.475 3.603 3.617 3.649 3.674 3.7 3.858 3.931 3.941 3.946 3.969 4 4.089 4.109 4.126 4.264 4.306 4.332 4.332 4.451 4.473 4.561 4.591 4.768 4.915
- pocos-visibles (custom), departmentIdsOf: 0.313 0.345 0.349 0.356 0.37 0.39 0.406 0.419 0.424 0.436 0.44 0.442 0.445 0.456 0.458 0.465 0.466 0.487 0.497 0.502 0.509 0.519 0.525 0.528 0.53 0.543 0.543 0.551 0.608 0.86
- pocos-visibles (custom), visibleAmong entero: 3.704 3.85 3.851 3.915 3.97 3.973 3.998 4.059 4.193 4.205 4.228 4.314 4.316 4.316 4.36 4.44 4.465 4.479 4.606 4.67 4.677 4.768 4.798 4.896 4.897 4.914 5.093 5.104 5.255 5.44
- todos-visibles (generic), findActiveIncidentIdsIn: 2.44 2.483 2.588 2.612 2.631 2.911 3.061 3.131 3.132 3.166 3.223 3.253 3.645 3.661 3.692 3.754 3.989 4.127 4.159 4.26 4.343 4.708 4.758 4.839 5.145 5.184 5.331 5.392 5.787 5.981
- todos-visibles (generic), departmentIdsOf: 0.132 0.133 0.136 0.138 0.139 0.143 0.145 0.145 0.146 0.147 0.147 0.149 0.152 0.153 0.165 0.166 0.171 0.182 0.183 0.184 0.193 0.237 0.292 0.298 0.369 0.412 0.616 0.746 0.856 2.084
- todos-visibles (generic), visibleAmong entero: 2.578 2.764 2.797 3.095 3.302 3.319 3.339 3.353 3.356 3.544 3.551 3.81 3.839 3.882 3.886 4.154 4.295 4.488 4.672 4.743 4.853 4.901 4.986 5.006 5.284 5.33 5.524 5.761 5.97 6.163
- pocos-visibles (generic), findActiveIncidentIdsIn: 2.643 2.671 2.732 2.738 2.749 2.813 2.82 2.859 2.866 2.881 2.882 2.89 2.914 2.925 2.954 2.957 2.996 3.008 3.01 3.029 3.068 3.108 3.18 3.186 3.187 3.187 3.27 3.381 3.47 3.47
- pocos-visibles (generic), departmentIdsOf: 0.132 0.133 0.136 0.138 0.139 0.143 0.145 0.145 0.146 0.147 0.147 0.149 0.152 0.153 0.165 0.166 0.171 0.182 0.183 0.184 0.193 0.237 0.292 0.298 0.369 0.412 0.616 0.746 0.856 2.084
- pocos-visibles (generic), visibleAmong entero: 2.781 2.823 2.914 2.952 2.973 2.975 3.027 3.059 3.074 3.097 3.101 3.118 3.123 3.153 3.176 3.18 3.192 3.201 3.271 3.312 3.334 3.369 3.419 3.552 3.606 3.612 3.612 3.762 3.964 5.271

