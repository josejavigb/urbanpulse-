# DD-004 — Incidencias normalizadas

| Metadato | Valor |
|---|---|
| Estado | Borrador |
| Autoría | Fernando Pinilla Molina |
| Fecha / última revisión | 2026-11-20 |
| Iteración | Segunda iteración: F3 y trazabilidad R2 |
| Revisores | Javi y José; revisión pendiente |
| Enlaces | [Issue #190](https://github.com/josejavigb/urbanpulse-/issues/190) · [Plantilla y reparto, PR #187](https://github.com/josejavigb/urbanpulse-/pull/187) · [DD-001, PR #189](https://github.com/josejavigb/urbanpulse-/pull/189) · [C4](../architecture/workspace.dsl) · [OpenAPI](../api/openapi.json) |

## 1. Resumen ejecutivo

Ana y Luis informan por separado de una farola apagada y cada uno adjunta una foto. Se propone conservar dos reportes privados vinculados a una incidencia operativa común. Un operador decide la unión y un técnico tramita una sola avería. Cada ciudadano sigue su propio reporte y recibe avisos. El riesgo principal es migrar identidad, estados e historial sin alterar permisos ni perder trazabilidad. Este diseño es una propuesta pendiente de revisión.

## 2. Contexto y problema

- **Situación actual verificable:** cada alta crea una incidencia con un reportante ([IncidentService](../../src/main/java/com/urbanpulse/backend/incidents/IncidentService.java)). La detección asíncrona filtra incidencias anteriores abiertas, de igual categoría, a 100 m y dentro de 30 días; su puntuación se calcula por distancia, sin semántica ([search/006](../specs/search/006-deteccion-automatica-duplicados/spec.md), [código](../../src/main/java/com/urbanpulse/backend/search/DuplicateDetectionService.java)).
- **Problema:** la revisión de la [bandeja](../../frontend/src/features/search/inbox/DuplicateCandidates.tsx) confirma o rechaza un candidato, pero [confirmar](../../src/main/java/com/urbanpulse/backend/search/DuplicateSearchService.java) solo cambia su estado y motivo. No fusiona incidencias, historial, evidencia ni avisos. No consta actor o fecha de decisión en el candidato. Un rechazo por duplicado no enlaza el candidato ([D-L18](../specs/lifecycle/deuda-tecnica.md)).
- **Motivación:** [F3](https://github.com/josejavigb/urbanpulse-/blob/docs/iteration-2-planning/docs/reparto.md) requiere un problema operativo para varios reportes sin perder seguimiento. La [PR #179](https://github.com/josejavigb/urbanpulse-/pull/179) es antecedente de la bandeja, no una implementación de la unión.

## 3. Objetivos, no objetivos y alcance

**Objetivos**
- O1. Preservar cada reporte, su autor, evidencia y seguimiento al unir o separar problemas.
- O2. Gestionar una única incidencia operativa y avisar a sus reportantes autorizados.
- O3. Conservar rutas actuales y trazabilidad entre servicios según el contrato que se apruebe.

**No objetivos**
- N1. Implementar la unión, migraciones, modelos semánticos o nuevos servicios en esta entrega.
- N2. Publicar las fotos o datos personales de un ciudadano a otro.

**Dentro del alcance:** diseño de datos, contratos, permisos, estados, avisos y migración de P2 con impacto en P3/P4 y panel. **Fuera del alcance:** implementación y aprobación de ADR.

## 4. Requisitos y drivers arquitectónicos

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| RF03, RF06 | Funcional | Ana y Luis registran y consultan sus reportes | Ambos conservan alta, listado, detalle e historial permitido; pruebas web y de integración | Alta |
| RF16, F3 | Funcional | Un operador revisa dos comunicaciones de la misma avería | Una incidencia operativa y dos reportes; decisión reversible y auditable | Alta |
| R2 | Calidad: trazabilidad | Correlacionar la incidencia entre servicios | UUID estable y único, incluidos registros anteriores; prueba de migración y eventos | Alta |
| RC-01 | Restricción | No romper rutas y respetar fronteras de módulos | Pruebas de contrato y `ModularityTests` | Alta |
| RQ-01 | Privacidad | Un reportante intenta leer la foto ajena | 404 para ciudadano ajeno; prueba de acceso directo | Alta |

Los identificadores F3 y R2 proceden del [reparto propuesto](https://github.com/josejavigb/urbanpulse-/blob/docs/iteration-2-planning/docs/reparto.md); [RF oficiales](../rf.md). No se fija un SLO sin medición.

## 5. Arquitectura actual y dependencias

- **C4 Contexto/Contenedores:** [modelo vigente](../architecture/workspace.dsl), monolito modular y PostgreSQL; [ADR-0003](../architecture/adrs/0003-monolito-modular-por-dominio.md) y [ADR-0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md).
- **Flujo actual:** alta → `IncidentCreated` → candidatos → decisión del operador. El ciclo y los avisos se gestionan por incidencia y un único reportante ([StatusChangeService](../../src/main/java/com/urbanpulse/backend/lifecycle/StatusChangeService.java), [NotificationListener](../../src/main/java/com/urbanpulse/backend/lifecycle/notification/NotificationListener.java)); «Mis incidencias» consulta las propias ([pantalla](../../frontend/src/features/incidents/list/MyIncidentsPage.tsx)).
- **Dependencias y restricciones:** [DD-001](https://github.com/josejavigb/urbanpulse-/pull/189) está en borrador. Su UUID, eventos y resiliencia no están aprobados. Coordinar con [#192](https://github.com/josejavigb/urbanpulse-/issues/192) permisos del personal, [#193](https://github.com/josejavigb/urbanpulse-/issues/193) filtros y cursor, [DD-005 #191](https://github.com/josejavigb/urbanpulse-/issues/191) y DD-006 para recuentos.

## 6. Alternativas consideradas

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | Reporte independiente y una incidencia operativa con varios reportes | Identidades, evidencia y estado común explícitos; separación trazable | Migración y adaptación de consumidores | Flujo actual por reportante y [#197](https://github.com/josejavigb/urbanpulse-/issues/197) |
| B | Mantener incidencias actuales y enlazar una principal | Menor cambio inicial de rutas | Mezcla datos de una persona con estado común; cadenas, permisos e historial complejos | Modelo actual en P2 |
| C | Unión automática por puntuación | Menos decisiones manuales | Cercanía no demuestra identidad; unión errónea y exposición de datos | El score actual solo mide distancia |
| D | Unión explícita por operador | Permite revisar evidencia y conflictos | Requiere trabajo de revisión y resolución de concurrencia | [search/005](../specs/search/005-gestion-candidatos-duplicados/spec.md) |

**Criterios de comparación:** identidad, privacidad, reversibilidad, compatibilidad y coste de migración. **Elección propuesta y justificación:** A con D. Se acepta más trabajo de migración para separar evidencia y problema; revisar si un prototipo evidencia que otra solución protege igual y simplifica sustancialmente los contratos.

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** sin cambios en actores. **Contenedores (L2):** se mantiene el modelo vigente; los servicios propuestos dependen de DD-001.
- **Componentes (L3):** P2 posee reporte e incidencia; P4 propone candidatos y P3 gestiona el ciclo a través de contratos públicos acordados, sin acceso a repositorios ajenos.
- **Secuencia:** alta de cada reporte → problema inicial → sugerencia → decisión humana → vínculo → cambios de estado y avisos por destinatario. Una incidencia agrupa uno o más reportes; cada reporte pertenece a una sola incidencia activa.

### 7.2. Interfaces y contratos

Hoy `/api/v1/incidents/{id}` usa un `Long`. Se propone conservar rutas de alta, «Mis incidencias» y detalle asociadas a cada reporte mediante correspondencia explícita. La respuesta proyecta el estado común sin exponer datos del otro reportante. Mantener filtro, orden y cursor de #193. La forma exacta de DTO y eventos, errores y versiones requiere spec coordinada y revisión de [OpenAPI](../api/openapi.json).

Ejemplo: rutas actuales 101 y 102 corresponden a reportes de Ana y Luis; tras unir, ambos apuntan al problema con UUID `550e8400-e29b-41d4-a716-446655440000`. El ID numérico de ruta, el ID propio del reporte y el UUID del problema tienen funciones diferentes. [#196](https://github.com/josejavigb/urbanpulse-/issues/196) depende de la decisión de DD-001 y de esta relación. No se presupone que el contrato esté aprobado.

### 7.3. Modelo y gestión de datos

Cada foto y comentario conserva el reporte y autor originales. Ana ve sus datos y el estado común; no ve la identidad, foto, comentario o motivo libre de Luis. El historial ciudadano muestra estado, fecha y texto seguro, sin actor ni notas privadas; el personal autorizado accede al detalle necesario conforme a la matriz pendiente de #192. El panel de DD-006 cuenta **dos reportes y una incidencia**, con definiciones y filtros acordados con Javi.

Un operador autorizado une con motivo y conserva auditoría de ambos identificadores. Si se rechaza un reporte por duplicado, la decisión debe enlazar el candidato y la incidencia relacionada, resolviendo D-L18; el rechazo y la unión son acciones distintas y sus efectos requieren acuerdo con P3 y P4. Al unir grupos elige el problema superviviente; el otro UUID permanece como referencia histórica y nunca se reutiliza. Separar crea una nueva incidencia para el reporte, mantiene los eventos históricos con sus identificadores originales y registra actor, fecha y motivo. Estado y asignación de la nueva incidencia se deciden expresamente, sin reescribir la historia.

### 7.4. Fallos, concurrencia y resiliencia

Bloquear ambas incidencias en orden estable y comprobar versiones y vínculos antes de confirmar en una transacción; una operación incompatible concurrente recibe 409. Una repetición con la misma clave y contenido devuelve el resultado previo sin duplicar unión, auditoría o avisos; reutilizar la clave con contenido distinto da conflicto. La entrega de eventos es al menos una vez: deduplicar por evento y destinatario. Un ciudadano con varios reportes recibe un aviso por evento con enlaces solo a reportes propios.

Al solicitar una reapertura desde un reporte se actúa sobre el problema común según la política acordada con P3. Hoy solo se reabre `RESOLVED`; `CLOSED` no se reabre ([IncidentStatus](../../src/main/java/com/urbanpulse/backend/incidents/IncidentStatus.java)). No ampliar esa transición sin decisión y contrato. Cierre, unión y separación requieren pruebas de carrera y de recuperación.

### 7.5. Seguridad

La autorización se comprueba en cada recurso, incluida la descarga directa. Unir reportes no concede acceso a evidencias ajenas. `OPERATOR` decide y revierte la unión; la matriz de acceso del personal y la política de notas visibles se coordinan con #192 y P3. Registrar auditoría sin incluir contenido privado innecesario. Estado y reasignaciones no deben exponer datos por rutas antiguas ni alias de UUID.

### 7.6. Operación y despliegue

Medir uniones, conflictos, separaciones y errores de entrega sin incluir datos personales. No se proponen umbrales numéricos sin línea base; coordinar con DD-007. El despliegue gradual, copias de seguridad y retorno requieren una ventana de escrituras y reconciliación entre P2, P3 y P4. No añadir infraestructura nueva en esta propuesta sin ADR.

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Reporte separado y problema operativo | Aislamiento de datos y recuentos explícitos | Migrar datos y contratos | Sí, modelo y límites entre módulos |
| Unión humana reversible | Control de decisiones erróneas | Trabajo de revisión y concurrencia | Evaluar con el ADR del modelo |
| UUID adicional manteniendo rutas | Trazabilidad y compatibilidad | Dos identidades que documentar | Sí, coordinado con DD-001 |

Los ADR [0003](../architecture/adrs/0003-monolito-modular-por-dominio.md), [0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md) y [0008](../architecture/adrs/0008-convenciones-api-rest-y-contrato-openapi.md) siguen vigentes; ninguna propuesta los modifica todavía.

## 9. Plan de implementación y migración

1. Tras aprobación, acordar specs y planes por bloque, contratos y pruebas con sus responsables.
2. Inventariar incidencias, reportantes, estados, asignaciones, historial, comentarios y adjuntos. Crear un reporte y un problema inicial por incidencia, preservando IDs y propiedad; comprobar referencias y conteos.
3. Conservar candidatos pendientes y rechazados. Los confirmados solo prueban la valoración del par: conservarlos para revisión humana, sin unir automáticamente ni inferir estados o permisos.
4. Ensayar copia y restauración de BD y ficheros. Mantener compatibilidad y un procedimiento de retorno con conciliación de escrituras producidas tras el corte; no restaurar una instantánea antigua sobre cambios nuevos sin reconciliarlos.

**Dependencias:** [#196](https://github.com/josejavigb/urbanpulse-/issues/196), [#197](https://github.com/josejavigb/urbanpulse-/issues/197), DD-001 y dueños de P3/P4. **Impacto en versiones anteriores:** las rutas existentes deben continuar resolviendo el reporte propio durante la transición; verificarlo antes del corte.

## 10. Estrategia de verificación y evaluación

| Requisito | Prueba/experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| F3, RF06 | Un operador une y separa reportes de Ana y Luis; cada ciudadano consulta el suyo | PostgreSQL Testcontainers, dos usuarios y operador | 2 reportes / 1 problema; 2 problemas tras separar | Tests de integración y UI |
| RF02, RF05 | Descarga ajena y consulta de historial antes/después de unión | Tests web 401/403/404 y dos ciudadanos | Ninguna evidencia o nota privada ajena | Tests web y contrato |
| RF16 | Repetición y dos operadores simultáneos | PostgreSQL real en CI | Un vínculo y una auditoría por operación; conflicto seguro | Tests concurrentes |
| RF14, R2 | Evento duplicado, avisos y UUID histórico | Listener con entrega repetida | Un aviso por destinatario y evento; UUID estable | Tests de integración |
| Migración | Datos de estados mixtos, restauración y lectura antigua | Copia de datos y almacenamiento simulado | Sin referencias huérfanas ni pérdida no reconciliada | Informe de conteos y ensayo de reversión |

Son verificaciones futuras, no resultados ejecutados. Tests unitarios, web, Testcontainers, `ModularityTests` y `OpenApiContractTest` corresponden a la estrategia del proyecto; el comportamiento de servicios externos requerirá además pruebas en su entorno real.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | El UUID adicional y las rutas numéricas serán compatibles | Contrato transversal | Nacho y Fernando acuerdan DD-001/#196 |
| R-1 | Riesgo | Historiales o asignaciones incompatibles | Unión incorrecta | José y Javi definen resolución y prueba concurrente |
| Q-1 | Pregunta | ¿Qué estados se admiten en unión y reapertura? | Ciclo y avisos | José y Fernando deciden con P3 |
| Q-2 | Pregunta | ¿Qué datos del historial común ve cada ciudadano y qué acceso tiene el personal? | Privacidad | Fernando y responsables de #192 acuerdan matriz |
| Q-3 | Pregunta | ¿Cómo se cuentan separaciones y series históricas? | Panel | Javi y Fernando acuerdan DD-006 |
| Q-4 | Pregunta | ¿Retención, caducidad de claves y estrategia exacta de retorno? | Operación y recuperación | Fernando y equipo las definen en las specs |

## 12. Revisión y resultado

- **Comentarios de revisión:** pendientes de Javi y José.
- **Resolución:** pendiente; estado Borrador.
- **Decisiones registradas:** ninguna nueva; ADR derivados por proponer tras revisión.
- **Diferencias observadas tras implementar:** no aplica; implementación pendiente.

## Checklist de aprobación

- [ ] Problema y alcance delimitados.
- [ ] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [ ] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [ ] Diagramas, datos y contratos coherentes.
- [ ] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [ ] Criterios de aceptación verificables y plan de pruebas reproducible.
- [ ] Riesgos y cuestiones abiertas explícitos.
- [ ] Revisión técnica realizada; ADR enlazados cuando corresponde.
