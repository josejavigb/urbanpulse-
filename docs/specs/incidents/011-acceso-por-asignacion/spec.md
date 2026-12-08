---
estado: borrador
modulo: incidents
rf: [RF02, RF06, RF11]
autor: Fernando Pinilla Molina
fecha: 2026-11-30
---

# 011 · Acceso del personal por asignación

[#192](https://github.com/josejavigb/urbanpulse-/issues/192) · V1-05 · D-22 · Amplía [incidents/008](../008-acceso-personal/spec.md).

## Objetivo

Aplicar en el servidor el ámbito vigente del técnico, incluso si abre directamente el detalle o la descarga de un archivo, y aplicarlo también al mapa antes de contar o limitar los resultados. La regla es la misma que usan la bandeja y el panel: el técnico ve lo asignado a alguno de sus departamentos. Así las tres vistas muestran lo mismo.

## Alcance

- **P2 (esta spec):** protege el detalle, la lectura y la aportación de comentarios y adjuntos, y la descarga. Aplica el ámbito dentro de `IncidentService.findForMap`.
- **P3 (José):** las transiciones, los avisos y la designación de técnico ([#225](https://github.com/josejavigb/urbanpulse-/issues/225), [#317](https://github.com/josejavigb/urbanpulse-/pull/317)). Implementa la interfaz de acceso que define esta spec.
- **P4 (Javi):** la ruta y la pantalla del mapa ([#304](https://github.com/josejavigb/urbanpulse-/pull/304), spec `frontend/018`). Hoy el técnico recibe 403 en el mapa (deuda D-S2 de `search`), y Javi la cierra cuando entre esta spec: `search` sigue llamando a la misma firma de `findForMap` y solo añade `TECHNICIAN` a su `requireAnyRole`.

## Criterios de aceptación

1. Dado un técnico con acceso y otro fuera del ámbito, cuando consultan la misma incidencia por URL, entonces el primero recibe el detalle y el segundo recibe la misma respuesta que para una incidencia inexistente.
2. Dado un reporte fuera del ámbito, cuando el técnico intenta listar, descargar o aportar evidencias y comentarios, entonces no obtiene contenido ni se crean registros ni ficheros. La descarga responde igual que para un adjunto inexistente.
3. Dado un cambio de asignación ya confirmado, cuando ambos técnicos repiten las consultas con sus sesiones vigentes, entonces la decisión usa la nueva asignación. Se cubren la pertenencia a varios departamentos, a ninguno, y la incidencia sin asignación, que no ve ningún técnico.
4. Dados un ciudadano propietario, otro ciudadano, un operador y un administrador, cuando leen o aportan, entonces se conserva la matriz de incidents/008, incluidos los 404 de privacidad y el 403 del administrador al aportar a una incidencia ajena.
5. Dada una consulta del mapa de un técnico con N filas visibles que cumplen el área y los filtros, y cualquier número de candidatos ajenos, cuando `findForMap` la ejecuta con su ámbito vigente, entonces devuelve las primeras `min(N, limit)` filas visibles en el orden del mapa y `truncated = (N > limit)`, como el CA7 de [search/008](../../search/008-mapa-incidencias/spec.md). Con N=0 y con N=`limit` es `false`, y los candidatos ajenos nunca lo cambian, aunque llenen varios lotes.
6. Dada una incidencia que el técnico ve, cuando aporta un comentario o una evidencia, entonces solo puede hacerlo el técnico que la empezó con `:start` o, antes de empezarla, el técnico designado si lo hay. Otro técnico que la ve recibe 403 `FORBIDDEN`, y no se crean registros ni ficheros.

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
- **Quién comprueba el ámbito.** Una interfaz pública del paquete raíz de `incidents` que implementa `lifecycle` (propuesta de José en la #293). Responde "¿puede este técnico ver esta incidencia?", la misma pregunta para un lote acotado de ids (el mapa) y "¿puede aportar?". `lifecycle` la resuelve con la asignación vigente y con `UserDirectory.departmentIdsOf`. Como `lifecycle` ya depende de `incidents`, no hay dependencia nueva ni hace falta ADR.
- **Cómo se llena `limit + 1`.** El ámbito no se puede aplicar en el SQL de `incidents`, porque la asignación es de `lifecycle`. Por eso `findForMap` lee los candidatos (área y filtros) por lotes, en el orden del mapa y con un cursor sobre (`priority_rank`, `created_at`, `id`). Cada lote es de `limit + 1` filas (como mucho 1.001) y se filtra con `TechnicianIncidentAccess.visibleAmong`. Para cuando reúne `limit + 1` filas visibles o cuando no quedan candidatos. No hay tope de lotes.
- **`truncated` (criterio 5).** Conserva el contrato de `search/008`: `truncated = (N_visibles > limit)`. Solo lo pone a `true` la fila visible `limit + 1`; los candidatos ajenos nunca lo cambian.
- **Coste.** Las lecturas crecen con los candidatos ajenos del área: un técnico con pocas incidencias visibles en un área grande recorre todos los candidatos. Es un riesgo de coste, no de semántica (deuda D-32).
- **Fallos.** Si falla la consulta de pertenencias o de asignaciones, la petición falla (5xx). Nunca se interpreta como "sin ámbito" ni como "ámbito global".

## Eventos (ADR-0004)

La comprobación de permisos no publica ningún evento. La interfaz lee la asignación en cada llamada, sin proyección.

## Datos (ADR-0005)

P1 es dueño de las pertenencias, y P3 de las asignaciones y del técnico designado (#317). P2 conserva los reportes y las evidencias. P2 no lee tablas de otros módulos: pregunta a la interfaz.

## Impacto en otros módulos

- **`lifecycle` (José):** implementa la interfaz de acceso con la asignación vigente. Con #317, la regla de aportar usa el técnico que la empezó (`acceptBy` en `:start`) y el designado.
- **`search` (Javi):** añade `TECHNICIAN` a `requireAnyRole` del mapa y cierra su D-S2. La prueba HTTP del mapa con dos técnicos es suya, con la pantalla de #304 (`frontend/018`). La bandeja (`search/011`) y el panel ya usan `incidentIdsAssignedTo` (ADR-0019), con la misma regla.
- **`identity` (Nacho):** `departmentIdsOf` y `technicianIdsIn` ya están en develop (#280).
- Se mantiene la privacidad por reporte de [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md) y [DD-005](../../../design-docs/DD-005-imagenes-en-servicio-externo.md).

## Integración que se puede preparar ya

Las pertenencias ya están en develop (#280). La interfaz de acceso la define `incidents` y la implementa `lifecycle` (José), así que no hay llamada de P2 a P3 ni ciclo. Hasta que exista esa implementación, las pruebas de P2 usan un doble de la interfaz con asignaciones sintéticas: reasignación, sin asignación, pertenencia múltiple, vacía y revocada, empezada y designada. Se registrará como deuda al implementar. D-22 sigue abierta hasta validar los permisos con datos reales.

## Supuestos

- [CONFIRMADO] Matriz del técnico, revisada tras la #293 (Javi y Nacho):
  - **Leer** (detalle, comentarios, evidencias y mapa): la incidencia tiene la asignación vigente en alguno de sus departamentos. No cuenta la categoría. Así la bandeja (`incidentIdsAssignedTo`, ADR-0019), el mapa y el panel muestran lo mismo.
  - **Sin asignación:** no la ve ningún técnico.
  - **Aportar** (comentarios y evidencias): el técnico que empezó la asignación vigente con `:start`. Antes de empezarla, el técnico designado si lo hay (#317). Otro técnico que la ve recibe 403 `FORBIDDEN`.
  - **Reasignación o baja de departamento:** cuentan en la siguiente petición, también con la sesión abierta.
  - **Roles combinados:** no existen. Cada usuario tiene un único rol, que va en el token y se renueva con la sesión (1 h).
- [CONFIRMADO] Pertenencias (P1, Nacho en la #293, ya en develop con #280):
  - `identity.UserDirectory.departmentIdsOf(userId)` da los departamentos activos de un técnico, y `technicianIdsIn(departmentId)` los técnicos de un departamento.
  - Se leen de la base de datos en cada llamada.
  - Si la consulta falla, lanza la excepción; nunca devuelve vacío.
- [CONFIRMADO] Asignación vigente (P3, José en la #293): la comprueba la interfaz del paquete raíz de `incidents` que implementa `lifecycle`. Lee la asignación en cada llamada.
- [CONFIRMADO] Mapa (P4, Javi en la #293): el ámbito se resuelve dentro de `findForMap`, y `search` solo añade `TECHNICIAN`. `truncated` sigue el CA7 de `search/008` (Juanjo en la #313).
- [CONFIRMADO] Técnico designado (P3, José en la #313): la columna es `assignments.designated_technician_id`.

## Preguntas abiertas

1. **Equipos de #317.** José y Nacho están cerrando si la designación pasa a equipos (Q-2 de #317). Si cambia, habrá que revisar la regla de aportar.
2. **Lectura por lotes y ADR-0019.** El ADR-0019 dice que `search` no filtra por lotes de ids. Aquí el filtro por lotes vive en `incidents`, con la interfaz que implementa `lifecycle`, y no en `search`. Hay que confirmar con Nacho, como coordinador del DD-001, que no contradice el ADR-0019 ni obliga a ampliarlo.
3. **Coste sin tope.** Sin tope, una petición lee todos los candidatos del área hasta reunir `limit + 1` visibles, con una llamada a la interfaz por lote de como mucho 1.001 ids. El peor caso es un técnico con pocas visibles en un área grande. Se medirá con `scripts/volume-data` antes de aprobar el plan de código (D-32).

Resueltas tras la revisión de la #313:

- `truncated` conserva el CA7 de `search/008` (Juanjo): sin tope de lotes, solo cuentan las filas visibles.
- La columna del técnico designado es `assignments.designated_technician_id` (José).
