# DD-004 — Incidencias normalizadas

| Metadato | Valor |
|---|---|
| Estado | Borrador |
| Autoría | Fernando Pinilla Molina |
| Fecha / última revisión | 2026-11-27 |
| Iteración | Segunda iteración: F3 y trazabilidad R2 |
| Revisores | Javi, José y Nacho. Revisión de las correcciones pendiente |
| Enlaces | [Issue #190](https://github.com/josejavigb/urbanpulse-/issues/190) · [Plantilla y reparto, PR #187](https://github.com/josejavigb/urbanpulse-/pull/187) · [DD-001, PR #189](https://github.com/josejavigb/urbanpulse-/pull/189) · [C4](../architecture/workspace.dsl) · [OpenAPI](../api/openapi.json) |

## 1. Resumen ejecutivo

Ana y Luis informan por separado de una farola apagada y cada uno adjunta una foto. Se propone conservar dos reportes privados vinculados a una incidencia operativa común. Un operador decide la unión y un técnico tramita una sola avería. Cada ciudadano sigue su propio reporte y recibe avisos. El riesgo principal es migrar identidad, estados e historial sin alterar permisos ni perder trazabilidad. El diseño incorpora las revisiones de P3, P4 y DD-001.

## 2. Contexto y problema

- **Situación actual verificable:** cada alta crea una incidencia con un reportante ([IncidentService](../../src/main/java/com/urbanpulse/backend/incidents/IncidentService.java)). La detección asíncrona filtra incidencias anteriores abiertas, de igual categoría, a 100 m y dentro de 30 días, su puntuación se calcula por distancia, sin semántica ([search/006](../specs/search/006-deteccion-automatica-duplicados/spec.md), [código](../../src/main/java/com/urbanpulse/backend/search/DuplicateDetectionService.java)).
- **Problema:** la revisión de la [bandeja](../../frontend/src/features/search/inbox/DuplicateCandidates.tsx) confirma o rechaza un candidato, pero [confirmar](../../src/main/java/com/urbanpulse/backend/search/DuplicateSearchService.java) solo cambia su estado y motivo. No fusiona incidencias, historial, evidencia ni avisos. No consta actor o fecha de decisión en el candidato. Un rechazo por duplicado no enlaza el candidato ([D-L18](../specs/lifecycle/deuda-tecnica.md)).
- **Motivación:** [F3](https://github.com/josejavigb/urbanpulse-/blob/docs/iteration-2-planning/docs/reparto.md) requiere un problema operativo para varios reportes sin perder seguimiento. La [PR #179](https://github.com/josejavigb/urbanpulse-/pull/179) es antecedente de la bandeja, no una implementación de la unión.

## 3. Objetivos, no objetivos y alcance

**Objetivos**
- O1. Preservar cada reporte, su autor, evidencia y seguimiento al unir o separar incidencias operativas.
- O2. Gestionar una única incidencia operativa y avisar a sus reportantes autorizados.
- O3. Conservar rutas actuales y trazabilidad entre servicios según el contrato que se apruebe.

**No objetivos**
- N1. Implementar la unión, migraciones, modelos semánticos o nuevos servicios en esta entrega.
- N2. Publicar las fotos o datos personales de un ciudadano a otro.

**Dentro del alcance:** diseño de datos, contratos, permisos, estados, avisos y migración de P2 con impacto en P3/P4 y panel. **Fuera del alcance:** implementación y aprobación de ADR.

## 4. Requisitos y drivers arquitectónicos

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| RF03, RF06 | Funcional | Ana y Luis registran y consultan sus reportes | Ambos conservan alta, listado, detalle e historial permitido, pruebas web y de integración | Alta |
| RF16, F3 | Funcional | Un operador revisa dos comunicaciones de la misma avería | Una incidencia operativa y dos reportes, decisión reversible y auditable | Alta |
| R2 | Calidad: trazabilidad | Correlacionar la incidencia entre servicios | UUID estable y único, incluidos registros anteriores, prueba de migración y eventos | Alta |
| RC-01 | Restricción | No romper rutas y respetar fronteras de módulos | Pruebas de contrato y `ModularityTests` | Alta |
| RQ-01 | Privacidad | Un reportante intenta leer la foto ajena | 404 para ciudadano ajeno, prueba de acceso directo | Alta |

Los identificadores F3 y R2 proceden del [reparto propuesto](https://github.com/josejavigb/urbanpulse-/blob/docs/iteration-2-planning/docs/reparto.md), [RF oficiales](../rf.md). No se fija un SLO sin medición.

## 5. Arquitectura actual y dependencias

- **C4 Contexto/Contenedores:** [modelo vigente](../architecture/workspace.dsl), monolito modular y PostgreSQL, [ADR-0003](../architecture/adrs/0003-monolito-modular-por-dominio.md) y [ADR-0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md).
- **Flujo actual:** alta → `IncidentCreated` → candidatos → decisión del operador. El ciclo y los avisos se gestionan por incidencia y un único reportante ([StatusChangeService](../../src/main/java/com/urbanpulse/backend/lifecycle/StatusChangeService.java), [NotificationListener](../../src/main/java/com/urbanpulse/backend/lifecycle/notification/NotificationListener.java)), «Mis incidencias» consulta las propias ([pantalla](../../frontend/src/features/incidents/list/MyIncidentsPage.tsx)).
- **Dependencias y restricciones:** [DD-001](https://github.com/josejavigb/urbanpulse-/pull/189) está integrado en `develop` y fija el UUID, el formato de eventos y la cabecera de idempotencia. Coordinar con [#192](https://github.com/josejavigb/urbanpulse-/issues/192) permisos del personal, [#193](https://github.com/josejavigb/urbanpulse-/issues/193) filtros y cursor, [DD-005 #191](https://github.com/josejavigb/urbanpulse-/issues/191) y DD-006 para recuentos.

## 6. Alternativas consideradas

**Modelo de datos**

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | Reporte independiente y una incidencia operativa con varios reportes | Identidades, evidencia y estado común explícitos, separación trazable | Migración y adaptación de consumidores | Flujo actual por reportante y [#197](https://github.com/josejavigb/urbanpulse-/issues/197) |
| B | Mantener incidencias actuales y enlazar una principal | Menor cambio inicial de rutas | Mezcla datos de una persona con estado común, cadenas, permisos e historial complejos | Modelo actual en P2 |

**Decisión sobre quién puede unir**

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| C | Unión automática por puntuación | Menos decisiones manuales | Cercanía no demuestra identidad, unión errónea y exposición de datos | El score actual solo mide distancia |
| D | Unión explícita por operador | Permite revisar evidencia y conflictos | Requiere trabajo de revisión y resolución de concurrencia | [search/005](../specs/search/005-gestion-candidatos-duplicados/spec.md) |

**Criterios de comparación:** identidad, privacidad, reversibilidad, compatibilidad y coste de migración. **Elección propuesta y justificación:** A con D. Se acepta más trabajo de migración para conservar la evidencia por reporte. Revisar si un prototipo evidencia que otra solución protege igual y simplifica sustancialmente los contratos.

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** sin cambios en actores. **Contenedores (L2):** se mantiene el modelo vigente, los servicios propuestos dependen de DD-001.
- **Componentes (L3):** P2 posee reporte e incidencia, P4 propone candidatos y P3 gestiona el ciclo a través de contratos públicos acordados, sin acceso a repositorios ajenos.
**Glosario.** El *reporte* es la comunicación privada de un ciudadano. La *incidencia operativa* es la avería que tramita el ayuntamiento. El *candidato* es la sugerencia de P4 de que dos incidencias operativas describen la misma avería.

```mermaid
erDiagram
    INCIDENCIA_OPERATIVA ||--|{ REPORTE : agrupa
    REPORTE ||--o{ ADJUNTO : contiene
    REPORTE ||--o{ COMENTARIO : conserva
    INCIDENCIA_OPERATIVA ||--o{ CAMBIO_ESTADO : registra
    INCIDENCIA_OPERATIVA ||--o{ ASIGNACION : recibe
    CAMBIO_ESTADO ||--o{ AVISO : origina
    CIUDADANO ||--o{ AVISO : recibe
    CIUDADANO ||--o{ REPORTE : presenta
```

El diagrama representa incidencias operativas activas y avisos de cambio de estado. P2 conserva también la equivalencia histórica de los UUID absorbidos. P4 posee los candidatos y participa a través de su fachada.

### 7.2. Interfaces y contratos

| Operación | Identidad y respuesta propuestas |
|---|---|
| Alta con `POST /api/v1/incidents` | Crea un reporte y su primera incidencia operativa. Devuelve 201, el `id` numérico del reporte para sus enlaces y el `uuid` de la incidencia operativa para correlación. |
| «Mis incidencias» con `GET /api/v1/incidents?reporter=me` | Una fila por reporte propio, con su fecha de alta, estado compartido y la paginación actual por cursor (#193). |
| Detalle con `GET /api/v1/incidents/{id}` y subrecursos | El ID numérico histórico identifica el reporte. P2 comprueba la propiedad antes de resolver su incidencia operativa. El detalle devuelve el UUID vigente. Historial, fotos y comentarios respetan la visibilidad de §7.3. |
| Bandeja y mapa del personal | Una fila o punto por incidencia operativa visible, con `reportCount`. El técnico conserva el filtro de asignaciones. Buscar candidatos compara un reporte nuevo con incidencias operativas abiertas y genera como máximo un candidato por par. |
| Unir con `POST /api/v1/operational-incidents/{id}:merge` | Acción del operador. El ID numérico local corresponde a la superviviente. El cuerpo contiene `absorbedId`, `candidateId` y `reason`. La bandeja ofrece «Unir» sobre el candidato pendiente. P4 registra la confirmación asociada a la unión. |
| Separar con `POST /api/v1/operational-incidents/{id}:split` | Acción del operador. El cuerpo contiene `reportId` y `reason`. El grupo de origen debe conservar al menos otro reporte. Se crea una incidencia operativa con UUID nuevo. |

Las dos acciones reciben `Idempotency-Key` (UUID generado por el cliente, DD-001). Devuelven 200 con los dos UUID, los recuentos resultantes y el `eventId`. La API devuelve 401 sin sesión, 403 por rol, 404 por recurso inexistente o reporte ciudadano ajeno, 409 por conflicto de estado o reutilización de clave con otro cuerpo y 422 por motivo vacío. Las rutas de acción son propuestas para la spec y [OpenAPI](../api/openapi.json). [#196](https://github.com/josejavigb/urbanpulse-/issues/196) mantiene los identificadores locales dentro del monolito.

P2 registra el cambio y el evento en la misma transacción. Usa el sobre de DD-001/DD-003 con `eventId`, `type`, `version`, `occurredAt`, `incidentUuid`, `actor` y `data`. En `INCIDENT_MERGED`, `incidentUuid` identifica a la superviviente y `data.absorbedUuid` a la absorbida. En `INCIDENT_SPLIT`, identifica al origen y `data.newUuid` a la nueva. El motivo queda en la auditoría autorizada. Auditoría indexa ambos UUID para recuperar la relación desde cualquiera de ellos. P4 procesa cada evento una vez por `eventId` aunque se entregue varias veces.

### 7.3. Modelo y gestión de datos

| Dato | Propiedad y regla |
|---|---|
| `incidents` y reportes (P2) | `incidents` representa incidencias operativas. Su clave local sigue siendo numérica y su columna `uuid` es única y estable. Cada reporte tiene un ID numérico propio y referencia a la incidencia operativa vigente. Las fotos y los comentarios conservan reporte y autor. |
| `status_changes` y `assignments` (P3) | Pertenecen a la incidencia operativa. Al unir, la superviviente conserva estado, asignación e historial. Se preserva el historial de la absorbida bajo su UUID. |
| `notifications` (P3) | Cada aviso pertenece a un destinatario y evento. La fachada interna de P2 facilita los reportantes distintos y los IDs de sus propios reportes vigentes al producirse el cambio. P3 fija esos destinatarios para el envío y sus reintentos. |
| `duplicate_candidates` (P4) | Cada par identifica dos incidencias operativas por IDs locales. Se conserva el par original para auditoría. Al unir, P4 confirma el candidato que originó la acción, cierra como obsoletos otros pendientes internos y recalcula los externos sin duplicar pares. Al separar, vuelve a evaluar los pares afectados. |
| Panel (DD-006) | `reports` e `incidents` se cuentan por separado. La fecha de referencia de la incidencia operativa es la del reporte más antiguo de su grupo. Una unión resta una incidencia desde el instante de unión. Una separación suma una desde el instante de separación. Los periodos anteriores conservan los recuentos que tenían entonces. |

**Ejemplo verificable.** Ana crea el reporte 101 el lunes (UUID A) y Luis el 102 el martes (UUID B). El miércoles un operador une B en A. El mapa muestra un punto con dos reportes. La auditoría puede llegar a esa decisión desde A y B. Ana y Luis reciben el siguiente cambio de estado una vez cada uno. En el detalle ciudadano aparecen el estado, la fecha y el texto público. Ana solo puede abrir sus fotos y comentarios. Luis tampoco recibe el motivo libre del operador. El jueves el operador separa el reporte 101. Se crea C con fecha de referencia del lunes. A conserva el 102, queda con un reporte y pasa a tener el martes como fecha de referencia. El miércoles sigue contando dos reportes y una incidencia. B permanece como UUID histórico.

### 7.4. Fallos, concurrencia y resiliencia

Solo se puede absorber una incidencia operativa abierta **antes de su primera asignación** (`REPORTED` o `VALIDATED`). La superviviente debe estar abierta y conserva su estado y su asignación, incluso si ya tiene técnico. Como propuesta para la separación, la nueva empieza en `REPORTED`, sin técnico, para que P3 valide el trabajo que procede. La separación conserva el historial previo y el motivo. Cualquier ciudadano con un reporte vinculado puede solicitar la reapertura desde `RESOLVED`. Desde `CLOSED` se rechaza la transición.

La unión adquiere los bloqueos de las dos filas en orden creciente de ID y relee su estado mediante el mecanismo de [incidents/007](../specs/incidents/007-bloqueos/spec.md). La separación bloquea el origen y comprueba la pertenencia del reporte. Una asignación concurrente usa el mismo bloqueo. Se impide absorber una incidencia recién asignada. P2 y la fachada P4 coordinan la comprobación del candidato pendiente y su confirmación en la transacción del monolito. Un fallo revierte ambos cambios. El ajuste del resto de candidatos y la entrega a auditoría se pueden reintentar desde el registro de eventos.

La clave de idempotencia se asocia al actor, la operación y el cuerpo. Una repetición idéntica recupera el resultado original. Las notificaciones se deduplican por evento y destinatario. Si un ciudadano presentó dos reportes, recibe un único aviso con enlaces permitidos.

### 7.5. Seguridad

La autorización se comprueba en cada recurso, incluida la descarga directa. Unir reportes no concede acceso a evidencias ajenas. `OPERATOR` decide y revierte la unión, la matriz de acceso del personal y la política de notas visibles se coordinan con #192 y P3. Registrar auditoría sin incluir contenido privado innecesario. Estado y reasignaciones no deben exponer datos por rutas antiguas ni alias de UUID.

### 7.6. Operación y despliegue

Medir uniones, conflictos, separaciones y errores de entrega sin incluir datos personales. No se proponen umbrales numéricos sin línea base, coordinar con DD-007. El despliegue gradual, copias de seguridad y retorno requieren una ventana de escrituras y reconciliación entre P2, P3 y P4. No añadir infraestructura nueva en esta propuesta sin ADR.

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Reporte separado e incidencia operativa | Aislamiento de datos y recuentos explícitos | Migrar datos y contratos | Sí, modelo y límites entre módulos |
| Unión humana reversible | Control de decisiones erróneas | Trabajo de revisión y concurrencia | Evaluar con el ADR del modelo |
| UUID adicional manteniendo rutas | Trazabilidad y compatibilidad | Dos identidades que documentar | Sí, coordinado con DD-001 |

Los ADR [0003](../architecture/adrs/0003-monolito-modular-por-dominio.md), [0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md) y [0008](../architecture/adrs/0008-convenciones-api-rest-y-contrato-openapi.md) siguen vigentes. Revisar también [ADR-0014](../architecture/adrs/0014-permitir-que-search-consulte-las-asignaciones-de-lifecycle.md) y [ADR-0015](../architecture/adrs/0015-permitir-que-search-consulte-el-contexto-urbano.md) porque la búsqueda cruza asignaciones y contexto por ID de incidencia operativa.

## 9. Plan de implementación y migración

1. Tras aprobación, acordar specs y planes por bloque, contratos y pruebas con sus responsables.
2. Inventariar incidencias, reportantes, estados, asignaciones, historial, comentarios y adjuntos. Crear un reporte con el ID público previo por cada incidencia existente y vincularlo a su incidencia operativa. Conservar el UUID de `incidents` si ya existe. Verificar por separado la propiedad de adjuntos, las claves de P3/P4 y los conteos.
3. Mantener los rechazados y reconciliar los pendientes tras el relleno. Cerrar como obsoletos los pares que queden dentro de una única incidencia operativa. Los confirmados solo prueban la valoración del par: conservarlos para revisión humana, sin unir automáticamente ni inferir estados o permisos.
4. Ensayar copia y restauración de BD y ficheros. Mantener compatibilidad y un procedimiento de retorno con conciliación de escrituras producidas tras el corte, no restaurar una instantánea antigua sobre cambios nuevos sin reconciliarlos.

**Dependencias:** [#196](https://github.com/josejavigb/urbanpulse-/issues/196), [#197](https://github.com/josejavigb/urbanpulse-/issues/197), DD-001 y dueños de P3/P4. **Impacto en versiones anteriores:** las rutas existentes deben continuar resolviendo el reporte propio durante la transición, verificarlo antes del corte.

## 10. Estrategia de verificación y evaluación

| Requisito | Prueba/experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| F3, RF06 | Un operador une y separa reportes de Ana y Luis, cada ciudadano consulta el suyo | PostgreSQL Testcontainers, dos usuarios y operador | 2 reportes y 1 incidencia operativa al unir, 2 incidencias operativas al separar | Tests de integración y UI |
| RF02, RF05 | Descarga ajena y consulta de historial antes/después de unión | Tests web 401/403/404 y dos ciudadanos | Ninguna evidencia o nota privada ajena | Tests web y contrato |
| RF16 | Repetición y dos operadores simultáneos | PostgreSQL real en CI | Un vínculo y una auditoría por operación, conflicto seguro | Tests concurrentes |
| RF14, R2 | Evento duplicado, avisos y UUID histórico | Listener con entrega repetida | Un aviso por destinatario y evento, UUID estable | Tests de integración |
| F3, RF07 | Secuencia lunes–jueves de §7.3, entrega duplicada a P4 y auditoría, y carrera entre asignación y unión | Dos ciudadanos, operador y técnico | Un punto por incidencia visible, recuento histórico estable y ningún trabajo asignado absorbido | Prueba de contrato con P3, P4 y panel |
| Migración | Datos de estados mixtos, restauración y lectura antigua | Copia de datos y almacenamiento simulado | Sin referencias huérfanas ni pérdida no reconciliada | Informe de conteos y ensayo de reversión |

Son verificaciones futuras, no resultados ejecutados. Tests unitarios, web, Testcontainers, `ModularityTests` y `OpenApiContractTest` corresponden a la estrategia del proyecto, el comportamiento de servicios externos requerirá además pruebas en su entorno real.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | El UUID adicional y las rutas numéricas serán compatibles | Contrato transversal | Nacho y Fernando acuerdan DD-001/#196 |
| R-1 | Riesgo | Historiales o asignaciones incompatibles | Unión incorrecta | José y Fernando verifican la carrera asignación/unión de §7.4 |
| Q-1 | Pregunta | Regla de unión y reapertura acordada con José (§7.4). ¿Se ratifica REPORTED como estado inicial tras separar? | Ciclo y avisos | José y Fernando deciden con P3 |
| Q-2 | Pregunta | ¿Qué datos del historial común ve cada ciudadano y qué acceso tiene el personal? | Privacidad | Fernando y responsables de #192 acuerdan matriz |
| Q-3 | Pregunta | Recuentos y fechas incorporados en §7.3 a propuesta de Javi | Panel | Javi y Fernando contrastan el ejemplo con DD-006 |
| Q-4 | Pregunta | ¿Retención, caducidad de claves y estrategia exacta de retorno? | Operación y recuperación | Fernando y equipo las definen en las specs |

## 12. Revisión y resultado

- **Comentarios de revisión:** Javi aprobó el modelo A+D y propuso recuentos y tratamiento de candidatos. José precisó unión, asignación, reapertura y avisos. Nacho revisó UUID, rutas, bloqueo y dependencias. [Discusión de la PR #212](https://github.com/josejavigb/urbanpulse-/pull/212).
- **Resolución:** correcciones incorporadas el 27/11. Pendiente de confirmación por los revisores.
- **Decisiones registradas:** ninguna nueva, ADR derivados por proponer tras revisión.
- **Diferencias observadas tras implementar:** no aplica, implementación pendiente.

## Checklist de aprobación

- [ ] Problema y alcance delimitados.
- [ ] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [ ] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [ ] Diagramas, datos y contratos coherentes.
- [ ] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [ ] Criterios de aceptación verificables y plan de pruebas reproducible.
- [ ] Riesgos y cuestiones abiertas explícitos.
- [ ] Revisión técnica realizada, ADR enlazados cuando corresponde.
