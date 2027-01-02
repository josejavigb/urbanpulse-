# DD-004 — Incidencias normalizadas

| Metadato | Valor |
|---|---|
| Estado | Aceptado (validado por el profesor el 1 de diciembre; ADR derivado: [ADR-0029](../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md), aceptado el 2026-12-20) |
| Autoría | Fernando Pinilla Molina |
| Fecha / última revisión | 2026-11-27 / 2027-01-01 |
| Iteración | Segunda iteración: F3 y trazabilidad R2 |
| Revisores | Javi, José y Nacho (revisión del equipo terminada en la PR #212); validado por el profesor en la sesión del 1 de diciembre (versión preliminar entregada en el Campus Virtual el 30 de noviembre) |
| Enlaces | [Issue #190](https://github.com/josejavigb/urbanpulse-/issues/190) · [Plantilla](plantilla.md) · [Reparto](../reparto.md) · [DD-001](DD-001-arquitectura-segunda-iteracion.md) · [C4](../architecture/workspace.dsl) · [OpenAPI](../api/openapi.json) · [ADR-0029](../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md) · Specs [incidents/018](../specs/incidents/018-reportes-e-incidencia-operativa/spec.md), [incidents/020](../specs/incidents/020-reportes-en-bandeja-y-mapa/spec.md), [search/016](../specs/search/016-unir-desde-el-candidato/spec.md), [lifecycle/029](../specs/lifecycle/029-avisar-a-todos-los-reportantes/spec.md) y [frontend/023](../specs/frontend/023-unir-y-separar-reportes/spec.md) · [Actualización #233](https://github.com/josejavigb/urbanpulse-/issues/233) |

## 1. Resumen ejecutivo

Ana y Luis informan por separado de una farola apagada y cada uno adjunta una foto. Se propone conservar dos reportes privados vinculados a una incidencia operativa común. Un operador decide la unión y un técnico tramita una sola avería. Cada ciudadano sigue su propio reporte y recibe avisos. El riesgo principal es migrar identidad, estados e historial sin alterar permisos ni perder trazabilidad. El diseño incorpora las revisiones de P3, P4 y DD-001.

## 2. Contexto y problema

- **Situación actual verificable:** cada alta crea una incidencia con un reportante ([IncidentService](../../src/main/java/com/urbanpulse/backend/incidents/IncidentService.java)). La detección asíncrona filtra incidencias anteriores abiertas, de igual categoría, a 100 m y dentro de 30 días, su puntuación se calcula por distancia, sin semántica ([search/006](../specs/search/006-deteccion-automatica-duplicados/spec.md), [código](../../src/main/java/com/urbanpulse/backend/search/DuplicateDetectionService.java)).
- **Problema:** la revisión de la [bandeja](../../frontend/src/features/search/inbox/DuplicateCandidates.tsx) confirma o rechaza un candidato, pero [confirmar](../../src/main/java/com/urbanpulse/backend/search/DuplicateSearchService.java) solo cambia su estado y motivo. No fusiona incidencias, historial, evidencia ni avisos. No consta actor o fecha de decisión en el candidato. Un rechazo por duplicado no enlaza el candidato ([D-L18](../specs/lifecycle/deuda-tecnica.md)).
- **Motivación.** F3 requiere gestionar una incidencia operativa para varios reportes sin perder seguimiento. [Reparto](../reparto.md) · [Antecedente de la bandeja, PR #179](https://github.com/josejavigb/urbanpulse-/pull/179)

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

Los identificadores F3 y R2 proceden del [reparto](../reparto.md). Véanse los [RF oficiales](../rf.md). Los objetivos de rendimiento están pendientes de medición.

## 5. Arquitectura actual y dependencias

- **C4 Contexto/Contenedores:** [modelo vigente](../architecture/workspace.dsl), monolito modular y PostgreSQL, [ADR-0003](../architecture/adrs/0003-monolito-modular-por-dominio.md) y [ADR-0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md).
- **Flujo actual:** alta → `IncidentCreated` → candidatos → decisión del operador. El ciclo y los avisos se gestionan por incidencia y un único reportante ([StatusChangeService](../../src/main/java/com/urbanpulse/backend/lifecycle/StatusChangeService.java), [NotificationListener](../../src/main/java/com/urbanpulse/backend/lifecycle/notification/NotificationListener.java)), «Mis incidencias» consulta las propias ([pantalla](../../frontend/src/features/incidents/list/MyIncidentsPage.tsx)).
- **Dependencias y restricciones.** El [DD-001](DD-001-arquitectura-segunda-iteracion.md) fija el UUID, el formato de eventos y la cabecera de idempotencia. Coordinar permisos del personal en [#192](https://github.com/josejavigb/urbanpulse-/issues/192), filtros y cursor en [#193](https://github.com/josejavigb/urbanpulse-/issues/193), adjuntos con [DD-005 #191](https://github.com/josejavigb/urbanpulse-/issues/191) y recuentos con el [DD-006](DD-006-panel-operacion.md).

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
| Separar con `POST /api/v1/operational-incidents/{id}:split` | Acción del operador. El cuerpo contiene `reportId` y `reason`. El grupo de origen conserva al menos otro reporte. La incidencia nueva tiene UUID propio, estado `REPORTED`, carece de técnico y empieza con una sola entrada que registra el motivo y el UUID de origen. El reportante recibe un aviso de la separación. |
| Confirmar o solicitar reapertura desde el reporte | En el modelo normalizado, `POST /api/v1/incidents/{id}:confirm` de [#228](https://github.com/josejavigb/urbanpulse-/issues/228) y `:reopen` operan sobre la incidencia en `RESOLVED`. Cualquier ciudadano con un reporte propio vinculado puede confirmar la resolución o solicitar la reapertura a través de ese reporte. |

Las dos acciones reciben `Idempotency-Key` (UUID generado por el cliente, DD-001). Devuelven 200 con los dos UUID, los recuentos resultantes y el `eventId`. La API devuelve 401 sin sesión, 403 por rol, 404 por recurso inexistente o reporte ciudadano ajeno, 409 por conflicto de estado o reutilización de clave con otro cuerpo y 422 por motivo vacío. Las rutas de acción son propuestas para la spec y [OpenAPI](../api/openapi.json). [#196](https://github.com/josejavigb/urbanpulse-/issues/196) mantiene los identificadores locales dentro del monolito.

P2 registra el cambio y el evento en la misma transacción. Usa el sobre de DD-001/DD-003 con `eventId`, `type`, `version`, `occurredAt`, `incidentUuid`, `actor` y `data`. En `INCIDENT_MERGED`, `incidentUuid` identifica a la superviviente y `data.absorbedUuid` a la absorbida. En `INCIDENT_SPLIT`, identifica al origen y `data.newUuid` a la nueva. El motivo queda en la auditoría autorizada. Auditoría indexa ambos UUID para recuperar la relación desde cualquiera de ellos. P4 procesa cada evento una vez por `eventId` aunque se entregue varias veces.

> **Nota (2027-01-01):** el UUID de la otra incidencia va en `data.relatedIncidentUuid` en los dos eventos, en lugar de `absorbedUuid` y `newUuid`. El motivo no llega a la auditoría (spec [`lifecycle/030`](../specs/lifecycle/030-uniones-y-separaciones-en-auditoria/spec.md)).

### 7.3. Modelo y gestión de datos

| Dato | Propiedad y regla |
|---|---|
| `incidents` y reportes (P2) | `incidents` representa incidencias operativas. Su clave local sigue siendo numérica y su columna `uuid` es única y estable. Cada reporte tiene un ID numérico propio y referencia a la incidencia operativa vigente. Las fotos y los comentarios conservan reporte y autor. |
| `status_changes` y `assignments` (P3) | Pertenecen a la incidencia operativa. Al unir, la superviviente conserva estado, asignación e historial. Se preserva el historial de la absorbida bajo su UUID. Al separar, la nueva solo registra la entrada inicial y el historial anterior se consulta desde el origen según sus permisos. |
| `notifications` (P3) | Cada aviso pertenece a un destinatario y evento. La fachada interna de P2 facilita los reportantes distintos y los IDs de sus propios reportes vigentes al producirse el cambio. P3 fija esos destinatarios para el envío y sus reintentos. El aviso de separación se dirige a quien presentó el reporte separado, con un enlace a su propio reporte y una explicación pública del cambio. |
| `duplicate_candidates` (P4) | Cada par identifica dos incidencias operativas por IDs locales. Se conserva el par original para auditoría. Al unir, P4 confirma el candidato que originó la acción, cierra como obsoletos otros pendientes internos y recalcula los externos sin duplicar pares. Al separar, vuelve a evaluar los pares afectados. |
| Panel (DD-006) | `reports` e `incidents` se cuentan por separado. La fecha de referencia de la incidencia operativa es la del reporte más antiguo de su grupo. Una unión resta una incidencia desde el instante de unión. Una separación suma una desde el instante de separación. Los periodos anteriores conservan los recuentos que tenían entonces. |

**Ejemplo verificable.** Ana crea el reporte 101 el lunes (UUID A) y Luis el 102 el martes (UUID B). El miércoles un operador une B en A. El mapa muestra un punto con dos reportes. La auditoría puede llegar a esa decisión desde A y B. Ana y Luis reciben el siguiente cambio de estado una vez cada uno. Mientras estén vinculados a A, cualquiera puede confirmar la resolución o solicitar la reapertura desde su reporte si A está en `RESOLVED`. Cada uno solo puede abrir sus fotos y comentarios, y el detalle ciudadano muestra el estado, la fecha y el texto público.

El jueves el operador separa el reporte 101. Se crea C en `REPORTED`, sin técnico y con una sola entrada inicial que registra el motivo y el UUID A. El historial previo sigue bajo A y se consulta con los permisos de A. Ana recibe un aviso que explica el cambio y enlaza su reporte 101. El motivo libre del operador permanece en el historial autorizado. C tiene como fecha de referencia el lunes. A conserva el 102, queda con un reporte y toma el martes como fecha de referencia. El miércoles sigue contando dos reportes y una incidencia. B permanece como UUID histórico.

### 7.4. Fallos, concurrencia y resiliencia

Solo se puede absorber una incidencia operativa abierta **antes de su primera asignación** (`REPORTED` o `VALIDATED`). La superviviente debe estar abierta y conserva su estado y su asignación, incluso si ya tiene técnico. Tras una separación, la nueva empieza en `REPORTED`, sin técnico, para que P3 vuelva a validar el trabajo. El único registro inicial en `status_changes` guarda el motivo y el UUID de origen. Los cambios previos permanecen en la incidencia de origen y requieren sus permisos de consulta. Un ciudadano con un reporte propio vinculado a una incidencia `RESOLVED` puede confirmar o solicitar la reapertura por ese reporte. Desde `CLOSED` se rechazan ambas transiciones.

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

Las dos primeras decisiones quedan registradas en el [ADR-0029](../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md) (§12).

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
| F3, RF12, RF14 | Separar el reporte de Ana y repetir la entrega del evento | PostgreSQL Testcontainers e integración P2/P3 | C en `REPORTED`, sin técnico, una entrada inicial con motivo y UUID A, historial previo solo en A y un aviso para Ana con enlace permitido | Tests de integración y autorización |
| RF06, RF12 | Confirmar o solicitar reapertura con reportantes vinculados, un tercero y estados distintos | Tests web y de integración con #228 | En casos independientes se acepta a Ana o a Luis cuando su reporte está vinculado a la incidencia `RESOLVED`. Se deniega al tercero y se rechaza la acción desde `CLOSED` | Tests web y contrato |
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
| Q-2 | Pregunta | ¿Qué datos del historial común ve cada ciudadano y qué acceso tiene el personal? | Privacidad | Fernando y responsables de #192 acuerdan matriz |
| Q-3 | Pregunta | Recuentos y fechas incorporados en §7.3 a propuesta de Javi | Panel | Javi y Fernando contrastan el ejemplo con DD-006 |
| Q-4 | Pregunta | ¿Retención, caducidad de claves y estrategia exacta de retorno? | Operación y recuperación | Fernando y equipo las definen en las specs |

## 12. Revisión y resultado

- **Comentarios de revisión:** Javi aprobó el modelo A+D y propuso recuentos y tratamiento de candidatos. José precisó unión, asignación, reapertura y avisos. Nacho revisó UUID, rutas, bloqueo y dependencias. [Discusión de la PR #212](https://github.com/josejavigb/urbanpulse-/pull/212).
- **Resolución de Q-1.** José confirmó que la incidencia separada empieza en `REPORTED` y sin técnico. El 29/11 se incorporaron al contrato y a las pruebas la entrada inicial, la consulta del historial en el origen, el aviso al reportante separado y la confirmación o reapertura por cualquier reportante vinculado (§§7.2–7.4 y 10). José lo confirmó al aprobar la PR #212.
- **Validación del profesor (1 de diciembre):** le vale HTTP con *outbox*, pide un contenedor para cada base de datos (DD-001) y la entrega final es a principios de enero. No revisa el detalle de cada DD; las demás preguntas las decide el equipo.
- **Resolución:** Aceptado. La revisión del equipo terminó en la PR #212, el profesor lo validó el 1 de diciembre y su ADR derivado está aceptado.
- **Decisiones registradas:** [ADR-0029](../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md) (aceptado el 2026-12-20): la alternativa A con D. Cada alta crea un reporte (tabla `reports`) con el id de la incidencia con la que nació, y la unión la decide siempre un operador. El UUID de la incidencia operativa es el del [ADR-0018](../architecture/adrs/0018-uuid-estable-de-la-incidencia-junto-al-id-numerico.md), que sale del DD-001.
- **Diferencias observadas tras implementar (revisado el 2027-01-01 contra develop):**
  - **Rutas de unir y separar.** No existe `/operational-incidents/{id}`. Unir es `POST /api/v1/search/duplicates/{candidateId}:merge`, con `survivorIncidentId`, `Idempotency-Key` y un motivo opcional (§7.2 pedía 422 si venía vacío), desde un candidato `PENDING` o `CONFIRMED`; el operador elige la superviviente entre las dos del candidato, que pasa a `MERGED` (spec [`incidents/018`](../specs/incidents/018-reportes-e-incidencia-operativa/spec.md), decisiones 5 y 6, y spec [`search/016`](../specs/search/016-unir-desde-el-candidato/spec.md)). Separar es `POST /api/v1/incidents/{id}:split`, con `reportId` y el motivo, obligatorio. Ninguna de las dos respuestas lleva el `eventId`, y la de unir tampoco los UUID: devuelve el candidato, los dos ids y `reportCount`.
  - **Lista de reportes para el personal.** Se añadió `GET /api/v1/incidents/{id}/reports`, que no estaba en §7.2: sin ella el operador no sabe qué `reportId` separar (spec `incidents/018`, criterio 18). `reportCount` sale en el detalle del personal y, desde la spec [`incidents/020`](../specs/incidents/020-reportes-en-bandeja-y-mapa/spec.md), en la bandeja y el mapa; el ciudadano no lo ve.
  - **Historial y motivo.** La incidencia separada empieza sin historial, sin la entrada inicial que describen §§7.2 a 7.4 y 10. La auditoría une las dos por su UUID. El motivo de separar no se guarda en ningún sitio, y el de unir solo queda en el candidato (`decisionReason`, spec `search/016`); ninguno viaja en los eventos ni en la auditoría (deuda D-38 de [`incidents`](../specs/incidents/deuda-tecnica.md)).
  - **Absorbida.** No tiene estado propio: guarda `merged_into_id`, deja de salir en la bandeja, el mapa y los candidatos, y la máquina de estados de P3 no cambia ([ADR-0029](../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md)). Lo que aportó el personal en ella se queda allí y no se ve desde la superviviente (deuda D-37). La cuota de adjuntos cuenta por incidencia operativa, no por reporte (deuda D-40).
  - **Candidatos.** Además de confirmar el de la unión, `search` cierra como `OBSOLETE` los que tenían a la absorbida. Al separar no reevalúa los pares antiguos: busca duplicados de la incidencia nueva como si se acabara de crear, sin proponer la de origen (spec `search/016`, criterio 11).
  - **Separada sin `IncidentCreated`.** La incidencia nueva no publica `IncidentCreated`; el panel, los duplicados y el contexto urbano la atienden escuchando `IncidentReportSplit` (specs `search/016` y [`urbancontext/014`](../specs/urbancontext/014-entrega-contexto/spec.md)).
  - **Avisos.** Los destinatarios de un aviso se leen al crearlo, no al producirse el cambio, y quien tiene dos reportes en la misma incidencia recibe un aviso con el enlace al de menor id (spec [`lifecycle/029`](../specs/lifecycle/029-avisar-a-todos-los-reportantes/spec.md)). Al ciudadano no se le avisa de que su reporte se ha unido a otro.
  - **Pantallas.** Las dos están en develop (spec [`frontend/023`](../specs/frontend/023-unir-y-separar-reportes/spec.md), #390): ver y separar reportes desde el detalle (entrega 1) y unir desde los posibles duplicados de la bandeja (entrega 2, PR #451). Límite conocido: «Unir» solo se ofrece en los candidatos pendientes o en el que se acaba de confirmar, así que un candidato ya confirmado no se puede unir desde la web después de recargar (deuda D-F8 de [`frontend`](../specs/frontend/deuda-tecnica.md)).

## Checklist de aprobación

- [x] Problema y alcance delimitados.
- [x] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [x] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [x] Diagramas, datos y contratos coherentes.
- [x] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [x] Criterios de aceptación verificables y plan de pruebas reproducible.
- [x] Riesgos y cuestiones abiertas explícitos.
- [x] Revisión técnica realizada, ADR enlazados cuando corresponde (ADR-0029, §8 y §12).
