---
estado: implementada
modulo: incidents
rf: [RF02, RF06, RF11]
autor: Fernando Pinilla Molina
fecha: 2026-12-12
---

# 011 · Acceso del personal por asignación

[#192](https://github.com/josejavigb/urbanpulse-/issues/192) · V1-05 · D-22 · Amplía [incidents/008](../008-acceso-personal/spec.md). Implementada en [#346](https://github.com/josejavigb/urbanpulse-/pull/346), fusionada en `develop` el 2026-12-15.

## Objetivo

Aplicar en el servidor el ámbito vigente del técnico, incluso si abre directamente el detalle o la descarga de un archivo, y aplicarlo también al mapa antes de contar o limitar los resultados. La regla es la misma que usan la bandeja y el panel: el técnico ve lo asignado a alguno de sus departamentos. Así las tres vistas muestran lo mismo.

## Alcance

- **P2 (esta spec):** protege el detalle, la lectura y la aportación de comentarios y adjuntos, y la descarga. Aplica el ámbito dentro de `IncidentService.findForMap`.
- **P3 (José):** las transiciones, los avisos y la designación de técnico o equipo ([#225](https://github.com/josejavigb/urbanpulse-/issues/225), [#317](https://github.com/josejavigb/urbanpulse-/pull/317), spec [`lifecycle/015`](../../lifecycle/015-asignar-a-tecnico-o-equipo/spec.md), ya en develop). Implementa la interfaz de acceso que define esta spec. Empezó en una PR propia y, a petición de José (#346 y #192, 2026-12-15), va dentro de la misma PR (ver "Despliegue").
- **P4 (Javi):** la ruta y la pantalla del mapa ([#304](https://github.com/josejavigb/urbanpulse-/pull/304), spec `frontend/018`). Hoy el técnico recibe 403 en el mapa (deuda D-S2 de `search`), y se cierra con esta spec: `search` sigue llamando a la misma firma de `findForMap` y solo añade `TECHNICIAN` a su `requireAnyRole`. Ese cambio va en la PR de esta spec como paso declarado (paso 7 del plan) y lo revisa Javi.

## Criterios de aceptación

1. Dado un técnico con acceso y otro fuera del ámbito, cuando consultan la misma incidencia por URL, entonces el primero recibe el detalle y el segundo recibe la misma respuesta que para una incidencia inexistente.
2. Dado un reporte fuera del ámbito, cuando el técnico intenta listar, descargar o aportar evidencias y comentarios, entonces no obtiene contenido ni se crean registros ni ficheros. La descarga responde igual que para un adjunto inexistente.
3. Dado un cambio de asignación ya confirmado, cuando ambos técnicos repiten las consultas con sus sesiones vigentes, entonces la decisión usa la nueva asignación. Se cubren la pertenencia a varios departamentos, a ninguno, y la incidencia sin asignación, que no ve ningún técnico.
4. Dados un ciudadano propietario, otro ciudadano, un operador y un administrador, cuando leen o aportan, entonces se conserva la matriz de incidents/008, incluidos los 404 de privacidad y el 403 del administrador al aportar a una incidencia ajena.
5. Dada una consulta del mapa de un técnico con N filas visibles que cumplen el área y los filtros, y cualquier número de candidatos ajenos, cuando `findForMap` la ejecuta con su ámbito vigente, entonces devuelve las primeras `min(N, limit)` filas visibles en el orden del mapa y `truncated = (N > limit)`, como el CA7 de [search/008](../../search/008-mapa-incidencias/spec.md). Con N=0 y con N=`limit` es `false`, y los candidatos ajenos nunca lo cambian, aunque llenen varios lotes.
6. Dada una incidencia que el técnico ve, cuando aporta un comentario o una evidencia, entonces puede hacerlo solo:
   - después de `:start`, el técnico que la empezó (`assignments.technician_id`);
   - antes de `:start`, el técnico designado o un miembro **actual** del equipo designado (decisión Q-4 de `lifecycle/015`);
   - antes de `:start` y asignada solo al departamento, nadie.

   Otro técnico que la ve recibe 403 `FORBIDDEN`, y no se crean registros ni ficheros. Un técnico que sale del equipo designado deja de poder aportar en la siguiente petición; uno que entra, puede.
7. Dado el bean por defecto de la interfaz de acceso (sin la implementación de `lifecycle`), cuando un técnico consulta, entonces no ve ninguna incidencia ni puede aportar: el valor por defecto es cerrar, nunca abrir.
8. Ciudadano, operador, administrador y auditor conservan exactamente su comportamiento: las matrices de `incidents/008` y `incidents/017` (el autor necesita `CITIZEN` para aportar) no cambian. La interfaz solo se consulta cuando el actor es `TECHNICIAN`.

## Contrato (ADR-0008)

| Operación existente | Resultado para el técnico |
|---|---|
| GET /api/v1/incidents/{id}, fuera de ámbito | 404 INCIDENT_NOT_FOUND |
| GET y POST /api/v1/incidents/{id}/comments o /attachments, fuera de ámbito | 404 INCIDENT_NOT_FOUND |
| GET /api/v1/attachments/{attachmentId}/content, fuera de ámbito | 404 ATTACHMENT_NOT_FOUND |
| POST /api/v1/incidents/{id}/comments o /attachments, la ve pero no puede aportar (criterio 6) | 403 `FORBIDDEN`: no hay nada que ocultar, porque puede leerla |
| GET /api/v1/search/map-incidents (`search`, Javi) | Hoy 403 (D-S2 de `search`). Con esta spec, solo los puntos de su ámbito |

Las rutas y los DTO no cambian. Se conservan la autenticación y los permisos de escritura específicos de cada operación.

### Fachada y consulta del mapa

- **Dónde se resuelve el ámbito.** Dentro de `IncidentService.findForMap(IncidentMapCriteria)`, con la identidad y el rol de la sesión. Si el actor es `TECHNICIAN`, se aplica su ámbito. Operador y administrador no cambian. `search` llama a la misma firma, no pasa ningún ámbito y solo añade `TECHNICIAN` a su `requireAnyRole`.
- **Quién comprueba el ámbito.** La interfaz pública `TechnicianIncidentAccess` del paquete raíz de `incidents`, que implementa `lifecycle` (propuesta de José en la #293):
  - `boolean canSee(Long technicianId, Long incidentId)`;
  - `Set<Long> visibleAmong(Long technicianId, Collection<Long> incidentIds)`, con como mucho 1.001 ids por llamada;
  - `boolean canContribute(Long technicianId, Long incidentId)`.

  `lifecycle` la resuelve con la asignación vigente, `UserDirectory.departmentIdsOf` y, para equipos, `UserDirectory.memberIdsOf` (#327). Como `lifecycle` ya depende de `incidents`, no hay dependencia nueva ni hace falta ADR.
- **Bean por defecto.** `incidents` registra una implementación que se aplica solo si no hay otra (`@ConditionalOnMissingBean` o equivalente) y que no deja ver ni aportar nada (criterio 7). Sirve para que `incidents` arranque y se pruebe sin `lifecycle`.
- **Cómo se llena `limit + 1`.** El ámbito no se puede aplicar en el SQL de `incidents`, porque la asignación es de `lifecycle`. Por eso `findForMap` lee los candidatos (área y filtros) por lotes, en el orden del mapa y con un cursor sobre (`priority_rank`, `created_at`, `id`). Cada lote es de `limit + 1` filas (como mucho 1.001) y se filtra con `TechnicianIncidentAccess.visibleAmong`. Para cuando reúne `limit + 1` filas visibles o cuando no quedan candidatos. No hay tope de lotes.
- **`truncated` (criterio 5).** Conserva el contrato de `search/008`: `truncated = (N_visibles > limit)`. Solo lo pone a `true` la fila visible `limit + 1`; los candidatos ajenos nunca lo cambian.
- **Coste.** Las lecturas crecen con los candidatos ajenos del área: un técnico con pocas incidencias visibles en un área grande recorre todos los candidatos. Es un riesgo de coste, no de semántica (deuda D-32).

  Medición del peor caso (paso 6 del plan, 2026-12-12, `node scripts/volume-data/map-scope-cost.mjs --size <N>`, plantillas de la versión 2 del script):
  - **Qué se mide:** el técnico con menos incidencias visibles en la caja de toda la ciudad. `visibleAmong` se simula con la consulta equivalente sobre `assignments` y `user_departments`.
  - **Cómo:** tiempo de servidor con `EXPLAIN (ANALYZE, BUFFERS)`, una vuelta de calentamiento y la mediana de tres. No incluye los viajes de ida y vuelta, que son 2 por lote.

  | Tamaño | Visibles / candidatos | `limit` | Lotes leídos | Filas leídas | C2 (ms) | `visibleAmong` (ms) | Total (ms) |
  |---|---|---|---|---|---|---|---|
  | 2.000 | 9 / 540 | 500 | 2 | 540 | 2,9 | 0,3 | 3,2 |
  | 2.000 | 9 / 540 | 1000 | 1 | 540 | 2,6 | 0,3 | 2,9 |
  | 100.000 | 520 / 27.000 | 500 | 43 | 21.543 | 65,5 | 86,4 | 151,9 |
  | 100.000 | 520 / 27.000 | 1000 | 27 | 27.000 | 73,8 | 83,7 | 157,5 |

  - **Cursor del lote siguiente.** Va como comparación de filas `(priority_rank, created_at, id) > (…)`, y PostgreSQL la usa como condición del índice `incidents_open_priority_rank_created_idx`. Cada lote empieza donde acabó el anterior.
  - **La primera versión** usaba la condición desplegada de `findStaffCandidates` (`priority_rank > … or (priority_rank = … and …)`), que el índice aplica como filtro:
    - cada lote recorría el índice desde el principio y el coste crecía de forma cuadrática;
    - con 100.000 y `limit = 500`, C2 tardaba 858 ms y el total, 953 ms, por encima del p95 del mapa del DD-007 (800 ms);
    - el lote 41 descartaba 20.040 filas y tardaba 37 ms. Con la comparación de filas, 0 filas y 1 ms.
  - **Con 100.000:** con esa estimación, el peor caso queda por debajo del p50 del mapa (300 ms). La columna `visibleAmong` de la tabla es una estimación con otra consulta; con la medida real de `lifecycle`, justo debajo, sigue por debajo, pero con menos margen.
  - **`visibleAmong` real, con 1.001 y 501 ids (2026-12-15).** Con el SQL que genera Hibernate para `findActiveIncidentIdsIn` y para `departmentIdsOf` (`scripts/volume-data/sql/visible-among/`, que `AssignmentQuerySqlCaptureTest` compara con la aplicación) y con 100.000 incidencias: 80.600 asignaciones, 80.000 vigentes, 42 pertenencias y 6 departamentos. Técnico 15, el que más incidencias asignadas tiene, con los departamentos 3 y 5. `node scripts/volume-data/visible-among-cost.mjs --size 100000 [--batch 501] --raw`, con las medidas en [`resultados/visible-among-100000.md`](resultados/visible-among-100000.md) y [`resultados/visible-among-100000-501.md`](resultados/visible-among-100000-501.md). Cada caso: 2 ejecuciones de calentamiento descartadas y 30 medidas con `EXPLAIN (ANALYZE, BUFFERS)`, en ms de ejecución más planificación, sin los viajes de ida y vuelta. La mediana es la media de la 15.ª y la 16.ª medida ordenadas, y el p95, la 29.ª (rango más cercano, `ceil(0,95 × 30)`). 1.001 ids es un lote de `limit = 1000` y 501, uno de `limit = 500`, el valor por defecto del mapa.

    | Lote | Caso | Plan | `findActiveIncidentIdsIn` mediana / p95 | `visibleAmong` entero mediana / p95 |
    |---|---|---|---:|---:|
    | 1.001 | todos del técnico (1.001 filas) | custom | 6,024 / 6,911 | 6,370 / 7,427 |
    | 1.001 | 5 del técnico (5 filas) | custom | 5,452 / 5,989 | 5,884 / 6,491 |
    | 1.001 | todos del técnico | generic | 5,867 / 9,736 | 6,023 / 9,932 |
    | 1.001 | 5 del técnico | generic | 5,077 / 5,754 | 5,216 / 5,997 |
    | 501 | todos del técnico (501 filas) | custom | 3,447 / 4,135 | 3,883 / 4,459 |
    | 501 | 5 del técnico (5 filas) | custom | 3,958 / 4,768 | 4,400 / 5,255 |
    | 501 | todos del técnico | generic | 3,723 / 5,787 | 4,020 / 5,970 |
    | 501 | 5 del técnico | generic | 2,956 / 3,470 | 3,178 / 3,964 |

    - **Plan:** los ocho casos usan el índice parcial único `assignments_incident_active_idx` (Index Scan), sin recorrido secuencial. `departmentIdsOf` lee `user_departments` (42 filas) y `departments` (6) en secuencial y `users` por clave: de 0,4 a 0,5 ms en `custom` y de 0,1 a 0,2 en `generic`, que a este tamaño no importa.
    - **Coste:** con 5 filas visibles cuesta lo mismo que con todas, porque lo que se paga es leer los ids del lote. Entre un tercio y casi la mitad es planificar la lista de parámetros: con 1.001 ids, 2,7 ms de 6,0 en `custom` (45 %) y 2,0 de 5,9 en `generic` (34 %).
    - **Variación:** entre tres tandas con 1.001 ids, las medianas se movieron alrededor de un 10 %, y el p95 más que eso (hasta 9,9 ms). Son órdenes de magnitud, no cifras exactas.
    - **La estimación se quedaba corta:** la de la tabla de arriba, unos 3 ms por lote, usaba `= any($1)` con un solo parámetro. Con la consulta real, la mediana de `visibleAmong` es de 5,2 a 6,4 ms por lote con 1.001 ids y de 3,2 a 4,4 con 501. Por cuenta, no medida, el peor caso sería: con `limit = 1000` y 27 lotes, de 141 a 172 ms de `visibleAmong` y, con la C2 (73,8 ms), de 215 a 246 ms de servidor; con `limit = 500` y 43 lotes, de 137 a 189 ms y, con la C2 (65,5 ms), de 202 a 255 ms. Los dos casos siguen por debajo del p50 del mapa (300 ms), con menos margen que el que decía la estimación. Sumar medianas no es medir el p95, y no incluye los viajes de ida y vuelta.
    - **Sin cambiar el diseño:** `departmentIdsOf` se repite en cada lote y podría leerse una vez por petición; cuesta de 0,1 a 0,5 ms por lote y no se toca. Queda como riesgo en D-32.
  - **Plan del operador:** la primera lectura, con el cursor apagado, no cambia. Sigue siendo un Index Scan de 1,1 ms en plan `custom`, igual que antes de esta spec.
  - **No medido:** el millón, porque su plantilla es de la versión 1 del script. Queda en D-32.
- **Lecturas por petición (ADR-0016).** Para el técnico son varias lecturas de `limit + 1` candidatos, aunque la respuesta sea la misma: sigue siendo una selección limitada con `truncated`, sin cursor ni COUNT hacia el cliente, y la excepción del mapa a ADR-0008 no cambia.
- **Fallos.** Si falla la consulta de pertenencias o de asignaciones, la petición falla (5xx). Nunca se interpreta como "sin ámbito" ni como "ámbito global".

### Despliegue

El bean por defecto cierra el acceso, así que si esta spec entra sin la implementación de `lifecycle`, los técnicos dejan de ver incidencias (hoy ven todas, D-22). Por eso:

1. La primera versión de la PR de esta spec subió la interfaz y el bean por defecto en borrador, para que José implementara `lifecycle` contra la interfaz real.
2. Desde 2026-12-15, a petición de José, la implementación de `lifecycle` va dentro de la misma PR (#346): no hay que fusionar dos PR seguidas. El bean por defecto queda como red de seguridad, y `TechnicianIncidentAccessWiringTest` comprueba que no es el que se registra.

## Eventos (ADR-0004)

La comprobación de permisos no publica ningún evento. La interfaz lee la asignación en cada llamada, sin proyección.

## Datos (ADR-0005)

P1 es dueño de las pertenencias, y P3 de las asignaciones y del técnico designado (#317). P2 conserva los reportes y las evidencias. P2 no lee tablas de otros módulos: pregunta a la interfaz.

## Impacto en otros módulos

- **`lifecycle` (José):** implementa `TechnicianIncidentAccess` con la asignación vigente, en su propia PR. La regla de aportar usa el técnico que la empezó (`Assignment.acceptBy` en `:start`, columna `technician_id`) y, antes, el técnico designado o los miembros actuales del equipo designado (`designated_technician_id` y `designated_team_id`, #317).
  - **Lecturas de `lifecycle` con ámbito.** Sin criterio numerado, pero dentro del paso 10 del plan: el historial de estados (`StatusChangeService.history`), el de asignaciones (`AssignmentService.history`) y el de prioridad (`PriorityService`) leían la incidencia con `IncidentService.findById`. Así, un técnico fuera de su ámbito los veía, y lo mismo `PrioritySuggestionService.forIncident`. Lo cierra la PR de `lifecycle` (paso 10 del plan): para el técnico leen con `findForCurrentUser`, que aplica el ámbito, y dan el mismo 404 que el detalle.
- **`search` (Javi):** `TECHNICIAN` entra en `requireAnyRole` del mapa y se cierra su D-S2. Lo hace esta PR, en el paso 7 del plan, y lo revisa Javi. La prueba HTTP del mapa con dos técnicos es suya, con la pantalla de #304 (`frontend/018`). La bandeja (`search/011`) y el panel ya usan `incidentIdsAssignedTo` (ADR-0019), con la misma regla.
- **Bandeja del técnico (pendiente de `search`, Javier-Hernando).** La bandeja no sigue hoy la misma regla que el mapa: `search` solo filtra por departamento si recibe `departmentId`. Sin él, un técnico ve en la lista incidencias de otros departamentos que ahora le darán 404 al abrirlas. Se resuelve en `search` (pregunta de josejavigb en #346) y no cambia el contrato de esta spec.
- **`identity` (Nacho):** `departmentIdsOf`, `technicianIdsIn`, `memberIdsOf` y `departmentOfTeam` ya están en develop (#280, #327). No cambia nada en `identity`.
- Se mantiene la privacidad por reporte de [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md) y [DD-005](../../../design-docs/DD-005-imagenes-en-servicio-externo.md).

## Integración que se puede preparar ya

Las pertenencias ya están en develop (#280). La interfaz de acceso la define `incidents` y la implementa `lifecycle` (José), así que no hay llamada de P2 a P3 ni ciclo. Las pruebas de P2 usan un doble de la interfaz con asignaciones sintéticas: reasignación, sin asignación, pertenencia múltiple, vacía y revocada, empezada, designada a técnico y designada a equipo. Las pruebas con asignaciones reales son del paso 10 del plan (`lifecycle`): la interfaz, los historiales y, por HTTP, el detalle y los comentarios. Con él se cierran D-22 y D-33. El mapa, los adjuntos y la descarga siguen probados con un doble de la interfaz (D-34): comparten `checkAccess` con el detalle y no tienen todavía un test HTTP con el bean real.

## Supuestos

- [CONFIRMADO] Matriz del técnico, revisada tras la #293 (Javi y Nacho):
  - **Leer** (detalle, comentarios, evidencias y mapa): la incidencia tiene la asignación vigente en alguno de sus departamentos. No cuenta la categoría. Así la bandeja (`incidentIdsAssignedTo`, ADR-0019), el mapa y el panel muestran lo mismo.
  - **Sin asignación:** no la ve ningún técnico.
  - **Aportar** (comentarios y evidencias): el técnico que empezó la asignación vigente con `:start`. Antes de empezarla, el técnico designado o un miembro actual del equipo designado (#317); si está asignada solo al departamento, nadie (criterio 6). Otro técnico que la ve recibe 403 `FORBIDDEN`.
  - **Reasignación o baja de departamento:** cuentan en la siguiente petición, también con la sesión abierta.
  - **Roles combinados:** no existen. Cada usuario tiene un único rol, que va en el token y se renueva con la sesión (1 h).
- [CONFIRMADO] Pertenencias (P1, Nacho en la #293, ya en develop con #280):
  - `identity.UserDirectory.departmentIdsOf(userId)` da los departamentos activos de un técnico, y `technicianIdsIn(departmentId)` los técnicos de un departamento.
  - Se leen de la base de datos en cada llamada.
  - Si la consulta falla, lanza la excepción; nunca devuelve vacío.
- [CONFIRMADO] Asignación vigente (P3, José en la #293): la comprueba la interfaz del paquete raíz de `incidents` que implementa `lifecycle`. Lee la asignación en cada llamada.
- [CONFIRMADO] Mapa (P4, Javi en la #293): el ámbito se resuelve dentro de `findForMap`, y `search` solo añade `TECHNICIAN`. `truncated` sigue el CA7 de `search/008` (Juanjo en la #313).
- [CONFIRMADO] Designación (P3, #317 en develop): `assignments.designated_technician_id` o `assignments.designated_team_id`, nunca los dos (restricción `check`). Quien empieza la incidencia queda en `assignments.technician_id` (`Assignment.acceptBy`).
- [CONFIRMADO] Equipos (P1, #327 en develop): `UserDirectory.memberIdsOf(teamId)` y `departmentOfTeam(teamId)` se leen en cada llamada.
- [CONFIRMADO] Regla de aportar (Q-4 de `lifecycle/015`, respondida por Fernando en #317): antes de `:start`, el designado o los miembros actuales del equipo; solo al departamento, nadie; después, solo quien la empezó.
- [CONFIRMADO] José implementa la interfaz en `lifecycle`. Primero iba en una PR aparte fusionada justo después (#192, 2026-12-12) y, a petición suya, va dentro de la misma PR (#346 y #192, 2026-12-15).
- [CONFIRMADO] Decisiones de José para la implementación en `lifecycle` (#346, 2026-12-12):
  - un id que no existe da `false` en `canSee` y `canContribute`, y `visibleAmong` lo deja fuera, sin excepción;
  - "después de `:start`" se mira en la asignación vigente, no en el estado: en una incidencia reabierta que aún no se ha vuelto a asignar, solo aporta quien la empezó;
  - `canContribute` también comprueba el departamento: si el designado, o quien la empezó, ya no está en él, devuelve `false`.

## Preguntas abiertas

1. **Lectura por lotes y ADR-0019.** El ADR-0019 dice que `search` no filtra por lotes de ids. Aquí el filtro por lotes vive en `incidents`, con la interfaz que implementa `lifecycle`, y no en `search`. Hay que confirmar con Nacho, como coordinador del DD-001, que no contradice el ADR-0019 ni obliga a ampliarlo.

   **Decisión de Fernando (2026-12-12), pendiente de que Nacho la vea en la PR.** No contradice el ADR-0019 ni obliga a ampliarlo:
   - el ADR regula qué puede usar `search` de `lifecycle`;
   - aquí `search` no llama a `lifecycle`: llama a la misma `IncidentService.findForMap`;
   - el filtro por lotes vive en `incidents`, mediante una interfaz propia que implementa `lifecycle`, que ya dependía de `incidents`;
   - no hay ninguna dependencia nueva entre módulos.
2. **Coste sin tope.** Sin tope, una petición lee todos los candidatos del área hasta reunir `limit + 1` visibles, con una llamada a la interfaz por lote de como mucho 1.001 ids. El peor caso es un técnico con pocas visibles en un área grande. Medido el 2026-12-12 (tabla en "Coste"). Con 100.000 incidencias, el peor caso del técnico con `limit = 500` tarda unos 950 ms de servidor y supera el p95 del mapa del DD-007 (800 ms). Dentro del diseño actual, la causa es que el cursor no usa el índice.

   **Decisión de Fernando (2026-12-12):** reescribir el cursor como comparación de filas, sin cambiar el diseño. Medido de nuevo: 152 ms en el mismo caso (tabla en "Coste"). D-32 sigue abierta hasta medir el millón o el volumen real.

   **Medido con la consulta real de `lifecycle` (2026-12-15):** de 5,2 a 6,4 ms por llamada con 1.001 ids y de 3,2 a 4,4 con 501, con índice, que por cuenta dan de 215 a 246 ms de servidor en el peor caso con `limit = 1000` y de 202 a 255 con `limit = 500` (tabla en "Coste"). No cambia el diseño.

Resueltas tras la revisión de la #313:

- `truncated` conserva el CA7 de `search/008` (Juanjo): sin tope de lotes, solo cuentan las filas visibles.
- La columna del técnico designado es `assignments.designated_technician_id` (José).

Resuelta tras #317 y #327 (2026-12-12):

- Equipos: la designación puede ser a un técnico o a un equipo, y la regla de aportar los incluye (criterio 6).

Resueltas por Fernando al aprobar el plan (2026-12-12):

- **Técnico autor de una incidencia histórica.** Hasta ahora, `IncidentService.checkAccess` deja leer al autor antes de mirar su rol, y aportar si además es `CITIZEN`, `OPERATOR` o `TECHNICIAN`. Para `TECHNICIAN` decide solo el ámbito (criterios 1 y 6), y la autoría no cuenta: un técnico que reportó una incidencia antes de [`incidents/017`](../017-alta-auditada-y-medida/spec.md) no la ve fuera de su ámbito.
- **Estado de una subida (`GET /api/v1/incidents/{id}/attachment-uploads/{key}`).** No cambia: `AttachmentService.findUpload` solo devuelve la subida del usuario actual, así que no revela nada que el técnico no haya enviado él mismo.
