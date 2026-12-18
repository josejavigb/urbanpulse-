# Requisitos funcionales — UrbanPulse

Los 26 oficiales, tal como los define el documento del proyecto. No se añade ninguno por cuenta propia; si alguno se aplaza, queda registrado en `reparto.md`, no se elimina de esta lista.

| ID | Requisito | Definición |
|---|---|---|
| RF01 | Identidad y acceso | El sistema permitirá registro o acceso de usuarios y autenticación de personal autorizado. |
| RF02 | Roles y permisos | El sistema aplicará permisos diferenciados para ciudadanía, operadores, técnicos, administración y analistas. |
| RF03 | Registrar incidencia | El ciudadano podrá registrar una incidencia con título, descripción, posición y categoría opcional. |
| RF04 | Localización | La incidencia conservará coordenadas, dirección normalizada y precisión de la localización. |
| RF05 | Evidencias | Se podrán adjuntar fotografías u otros ficheros con validación de tipo y tamaño. |
| RF06 | Consulta y seguimiento | El usuario podrá consultar detalle, estado, fechas e historial visible de sus incidencias. |
| RF07 | Búsqueda | El personal podrá buscar y filtrar por estado, categoría, fecha, prioridad, distrito y departamento. |
| RF08 | Mapa | El sistema mostrará incidencias y capas urbanas relevantes en un mapa. |
| RF09 | Validación | Un operador podrá validar, solicitar información o rechazar un reporte dejando motivo. |
| RF10 | Prioridad | El sistema permitirá establecer prioridad manual o asistida y conservar su justificación. |
| RF11 | Asignación | Una incidencia validada podrá asignarse a un departamento, equipo o técnico. |
| RF12 | Ciclo de vida | Los cambios de estado respetarán transiciones permitidas y quedarán auditados. |
| RF13 | Colaboración | Operadores y técnicos podrán añadir comentarios, evidencias y datos de resolución. |
| RF14 | Notificaciones | El sistema notificará cambios relevantes mediante canales configurables. |
| RF15 | Estadísticas | Se calcularán indicadores por categoría, territorio, estado y tiempo de resolución. |
| RF16 | Duplicados | El sistema podrá sugerir incidencias similares por proximidad, tiempo y semántica. |
| RF17 | Análisis zonal | Se podrán consultar incidencias y contexto agregado para una zona y periodo. |
| RF18 | Auditoría | Se registrarán acciones administrativas, decisiones asistidas y cambios relevantes. |
| RF19 | Informes | El sistema generará informes operativos y territoriales exportables. |
| RF20 | Asistencia inteligente | La plataforma podrá clasificar, priorizar, resumir y recomendar con indicación de confianza. |
| RF21 | Barrio y distrito | El sistema identificará barrio y distrito a partir de la localización. |
| RF22 | Activo urbano | El sistema podrá asociar una incidencia a un activo urbano próximo. |
| RF23 | Contexto externo | El sistema podrá obtener información contextual de fuentes externas. |
| RF24 | Vista contextual | El operador podrá visualizar el contexto urbano asociado. |
| RF25 | Correlación histórica | El sistema podrá correlacionar incidencias con variables urbanas históricas. |
| RF26 | Degradación controlada | La falta de disponibilidad de una fuente externa no impedirá crear la incidencia. |

## Ciclo de vida de la incidencia

`REPORTED → VALIDATED → ASSIGNED → IN_PROGRESS → RESOLVED → CLOSED`, con ramas a `REJECTED` (tras REPORTED o VALIDATED) y `REOPENED` (tras RESOLVED).

## Entidades principales del dominio

`Incident` (central), `User`, `UrbanAsset`, `UrbanContext`, `Attachment`, `Assignment`, `StatusChange`, `ExternalObservation`, `Notification`, `KnowledgeDocument` (RAG, fuera de alcance: en rojo en el enunciado, `reparto.md`, sección 6).
