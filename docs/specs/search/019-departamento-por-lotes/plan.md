# Plan · 019 · La bandeja por departamento, por lotes

Spec: [spec.md](spec.md) · Issue: #229

## Pasos

### 1. `lifecycle` responde por lotes

- Ficheros:
  - `lifecycle/domain/AssignmentRepository.java`: `existsByDepartmentIdInAndEndedAtIsNull`. `findActiveIncidentIdsIn` no cambia.
  - `lifecycle/AssignmentService.java`: `assignedAmong` y `hasAssigned`.
- Tests:
  - `AssignmentServiceTest`: con listas vacías no consulta; si la consulta falla, lanza la excepción.
  - `AssignmentIntegrationTest`: con varios departamentos, una reasignada, una cerrada y una sin asignar, `assignedAmong` da lo mismo que `incidentIdsAssignedTo` limitado al lote. `hasAssigned` es falso si el departamento solo tiene asignaciones terminadas.
- Verificar: `./mvnw -q -Dtest='AssignmentServiceTest,AssignmentIntegrationTest' test`
- [x] Hecho

### 2. La bandeja pregunta por cada lote

- Ficheros: `search/StaffIncidentInboxService.java`.
  - `hasAssigned` sustituye a la comprobación de lista vacía.
  - `acceptedIds` recibe los departamentos y llama a `assignedAmong`.
  - Desaparece `assignedTo`.
- Tests:
  - `StaffIncidentInboxServiceTest`: criterios 5, 6 y 7. Los tests que simulan `incidentIdsAssignedTo` pasan a simular los métodos nuevos, con las mismas comprobaciones sobre el resultado.
  - `StaffIncidentInboxIntegrationTest`: criterios 1 a 5, con páginas pequeñas para que el cursor cruce varios lotes.
- Verificar: `./mvnw -q -Dtest='StaffIncidentInbox*,ModularityTests' test`
- [x] Hecho

### 3. La medición

- Ficheros: `scripts/performance/inbox-department/` (guion) y `medicion.md` junto a esta spec.
- Cómo: en [La medición](#la-medición).
- Si no se cumple el criterio 8, se para aquí: D-L8 sigue abierta y se decide con los datos.
- Resultado: se cumple ([medicion.md](medicion.md)).
- [x] Hecho

### 4. Documentación

| Fichero | Qué cambia |
|---|---|
| `docs/informe-calidad/exp4-volumen.md`, sección 7 | Nota con fecha: el resultado nuevo, el `EXPLAIN` que faltaba y si confirma la causa. Las cifras del experimento no se tocan |
| `docs/specs/lifecycle/deuda-tecnica.md` | D-L8: cerrada para la bandeja, abierta para el panel |
| `changelog.d/229-inbox-department-analysis.md` | Una sola entrada con el análisis y el arreglo |
| ADR-0035 e índice de ADR | El ADR y su fila |
| `AGENTS.md`, `docs/architecture.md` y `workspace.dsl` | Lo que `search` puede usar de `lifecycle` |
| `docs/specs/lifecycle/README.md` | Los dos métodos nuevos |
| `docs/specs/search/007-bandeja-personal/spec.md` | Nota con fecha: el departamento se filtra por lotes |
| `docs/api/README.md` y `docs/informe-calidad/README.md` | La frase que deja D-L8 pendiente de medir |

- [x] Hecho

## La medición

**En la misma máquina y con la misma base, antes y después.** "Antes" es `develop` y "después", esta rama.

**Aislada.** Contenedores, red y volumen propios, sin Docker Compose. No se conecta al PostgreSQL de desarrollo, así que no toca `urbanpulse`, `urbanpulse_bench` ni `urbanpulse_ref_*`.

- **Datos:** 100.000 y 1.000.000 de incidencias, con los guiones de `scripts/volume-data/` (semilla 42). El departamento es el que tiene más asignaciones.
- **Límites:** 2 CPU para la aplicación, 2 para PostgreSQL y 2 para k6. PostgreSQL, además, 2,5 GB de memoria: sin límite, su caché de disco puede dejar sin memoria un equipo de 16 GB.
- **Carga:** 10 usuarios, una petición por segundo cada uno, como en el experimento 4.
- **Repeticiones:** tres, alternando qué versión va primero. Se dan la mediana y el rango de p50, p95 y p99, las peticiones y los errores.

| Caso | Para qué |
|---|---|
| Operador, sin estados, página de 20 | El del experimento 4 |
| Operador, `ASSIGNED` e `IN_PROGRESS`, página de 20 | El uso normal, con resultados |
| Técnico, sin filtros, página de 20 | El ámbito del técnico |
| Operador, sin estados, página de 100 | El más caro del cambio: 5 lotes de 100 |

**`EXPLAIN (ANALYZE, BUFFERS)`** en los dos tamaños, mediana de tres tras una de calentamiento:

| Consulta | Con qué |
|---|---|
| La de ahora, `findActiveIncidentIdsByDepartmentId` | El departamento con más asignaciones |
| La nueva, `findActiveIncidentIdsIn` | Lotes reales de 20 y de 100 ids, con plan a medida y genérico |
| `hasAssigned` | Ese departamento y uno sin nada asignado |

**Mismo resultado.** Sobre la misma base se recorren 10 páginas con las dos versiones, para operador, administrador y técnico y con los tres órdenes. Las respuestas tienen que ser idénticas.

**Duración: alrededor de 1 h 40 min** (estimada).

| Parte | Tiempo |
|---|---:|
| Cargar los datos (94 s y 1.211 s, según `scripts/volume-data/README.md`) | 22 min |
| k6: 12 pasadas de 340 s (arranque y calentamiento, 60 s; cuatro casos de 70 s) | 68 min |
| Imágenes, `EXPLAIN` y comparación de respuestas | 10 min |

## Verificación final

- [ ] CI en verde
- [x] `docs/api/openapi.json` sin cambios
- [x] Cada criterio tiene su prueba:

| Criterio | Prueba |
|---|---|
| 1, 2, 3 y 4 | `StaffIncidentInboxIntegrationTest` y la comparación de respuestas |
| 5 | `StaffIncidentInboxServiceTest` y `StaffIncidentInboxIntegrationTest` |
| 6 y 7 | `StaffIncidentInboxServiceTest` |
| 8 | `medicion.md` |

## ¿Qué haría fallar esto?

- **Que lo lento no sea la lista.** Se ve en la medición: el "después" no bajaría lo suficiente.
- **Que PostgreSQL no use el índice por incidencia.** Se ve en el `EXPLAIN`, sobre todo con el plan genérico.
- **Que el relleno de la tabla del panel arranque durante la medición.** Con una base recién cargada se lanza solo y compite por la CPU. El guion lo marca como terminado antes de medir; la bandeja no lee esa tabla.
- **Que otra rama cambie el mismo servicio.** El arreglo de los estados por defecto toca `StaffIncidentInboxService` y su test. Quien integre segundo repite los tests del paso 2.
