# DD-002 — Servicio de datos externos: contexto urbano y meteorología

**Estado actualizado, 26/12/2026:** los apartados de situación de noviembre son
históricos. ADR-0022/0023/0024/0025/0027 y el canal común están integrados; #371
ya conserva el UUID para la auditoría. ADR-0029 aceptado en #392 y modelo inicial
de reportes integrado en #353. La [spec y plan 012](../specs/urbancontext/012-base-servicio-datos-externos/spec.md)
están aprobados por Fernando y José en #391 y su implementación usa #387. Separan
la base independiente de los
[acuerdos de integración todavía abiertos](../specs/urbancontext/012-base-servicio-datos-externos/acuerdos.md).
No se declara completado F4 ni se acepta ADR-0017 por esta actualización. RF04
se retoma tras el microservicio obligatorio; las fotos F-A/F-B se conservan.

Los siguientes incrementos se agrupan en dos specs: [013, fuentes y refresco](../specs/urbancontext/013-fuentes-y-refresco/spec.md)
y [014, entrega e identidad](../specs/urbancontext/014-entrega-contexto/spec.md).
La propuesta de Fernando conserva la foto por id original del reporte, usa la
del superviviente al unir y la del reporte separado al crear la nueva operativa.
Es compatible por P5 y espera conformidad de Nacho/Javi antes de implementar el
contrato. El relleno retrospectivo se aplaza (D-UC5 abierta) para desplegar con
datos nuevos; no se borran fotos existentes. Juanjo ya tiene clave AEMET y
prepara muestras reales saneadas. ADR-0017 sigue propuesto.

| Metadato | Valor |
|---|---|
| Estado | En revisión (validado por el profesor el 1 de diciembre; faltan los ADR derivados) |
| Autoría | Juanjo · UrbanPulse |
| Fecha / última revisión | 2026-11-30 / 2026-12-02 |
| Iteración | Segunda iteración: diseño de F4; implementación en la etapa 4, después de escribir sus ADR (DD ya validado el 1 de diciembre) |
| Revisores | Fernando y Nacho (revisión técnica realizada); José revisó la integración de auditoría. Coordinación con Javi. Validación general del profesor en la sesión del 1 de diciembre (HTTP con *outbox* y un contenedor por base de datos); las preguntas específicas Q-1 a Q-8 siguen abiertas |
| Enlaces | [Issue original #214](https://github.com/josejavigb/urbanpulse-/issues/214) · [PR original #219](https://github.com/josejavigb/urbanpulse-/pull/219) · [Actualización #266](https://github.com/josejavigb/urbanpulse-/issues/266) · [DD-001](DD-001-arquitectura-segunda-iteracion.md) · [DD-004](DD-004-incidencias-normalizadas.md) · [DD-007](DD-007-observabilidad-sli-slo.md) · [Reparto](../reparto.md) · [Pautas](README.md) · [Plantilla](plantilla.md) · [C4 vigente](../architecture/workspace.dsl) · [OpenAPI vigente](../api/openapi.json) |

**Cómo leerlo:** **[Hecho]** identifica evidencia del repositorio o de una fuente oficial; **[Propuesta]** es diseño por revisar; las decisiones pendientes están en §11. Actualización para la entrega provisional del 30 de noviembre. El profesor validó el planteamiento general en la sesión del 1 de diciembre: HTTP con *outbox* y un contenedor por base de datos (Q-9, resuelta en §12). Eso no significa que la arquitectura esté implementada. Las preguntas específicas Q-1 a Q-8 siguen abiertas, y este documento sigue **En revisión** hasta tener sus ADR.

### Glosario

| Término | Significado en este diseño |
|---|---|
| Foto o snapshot | Copia del contexto calculado para una incidencia, conservada en el monolito; no cambia al refrescar una fuente |
| Recibo | Registro durable del servicio que vincula un eventId con la respuesta ya calculada, para devolverla al repetir la entrega |
| Huella | Resumen del contenido normalizado que detecta si se reutiliza un eventId con datos distintos; no sustituye a la clave de idempotencia |
| Proyección de distritos | Copia local mínima de id/nombre/versión para consultar opciones sin depender del servicio; no contiene el catálogo geográfico completo |
| Sobre de eventos | Formato común de DD-001 que acompaña los datos con identidad, tipo, versión e instante |

## 1. Resumen ejecutivo

[Propuesta] Extraer la importación y el cálculo de contexto a un servicio Spring Boot con base de datos propia, conservando la fotografía y la selección del activo en el monolito.
El servicio incorpora observaciones de AEMET y reutiliza los catálogos municipales y la lógica geográfica contrastados.
La incidencia se guarda antes de solicitar el contexto: un envío HTTP desde el registro durable permite reintentar sin bloquear el alta.
Las fuentes se refrescan en segundo plano; el cálculo no descarga datos del Ayuntamiento ni de AEMET por incidencia.
La razón principal es separar la gestión de fuentes manteniendo RF26; el mayor riesgo es perder coherencia temporal o compatibilidad al introducir UUID, meteorología y datos existentes.

## 2. Contexto y problema

**Situación actual verificable [Hecho]**

- `urbancontext` comparte proceso y PostgreSQL con el monolito. [UrbanCatalogImporter](../../src/main/java/com/urbanpulse/backend/urbancontext/importing/UrbanCatalogImporter.java) programa un refresco cada 86 400 000 ms, desactivado por defecto; [CatalogWriter](../../src/main/java/com/urbanpulse/backend/urbancontext/importing/CatalogWriter.java) da 48 h de vigencia local y sustituye cada fuente en una transacción.
- Las tablas son `urban_areas`, `urban_assets`, `urban_source_states`, `urban_contexts` y `external_observations`. Se crearon en [catálogos](../../src/main/resources/db/migration/V202610271600__urbancontext_create_catalogs.sql) y [contextos](../../src/main/resources/db/migration/V202610271610__urbancontext_create_contexts.sql).
- [IncidentCreated](../../src/main/java/com/urbanpulse/backend/incidents/IncidentCreated.java) lleva un Long, coordenadas y fecha; aún no lleva UUID ni eventId. [IncidentUrbanContextListener](../../src/main/java/com/urbanpulse/backend/urbancontext/events/IncidentUrbanContextListener.java) consume después del commit y [UrbanContextService](../../src/main/java/com/urbanpulse/backend/urbancontext/UrbanContextService.java) guarda una foto idempotente por id local.
- El registro JDBC de Modulith recupera publicaciones incompletas al arrancar. No hay reenvío periódico configurado: no se atribuye esa garantía a la versión actual.
- [ContextResolver](../../src/main/java/com/urbanpulse/backend/urbancontext/domain/ContextResolver.java) usa polígonos, distancia compartida y radio configurable de 100 m; limita los activos a 20. La selección explícita, el bloqueo optimista y su auditoría están en el monolito.
- El [controlador](../../src/main/java/com/urbanpulse/backend/urbancontext/web/UrbanContextController.java) ofrece consulta y selección por Long en las rutas actuales. La fachada de operador exige `OPERATOR`; este DD no amplía permisos.
- La importación real municipal fue confirmada por Nacho en [#170](https://github.com/josejavigb/urbanpulse-/pull/170#pullrequestreview-5794345702): 419 barrios, 11 distritos y paradas EMT, sin recuento de paradas publicado. Los [formatos, TLS FNMT y límites](../specs/urbancontext/fuentes-municipales.md) están documentados. EMT es JSON de líneas/paradas, no GeoJSON aunque su extensión lo parezca.
- [D-UC4](../specs/urbancontext/deuda-tecnica.md): observedAt municipal desconocido, distinto de ingestedAt. D-UC5: sin enriquecimiento retroactivo automático. No hay integración de AEMET.
- [ADR-0015](../architecture/adrs/0015-permitir-que-search-consulte-el-contexto-urbano.md) permite listar distritos y filtrar solo lotes acotados de candidatos; no permite consultar repositorios ajenos.

**Problema y motivación.** F4 pide un proceso y una base propios, AEMET y refresco periódico. Extraer tablas sin preservar la foto rompería el detalle y el filtro por distrito durante una caída. Además, la observación meteorológica debe corresponder al instante del reporte, no al de un reintento posterior. Este DD resuelve esas fronteras antes de escribir código.

## 3. Objetivos, no objetivos y alcance

**Objetivos**
- O1. Importar barrios, distritos y paradas EMT, justificando su uso, con trazabilidad y último dato válido.
- O2. Incorporar meteorología observada de AEMET, con estación, distancia, instante, unidades y calidad explícitos.
- O3. Calcular contexto sin bloquear el alta y mantener detalle/filtros con el servicio caído.
- O4. Conservar fotografías, activos seleccionados y datos existentes; resolver D-UC4/D-UC5 sin inventar historia.
- O5. Hacer verificables reintentos, idempotencia, refresco y degradación.

**No objetivos**
- N1. Predicciones o modelos RF20/RF25, geocodificadores externos, causalidad meteorológica o avisos automáticos por el tiempo. La dirección normalizada **desde el callejero municipal** (RF04, #335) sí pertenece a F4 para la entrega final: [spec propuesta](../specs/urbancontext/011-direccion-normalizada/spec.md), pendiente de validar la capa y acordar contrato/precisión; no implica una implementación ya autorizada.
- N2. Rediseñar RF08, el panel, reportes normalizados, auditoría o identidad: DD-006, DD-004, DD-003 y DD-001 son sus dueños.
- N3. Introducir broker, PostGIS, caché distribuida o un kit propio de métricas/k6.
- N4. Implementar el servicio, migraciones, ADR o despliegue AWS en esta PR documental.

**Dentro del alcance:** titularidad de catálogos/observaciones, resolución de contexto, contratos propuestos, consistencia temporal, migración, resiliencia y verificaciones.
**Fuera del alcance:** cambios ejecutables de otros módulos y aceptación de los contratos transversales del DD-001.

## 4. Requisitos y drivers arquitectónicos

Los ID F4/R1/R2/R3 remiten al reparto; RF21–RF24/RF26, a [docs/rf.md](../rf.md). Los RQ de esta tabla son locales al DD.

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| F4, RF23 | Funcional | Servicio y base propios; datos urbanos y AEMET | Arranque con credenciales propias y pruebas de importación por fuente; sin lecturas de la BD del monolito | Alta |
| RF21, RF22 | Funcional | Territorio y activos cercanos | Casos de bordes, huecos, MultiPolygon y distancias con resultados conocidos; solo candidatos dentro del radio | Alta |
| RF24 | Funcional | Operador consulta y selecciona contexto | Conserva rutas, selección y control de acceso; servicio detenido no impide leer una foto ya guardada | Alta |
| RF26, RQ-01 | Calidad: disponibilidad | Servicio/fuentes caídos al crear N incidencias | Las N altas válidas devuelven 201; cero llamadas al servicio externo en la transacción del alta; pruebas con fallo inyectado | Alta |
| R2, RQ-02 | Calidad: consistencia | Repetición, respuesta perdida y fallo de commit local | Un resultado estable por eventId; una foto inicial; contenido distinto con la misma clave produce conflicto, sin sobrescritura | Alta |
| RQ-03 | Calidad: frescura | Fuente disponible y planificador activo | Siguiente comprobación dentro de intervalo + presupuesto total de ciclo configurados. No acredita frescura del proveedor; fixture reproducible en §10 y parámetros reales pendientes Q-4/Q-8 | Alta |
| RQ-04 | Calidad: recuperación | Vuelve el servicio con pendientes | Cero pérdidas y fotos iniciales sin duplicar; recuperación dentro del presupuesto del ensayo controlado de §10. SLO operativo con cola/carga pendiente DD-007 | Alta |
| R1, RC-01 | Restricción | Lecturas masivas y seguridad | Cursor 1–100, sin colecciones ilimitadas; API key en entorno, acceso interno autenticado y prueba de contrato por servicio | Alta |
| RC-02 | Restricción | Datos existentes y solución sencilla | Conserva snapshots e ids/URL; nuevas migraciones tras aprobación, sin editar las integradas ni añadir tecnología sin ADR | Alta |

No se afirma un p95 real ni un SLO definitivo. Los tiempos de espera, periodicidades y retención propuestos deben validarse con el equipo y DD-007.

## 5. Arquitectura actual y dependencias

- **C4 vigente:** [workspace.dsl](../architecture/workspace.dsl), monolito modular y BD compartida. Meteorología sigue como Futuro; este documento no modifica ese modelo.
- **Flujo actual:** alta → evento local durable → resolución local sobre catálogos → snapshot/observaciones → detalle y filtro por distrito.
- **Dependencias de diseño:** [DD-001](DD-001-arquitectura-segunda-iteracion.md), UUID [#196](https://github.com/josejavigb/urbanpulse-/issues/196), reportes normalizados [DD-004](DD-004-incidencias-normalizadas.md), panel [DD-006](DD-006-panel-operacion.md) y observabilidad [DD-007](DD-007-observabilidad-sli-slo.md). Los documentos están en develop; las implementaciones y acuerdos pendientes no se dan por disponibles.
- **Vigentes:** ADR [0003](../architecture/adrs/0003-monolito-modular-por-dominio.md), [0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md), [0005](../architecture/adrs/0005-postgresql-con-migraciones-flyway.md), [0006](../architecture/adrs/0006-calculo-geoespacial-en-la-aplicacion.md), [0008](../architecture/adrs/0008-convenciones-api-rest-y-contrato-openapi.md) y [0015](../architecture/adrs/0015-permitir-que-search-consulte-el-contexto-urbano.md). Las propuestas no los sustituyen todavía.

## 6. Alternativas consideradas

| Decisión | Alternativa A | Alternativa B | Elección propuesta y evidencia |
|---|---|---|---|
| Extraer o reescribir | Extraer importadores y lógica probada, separando contratos/repositorios | Reescribir todo el servicio | A: conserva parsers, TLS y regresiones contrastadas; hay que eliminar dependencias a eventos/entidades internas. B aumenta riesgo sin medición que lo justifique |
| Momento de cálculo | Tras el alta mediante entrega durable y foto local | Bajo demanda al abrir el detalle | A: cumple RF26 y conserva consultas durante caídas; B vincula disponibilidad/latencia del detalle al servicio |
| Meteorología | Observación de estación elegible más cercana | Predicción por municipio | A: contexto observado del reporte. B representa futuro previsto, no qué se observó entonces; no se mezclan conceptos. La [API oficial](https://opendata.aemet.es/dist/) ofrece ambos productos |
| Catálogos | Mantener versiones en PostgreSQL propio y sustituir por fuente atómicamente | Descargar por cada resolución o lectura | A: desacopla cuota/disponibilidad de las fuentes del tráfico de incidencias. B multiplica peticiones y rompe la reproducibilidad |
| Datos de distrito para filtros | Proyección local mínima de opciones, sincronizada fuera de petición | Frontend consulta directamente el catálogo del servicio | A como preferida: mantiene la fachada actual disponible; B reduce duplicación pero añade una dependencia visible. Es un ajuste explícito a la tabla de titularidad de DD-001, pendiente Q-2 |
| Geometría compartida | Extraer el código geográfico actual a un módulo Java mínimo reutilizable | Copiar la implementación en monolito/servicio | A como preferida: un único origen para RF16 y contexto. B es más rápida pero permite divergencia. A requiere acordar empaquetado con Nacho; no es una librería general de contratos, Q-3 |

**Criterios de comparación:** disponibilidad del alta/detalle, coste de migración, coherencia temporal, reutilización contrastada, privacidad y plazo. Mantener todo dentro del monolito no cumple F4; se conserva solo como reversión temporal, no como arquitectura final.

## 7. Diseño propuesto

Todo este apartado es **[Propuesta]**, condicionado a DD-001. La validación general del profesor (1 de diciembre) no cierra las preguntas Q-1 a Q-8, que decide el equipo.

### 7.1. Visión y diagramas C4

L1 incorpora AEMET como fuente, sin nuevos roles de producto. L2 separa `services/external-data/` y su BD; L3 conserva en `urbancontext` del monolito un adaptador y la foto, no el importador. El dibujo es propuesta, no C4 ya implantado.

```mermaid
flowchart LR
    U[Operador] --> M[Monolito: detalle, seleccion y filtros]
    M --- S[(BD monolito: snapshots y proyeccion de distritos)]
    O[Registro durable del monolito] -->|HTTP tras commit, UUID y eventId| E[Servicio de datos externos]
    E --- D[(BD external_data)]
    E -->|refresco programado| A[Datos Abiertos Malaga]
    E -->|refresco programado| W[AEMET]
    E -->|resultado estable| O
    O -->|guardar foto antes de completar publicacion| S
```

El frontend sigue leyendo el contexto del monolito. No se añade una llamada obligatoria al servicio desde el detalle. Una lectura pública de capas distinta requeriría contrato con DD-006, paginación y autorización; no se abre por anticipado.

### 7.2. Interfaces y contratos

**Salida del monolito.** El listener posterior al commit transforma el evento de P2 al sobre de DD-001; no serializa una entidad ni envía el Long de la incidencia. eventId se genera una vez y se persiste con la publicación, nunca un UUID nuevo en cada intento. El campo actual IncidentCreated carece de esa identidad: su ampliación corresponde a Fernando/Nacho y no se da por integrada.

Ejemplo **sintético** de la propuesta; no es evento real ni OpenAPI generado:

```json
{
  "eventId": "bdbb8c3a-2844-4a02-8ad2-487dca7ddc88",
  "type": "INCIDENT_CREATED",
  "version": 1,
  "occurredAt": "2026-11-25T08:00:00Z",
  "incidentUuid": "b24e602a-9169-45d1-8556-6bc44b2ac234",
  "actor": { "id": 42, "role": "CITIZEN" },
  "data": {
    "latitude": 36.7213,
    "longitude": -4.4214,
    "reportedAt": "2026-11-25T08:00:00Z"
  }
}
```

El servicio no necesita conservar actor, título, fotos ni comentarios. reportedAt es el instante original del reporte; occurredAt no se sustituye por la hora de entrega. Para backfill, actor puede ser nulo y se conserva el instante histórico. Tipo/versionado de ese trabajo y la unidad reporte/incidencia quedan en Q-1/Q-5.

| Propuesta de interfaz | Consumidor / resultado | Reglas |
|---|---|---|
| POST /internal/v1/context-resolutions | Monolito, desde el registro durable; 200 con resultado calculado o repetido | Idempotencia transaccional por eventId y huella de entrada; solo BD local, sin descargar fuentes |
| GET /internal/v1/districts?pageSize=…&pageToken=… | Sincronizador del monolito, fuera de petición; CursorPage | 1–100; orden y desempate estables por id externo; versión de catálogo. No devuelve todos los ids de incidencias de un distrito |

No se añaden endpoints públicos nuevos en esta propuesta. Cada servicio tendrá OpenAPI y test de contrato propios al implementar. El snapshot de API actual no se edita a mano para representar una propuesta.

**Respuesta de resolución:** incidentUuid, contextSchemaVersion, location, reportedAt, enrichedAt, calidad global y por fuente; barrios/distritos y hasta 20 candidatos con fuente/id/distancia/radio como hoy. Añade weather opcional con estación, coordenadas y distancia, instante/intervalo observado, valores/unidades disponibles y motivo de ausencia. Las fechas de fuente distinguen observedAt, ingestedAt, lastCheckedAt y expiresAt; incluyen identificador/versión de origen. Una observación no presente nunca se transforma en cero.

**Consistencia y duplicados.** El receptor guarda en la misma transacción eventId, huella canónica de type/version/incidentUuid/data y respuesta serializada. Mismo id + mismo contenido devuelve la misma respuesta aunque las fuentes hayan cambiado, sin recalcular ni insertar otro recibo: cumple el descarte por eventId de DD-001. La huella no es una segunda identidad; detecta la reutilización incorrecta de una clave con contenido distinto (409). X-Request-ID se propaga para logs, pero no participa en la huella porque puede cambiar en el reenvío. El monolito guarda una sola foto inicial por incidencia mediante unicidad e inserción si no existe, incluso ante dos eventId distintos; no sobrescribe foto ni selección. Si falla su commit o se pierde la respuesta, el reenvío recibe el mismo resultado. No se promete entrega exactamente una vez. La futura unidad reporte/incidencia sigue pendiente Q-1; no se fija una foto por evento.

La cabecera común Idempotency-Key de DD-001 cubre operaciones repetibles iniciadas por usuario; este POST interno usa la identidad persistida del sobre, eventId, sin generar otra clave. Si el contrato común exigiese también la cabecera para este envío, debe transportar ese mismo valor y validarse su igualdad, nunca identidades independientes. INCIDENT_CREATED es un código nuevo propuesto para contexto, no una acción de auditoría existente; no necesita actor.name.

ProblemDetail mantiene code/requestId y X-Request-ID. Propuestas: 400 sintaxis, 401/403 servicio no autorizado, 409 clave conflictiva, 422 entrada/versión no soportada y 503 dependencia local no lista. Tipos desconocidos se ignoran según DD-001, sin generar snapshots; las versiones desconocidas de un tipo conocido requieren intervención, no éxito ficticio. Según DD-001 actualizado, los 4xx permanentes se guardan idempotentemente en la tabla de eventos fallidos del monolito antes de completar la publicación. Si el guardado falla, sigue pendiente; si se repite entre guardado y finalización, no duplica el fallo. El log solo contiene eventId, type y código de error, sin payload, coordenadas ni datos personales. 408/429 son transitorios; 401/403 de credencial son errores de configuración con publicación pendiente y alerta, no eventos inválidos.

**Compatibilidad.** Se mantienen las rutas por Long del contexto, lectura solo OPERATOR, selección explícita, auditoría y bloqueo optimista. La selección se valida contra candidatos de la foto y permanece local. El DTO evoluciona de forma aditiva y versionada, con lector de snapshots antiguos y pruebas de JSON; weather ausente en una foto antigua significa no registrado, no un fallo actual de AEMET.

**Contexto pendiente [Hecho y continuidad propuesta].** Hoy GET /api/v1/incidents/{id}/urban-context sin foto devuelve 404 ProblemDetail con code URBAN_CONTEXT_NOT_FOUND, no 202 ni una foto vacía. El frontend reconoce ese código como ausencia de contexto y permite actualizar. Se conserva ese contrato: el operador puede consultar los datos de la incidencia mientras el bloque de contexto indica que todavía no está disponible y ofrece reintento manual, sin afirmar que falló el alta. Una foto ya guardada sigue devolviendo 200 aunque el servicio esté caído. El 404 no acredita por sí solo una publicación pendiente: también puede ser una incidencia histórica sin enriquecimiento; no se inventa progreso ni plazo de recuperación. Cualquier indicador más preciso exigiría otro contrato coordinado.

### 7.3. Modelo y gestión de datos

| Dato actual / nuevo | Titular propuesto | Transición |
|---|---|---|
| urban_areas, urban_assets, urban_source_states | Servicio externo | Reimportar desde fuentes oficiales y contrastar; no copiar credenciales ni leer tablas de otra BD |
| urban_contexts y selección/versionado | Monolito | Conservar todas las fotos y selección. Añadir correspondencia al UUID mediante API/migración de P2 acordada; no borrar/recalcular en bloque |
| external_observations actual, con FK local al contexto | Metadatos de la foto en el monolito; observaciones canónicas en el servicio | Conciliar con snapshot_json antes de retirar cualquier tabla. No trasladar la FK a otra BD |
| Versiones de catálogo y estaciones/observaciones AEMET | BD del servicio | Datos normalizados, checksum, fuente/unidades/intervalos y estado de importación |
| Recibos de resolución | BD del servicio | eventId único, huella y respuesta estable; sin FK a la BD del monolito |
| Opciones de distrito | Fuente canónica en el servicio; proyección mínima local propuesta | Solo id/nombre/versión de catálogo, sin geometrías, sincronizada en segundo plano; Q-2 |

**Fuentes elegidas.** Barrios y distritos permiten RF21/filtro territorial; paradas EMT permiten candidatos verificables de RF22, no afirmar que son la causa de una incidencia. Mantener identificación por fuente/id externo y atribución; licencias y formatos concretos en [fuentes municipales](../specs/urbancontext/fuentes-municipales.md). No añadir datos abiertos solo por estar disponibles.

**AEMET [Hecho documental].** [OpenData](https://www.aemet.es/es/datos_abiertos/AEMET_OpenData) permite acceso REST programado. La [API oficial](https://opendata.aemet.es/dist/) ofrece observación convencional por estación. Sus [FAQ](https://opendata.aemet.es/centrodedescargas/faqs) describen metadatos de variables/unidades y limitación de solicitudes; no se fija aquí una cuota numérica no contrastada con la cuenta.

**AEMET [Propuesta].** Usar un conjunto pequeño y configurable de estaciones verificadas de Málaga y entorno, y observación convencional por estación. Obtener el sobre y después el recurso de datos/metadatos indicado por el proveedor; validar HTTPS/dominio permitido también en ese segundo paso. No aceptar una URL externa aportada por el usuario ni enviar la API key a un host arbitrario.

Seleccionar, entre estaciones con dato válido para reportedAt, la más cercana por la geometría compartida; guardar distancia e identidad. Usar el último observado **no posterior** al reporte, dentro de la tolerancia acordada. Un agregado con intervalo final posterior no se presenta como observación anterior. No fijar ahora un código de estación ni inventar el mapeo de campos: requieren muestra autenticada y sus metadatos. Propuesta de valores: temperatura y precipitación, solo si constan unidad, período y validez. Humedad/viento se incorporan solo si el mismo producto los ofrece y su semántica está validada.

| Parámetro | Situación / propuesta inicial | Validación |
|---|---|---|
| Refresco municipal y vigencia local | Hoy 24 h / 48 h; conservar como partida configurable | Reloj controlado, catálogo válido y fallo posterior |
| Refresco meteorológico | Propuesta 30 min por conjunto de estaciones, no por incidencia | Presupuesto de solicitudes, cuota real y prueba del planificador |
| Edad máxima y distancia de observación | Límites configurables que concretará la spec con muestras verificadas; no garantizan exactitud meteorológica | Contrastar cobertura, retraso y representatividad con AEMET y el equipo |
| Retención de observaciones meteorológicas | La spec fijará su plazo; la foto conserva los valores usados | Ensayo de purga sin alterar fotos/recibos ni consultas reproducibles |
| Recibos de idempotencia | Sin purga automática hasta acordar horizonte de reenvío/retención | Q-6; no borrar claves mientras puedan repetirse eventos |

Los números propuestos no son límites del proveedor ni SLO aceptados. El presupuesto cuenta la petición del sobre, la del dato, metadatos cuando corresponda y reintentos: depende del número de estaciones y frecuencia, no del número de incidencias. Ante 429 se respeta Retry-After si existe y se pospone el ciclo sin bucle agresivo.

**Justificación y validación de cadencias.** Los 30 min meteorológicos son una hipótesis de sondeo, no una frecuencia real de observación ya comprobada. Se debe obtener la periodicidad de generación/publicación y el retraso del producto convencional elegido mediante documentación/metadatos y una muestra de varias actualizaciones; no confundir intervalo de precipitación con publicación. Solo se conservarán 30 min si esa evidencia y la cuota lo justifican; de lo contrario se ajustará Q-4 antes de implementar. Para barrios/distritos, relativamente estables, y EMT, susceptible de cambios operativos, 24 h conserva el comportamiento existente, pero no se afirma que ninguno publique diariamente. Registrar por separado frecuencia oficial cuando exista, checksum y fechas de cambios observados por conjunto; revisar sus intervalos individualmente si EMT exige más frescura. Hasta contrastarlo, son valores piloto configurables, no compromisos con el proveedor.

**Caída prolongada, incluso superior a un ciclo de refresco.** Reiniciar no renueva expiresAt ni ingestedAt ni modifica la calidad histórica de las fotos. Se evalúa la edad de la copia según la política de cada fuente: una copia caducada nunca se presenta como recién validada; puede conservarse explícitamente degradada. Sin copia utilizable, la resolución queda pendiente con 503 hasta importar. La meteorología tiene su propia elegibilidad temporal respecto a reportedAt: si no hay observación válida, se registra ausencia, sin aplicar el tiempo actual. Al recuperar se programa refresco acotado por fuente, sin esperar otro ciclo completo ni descargar por cada pendiente. Los intervalos y casos concretos de caducidad se fijarán en la spec; el punto de partida municipal actual es 24 h/48 h.

**Temporalidad y calidad.** En municipal, observedAt sigue nulo si no hay fecha oficial fiable: D-UC4 no se cierra poniendo la hora de descarga. expiresAt indica vigencia de la copia local, no la fecha de modificación real del Ayuntamiento. Para AEMET se valida zona horaria y período según metadatos antes de normalizar a UTC. La calidad se conserva por fuente y se agrega sin ocultar ausencias; una falta meteorológica no elimina territorio/activos útiles. La foto refleja calidad al calcularse, no cambia por un refresco o caída posterior.

**Sin observación histórica elegible:** weather ausente con código de causa. No adjuntar el tiempo actual a una incidencia antigua. Sin primer catálogo municipal utilizable, la resolución devuelve 503 y queda pendiente; con catálogo y una fuente fallida, puede producir una foto degradada válida. Una foto degradada ya completada no se sobrescribe automáticamente al volver la fuente: la necesidad de una revisión posterior queda en Q-7.

**D-UC5 / backfill.** P2 facilita lotes paginados por su API pública, con UUID, localización e instante original; el monolito publica solicitudes durables para las que aún no tienen contexto. Se omiten fotos ya existentes y se conservan seleccionados/auditoría. Se marca origen retrospectivo y versión real del catálogo usado; no se afirma que el límite territorial actual fuera el de la fecha histórica. AEMET sin archivo elegible se deja no registrada. Sin acceso de urbancontext a repositorios de incidents.

**Ejemplo de unión para revisar Q-1 con DD-004 [Propuesta, no contrato aprobado].** Los identificadores siguientes son etiquetas de un caso sintético, no datos municipales ni observaciones AEMET descargadas. Ana y Luis describen el mismo problema desde puntos y horas distintos:

F-A y F-B son las fotografías de contexto originales de I-A e I-B, respectivamente: incluyen punto, instante, procedencia y selección de observaciones. No son fotografías adjuntas por el ciudadano.

| Antes de unir | Punto WGS84 e instante original (UTC) | Contexto que se conserva |
|---|---|---|
| Reporte R-A → incidencia I-A, UUID U-A | 36.7213, -4.4214; 2026-11-30T09:00:00Z | Foto F-A, con territorio/activos y observación O-A elegible para ese punto e instante, o ausencia explícita |
| Reporte R-B → incidencia I-B, UUID U-B | 36.7216, -4.4210; 2026-11-30T09:30:00Z | Foto F-B, con sus propios datos y observación O-B elegible, o ausencia explícita; no se presupone que O-A y O-B coincidan |

El operador une I-B en I-A. Según DD-004, ambos reportes siguen existiendo y apuntan a la superviviente U-A; la relación con U-B queda trazable. **Se propone** mantener F-A asociada al origen R-A y F-B al origen R-B, incluyendo coordenadas, fechas, procedencia y cualquier selección válida. Cambiar el vínculo operativo no convierte F-B en F-A ni sustituye O-B por el tiempo actual.

Para el **detalle común operativo**, se propone devolver la referencia a F-A de la superviviente e identificar su origen R-A: es contexto de ese reporte, no una observación agregada de todos. La referencia a F-B queda conservada y solo se consulta mediante un recurso autorizado de su reporte. El detalle de un reporte sigue identificando su contexto de origen y el UUID operativo vigente; unir no amplía quién puede leerlo. No se añaden aquí roles, campos JSON ni rutas definitivas.

**Pendiente de acuerdo con Fernando/Nacho/Javi:** confirmar esa referencia del detalle común y la clave lógica/versionado que relacionará foto, reporte y UUID operativo. Hasta resolver Q-1 no se fija el contrato del evento normalizado ni la migración. La regla actual de una foto por incidencia describe el modelo previo a DD-004; no autoriza deduplicar los contextos de R-A y R-B solo por compartir U-A. Ensayo propuesto: migrar, unir y repetir el evento; F-A y F-B permanecen íntegros, el detalle común referencia siempre el origen declarado y ninguna selección ni permiso cambia por la repetición.

### Reportes, dirección e identidad histórica

[ADR-0029](../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md), integrado mediante #352, conserva el estado `proposed`: falta completar su aceptación formal. Distingue el id local inmutable del reporte del UUID operativo; no introduce un UUID de reporte ni exporta su entidad.

- La dirección corresponde al **punto y fecha originales del reporte**. ADR-0030 escribirá por `reportId` mediante la API pública de incidents; no traducirá primero el reporte a la superviviente. La dirección de referencia operativa conserva su origen explícito.
- `idOf(uuid absorbida)` identifica la operativa vigente, no el origen de F-A/F-B. El relleno debe conservar ambas fotografías y selecciones mediante un contrato público de identidad original; no deduplicarlas por el alias ni reconstruirlas leyendo tablas de P2.
- El contexto sigue siendo **operativo**. El ciudadano conserva los datos y evidencias de su reporte y los aportes comunes del personal, sin acceso a los de otros ciudadanos. El contexto completo mantiene el permiso OPERATOR; no se presenta como observación del punto de un reporte distinto.
- Siguen pendientes la referencia común al unir, el contexto al separar, los recibos y los eventos, incluidos los desordenados. No se presupone recalcular, copiar ni emitir un nuevo `IncidentCreated`.

La dirección se concreta en [RF04](../specs/urbancontext/011-direccion-normalizada/spec.md). Su fuente municipal sigue sin validar (Q-1 de RF04). ADR-0030 requiere esa evidencia y la aceptación formal de ADR-0029; los demás contratos de F4 y ADR-0017 continúan pendientes.

### 7.4. Fallos, concurrencia y resiliencia

```mermaid
sequenceDiagram
    participant C as Ciudadano
    participant M as Monolito
    participant R as Registro durable
    participant E as Datos externos
    C->>M: Alta
    M->>R: Publicacion persistida con el alta
    M-->>C: 201
    R->>E: Resolver con eventId estable
    alt Servicio caido o sin primer catalogo
        E--xR: Error transitorio / timeout
        Note over R: Pendiente y reenvio segun DD-001
    else Resultado calculable
        E->>E: Confirmar recibo y respuesta
        E-->>R: 200, foto estable
        R->>M: Guardar foto
        Note over M,R: Solo completar publicacion si se confirma guardado
    end
```

| Fallo | Comportamiento propuesto | Resultado visible / recuperación |
|---|---|---|
| Servicio o su BD caídos | No invocar desde el alta; mantener publicación pendiente | 201 válido, contexto pendiente; fotos anteriores disponibles; reenvío tras recuperación |
| Ayuntamiento/AEMET lentos, 5xx o 429 | Refresco acotado en segundo plano; último dato válido y error por fuente | Nuevas fotos degradadas con fecha; sin copia inicial, ausencia explícita. No afecta al alta |
| API key inválida/ausente | Error de configuración/credencial, sin reintento intensivo | Meteorología no disponible y alerta; resto útil. No se da por validado F4 sin comprobar la configuración real |
| Datos incompatibles, vacíos o parcial inválido | Rechazar publicación de esa versión; conservar la anterior | Nada de catálogo parcial ni valores cero ficticios |
| Respuesta perdida o commit local fallido | Repetir misma clave; recuperar respuesta del recibo | Sin nuevas fotos iniciales ni resultados distintos por reintento |
| Dos procesos refrescan o resuelven a la vez | Unicidad transaccional y publicación de versión completa; coordinación por fuente si hay réplicas | Una versión activa, sin retroceder a una descarga antigua ni duplicar recibos |

La versión revisada de DD-001 propone para HTTP entre servicios 2 s/5 s por intento, hasta tres intentos y un deadline total de 15 s que puede cortar antes de agotarlos. Se hereda como propuesta común, pendiente de ADR y medición; no se aplica automáticamente a ciclos de proveedores. El cliente municipal actual tiene **3 s/5 s fijos**; reducir su conexión requiere prueba contra el Ayuntamiento. AEMET puede exigir dos descargas: su presupuesto de ciclo y backoff se concretarán en spec y Q-8, sin mantener transacciones de BD durante red o espera.

Reintentos limitados solo para errores transitorios e idempotentes; validación, credenciales y conflicto no se reintentan ciegamente. El reenvío periódico del registro depende de la prueba H-1 de DD-001, no existe hoy. Si hay error permanente, conservar evidencia para intervención/reprocesado sin descartar el evento. Sin broker. Los reintentos, el *Circuit Breaker* hacia el Ayuntamiento y la AEMET, usan Resilience4j, la librería común que adopta el DD-001 (7.4). Un *Rate Limiter* hacia la AEMET solo se añade si su cuota real lo exige (Q-4), y entonces su límite se fija aquí.

### 7.5. Seguridad

- API interna no publicada al navegador; red privada **y** credencial de servicio configurada por entorno, según DD-001. No basta con que la ruta empiece por internal.
- El servicio no emite tokens. La propuesta RS256 de DD-001 afecta a endpoints de usuario si se autorizan en otro DD; no se añade aquí una interfaz pública ni autenticación propia.
- AEMET_API_KEY y claves de servicio/BD solo en entorno; evitar key en logs, query strings registradas, trazas o fixtures. Cabecera api_key donde el proveedor la admita, sin propagarla a otras URLs.
- Allowlist de fuentes/estaciones y destinos HTTPS; tamaño máximo heredado de 16 MiB como partida a validar, límites de parseo y plazo total. Sin seguir redirecciones arbitrarias.
- Conservar el bundle FNMT para el cliente municipal, no cambiar el truststore global ni aceptar cualquier certificado. AEMET valida su cadena normal; el bundle municipal no se le aplica por defecto.
- UUID + coordenada + fecha son vinculables a una persona: no tratarlos como anónimos por ser UUID. Minimizar persistencia/logs, sin reportante, textos ni fotografías; restringir exportación y resolver retención/supresión con el equipo antes de producción.
- El actor del sobre común no se necesita para resolver ni se conserva en observaciones. La selección de activo sigue autorizada y auditada en el monolito.

### 7.6. Operación y despliegue

Según DD-001: proyecto independiente en services/external-data, Java 17/Spring Boot 4/PostgreSQL 16, migraciones propias y Dockerfile propio. La base de datos `external_data` va en su propio contenedor PostgreSQL (`external-data-db`), con usuario y Flyway propios (Q-9, resuelta en §12). Nadie comparte tablas ni credenciales.

Inicialmente una réplica; el synchronized actual no coordina varios procesos. Antes de escalar se requiere coordinación por fuente y prueba de concurrencia. El refresco guarda la versión nueva solo tras validación completa; readiness comprueba servicio/BD/configuración, sin hacer depender la vida del proceso de la disponibilidad de AEMET.

DD-007 define Actuator, métricas y logs estructurados protegidos. Este servicio aportará estado/edad por fuente, intentos/fallos/429, duración del refresco, solicitudes y conflictos de resolución; el monolito, pendientes/antigüedad de publicaciones. No usar UUID/coordenadas como etiquetas de métricas de alta cardinalidad. Nombres, unidades y SLO se acuerdan con Nacho.

AWS se decide al final: variables de entorno, salidas HTTPS autorizadas, almacenamiento y backup de la BD. No se afirma coste gratuito ni recursos suficientes sin comprobar la cuenta y el volumen. Sin coste de broker; sí coste de proceso, BD, red y conservación de recibos.

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Extraer catálogo/cálculo; foto y selección locales | Disponibilidad y reutilización probada | Dos modelos de datos y migración | Sí: servicio/BD propia, derivado de DD-001 y este DD; revisar parcialmente ADR-0003 |
| HTTP desde registro durable con recibo idempotente | Recuperación sin bloquear alta | Entrega al menos una vez y crecimiento de recibos | Sí: comunicación/resiliencia común, ampliación de ADR-0004 |
| Observaciones AEMET, no predicción | Contexto temporal explícito | Cobertura/edad limitada y clave/cuota | [ADR-0017](../architecture/adrs/0017-incorporar-observaciones-aemet-al-contexto.md), proposed; parámetros y retención pendientes de Q-4/Q-6 |
| Versión temporal y backfill explícito | Reproducibilidad sin inventar historia | No todos los datos antiguos pueden completarse | Incluir en ADR de contexto/fuentes |
| Proyección local mínima de distritos | Conserva catálogo/filtro sin petición remota | Copia derivada y coherencia eventual | Sí: revisión parcial de ADR-0015, pendiente de Q-2 |
| Módulo geográfico mínimo con un solo origen | RF16 y servicio usan la misma geometría | Empaquetado/versionado y pruebas comunes | Sí: revisión parcial de ADR-0006, pendiente de Q-3 |

El [ADR-0017](../architecture/adrs/0017-incorporar-observaciones-aemet-al-contexto.md) desarrolla como **propuesta** la elección de observaciones AEMET; no está aceptado ni implementado. Los demás ADR siguen previstos: se crean ahora, tras la validación del 1 de diciembre, y se coordinan en #233. Los enlaces son bidireccionales; no se modifica ningún ADR vigente ni se resuelven por anticipado las preguntas abiertas de este DD.

## 9. Plan de implementación y migración

1. **Validar primero.** Resolver Q-1 a Q-8 con DD-001/DD-004/DD-006 (Q-9 ya está resuelta). Escribir sus ADR; con ellos, el DD pasa a Aceptado; convertir cada entrega siguiente en spec/plan con archivos, dueño y tests.
2. **Base transversal (Nacho/Fernando).** UUID y sobre estable, credencial interna, reenvío probado y topología. No fabricar un eventId en cada reintento ni cambiar entidades ajenas desde P5.
3. **Servicio aislado (Juanjo).** Extraer parsers/TLS y resolver, con geometría acordada, BD propia y primera importación. Integrar AEMET con fixtures oficiales saneadas y contrato; no requiere mover aún datos del monolito.
4. **Transición comparada.** Reimportar catálogos oficiales y comparar territorio/candidatos con el resolver local sobre puntos de bordes y muestra real. No copiar catálogos desde una BD ajena como contrato habitual. Conservar fotos/selecciones existentes; conciliar metadatos de external_observations y asociar UUID por el contrato de P2.
5. **Activación controlada.** Propuesta mode=local|remote del DD-001; enviar por registro durable, guardar resultado localmente y comprobar caídas/reintentos. Mantener catálogos/resolver locales durante la reversión, sin dos escritores que sobrescriban la misma foto.
6. **Retrospectiva y consumo.** Backfill paginado desde fachada de P2; proyección de distrito/consumidores según Q-2; lector de snapshots v1/v2 y contratos preservados. Ajustes de detalle con su issue, no incluidos como código aquí.
7. **Retirada posterior.** Con conciliación y pruebas aprobadas, retirar importador/tablas locales canónicas mediante migraciones nuevas. Conservar foto/selección y proyección acordada; no editar migraciones integradas.
8. **Reversión.** Antes de la retirada funciona mode=local con el mismo binario compatible. Después hace falta despliegue/restauración coordinados; no basta cambiar un flag ni restaurar una copia antigua sobre escrituras nuevas. Ensayar recuperación y reconciliación de eventos/datos antes del corte.

**Dependencias y versiones:** terminar/congelar primero la etapa 2 y medir capacidad sobre esa etiqueta; este servicio pertenece a etapa 4. Rutas existentes y ids Long se conservan; UUID entre servicios. La transición reporte/incidencia debe estar acordada antes de fijar la clave lógica de la foto. El detalle de cada migración vendrá tras aprobar el diseño, no se genera SQL ahora.

## 10. Estrategia de verificación y evaluación

Estas son pruebas **previstas**, no ejecutadas por redactar un DD. Se reutilizan [tests actuales](../../src/test/java/com/urbanpulse/backend/urbancontext/) como evidencia del comportamiento de partida, no como prueba del servicio aún inexistente.

| Requisito | Prueba/experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| F4 | Dos procesos con BDs y usuarios exclusivos | Testcontainers/Compose | Ningún acceso a tablas ajenas; imports válidos y rollback de fuente inválida | Tests y configuración revisada |
| RF21/RF22 | Bordes, huecos, MultiPolygon, empate de activos y radio | Fixtures + puntos municipales contrastados | Mismos resultados conocidos; máximo 20 candidatos | Tests de geometría/resolver |
| RF26/RQ-01 | Servicio detenido, receptor lento y fuente con timeout | API real local + proveedor simulado | N altas válidas = N respuestas 201; cero llamadas externas dentro del alta | Integración/fallo inyectado y trazas |
| RQ-02 | Duplicar evento, repetir tras respuesta perdida, fallar commit del monolito y carrera | PostgreSQL real por servicio | Una foto inicial; respuesta idéntica por eventId; conflicto sin pérdida para payload distinto | Tests transaccionales/concurrentes |
| RQ-03 | Reloj simulado: refresco, caducidad, dato futuro, estación lejana, 429 o JSON inválido; reinicio tras 25 h y 49 h | Stubs de Ayuntamiento/AEMET | Fixture I=60 s/B=10 s: siguiente comprobación ≤70 s; no renovar edades por reinicio, cero fechas/valores fabricados y última copia preservada | Tests; cadencias reales pendientes de metadatos y muestra |
| RQ-04 | Volver del fallo con 3 publicaciones; además ensayar cola bajo carga | Reenvío cada 15 s de lo que lleva más de 30 s pendiente (DD-001), receptor ≤1 s por evento y catálogo listo, sin otros trabajos | Fixture: 3 fotos, cero pérdidas y recuperación ≤50 s. Ensayo con carga informa p95/cola sin SLO aún aceptado | Reloj simulado, contadores, logs e informe DD-007 |
| RF24/ADR-0015 | Detalle, selección, distrito y opciones con servicio caído | API/UI local | Fotos previas disponibles; mismo permiso/concurrencia; sin llamada remota de la petición | Regresiones y contrato |
| D-UC4/D-UC5 | Importación sin fecha fiable y backfill histórico, repetido y con foto existente | Dataset de prueba + fachada pública P2 | observedAt nulo si desconocido; no sobrescribir ni adjuntar tiempo actual a reporte antiguo | Tests de migración/backfill |
| Q-1 / DD-004 | Migrar R-A/R-B del ejemplo de §7.3, unir y repetir el evento | Dos reportes, dos puntos/horas y fotos distintas, con selección previa | F-A/F-B intactas, referencia común con origen explícito, sin acceso ajeno ni doble foto por repetición | Caso de contrato y migración previsto; ejecutar tras acordar Q-1 |
| R1/seguridad | Cursores, límite, red/clave inválida y URL externa maliciosa | CI/stubs | Listados 1–100, errores comunes, secreto fuera de logs, destinos restringidos | OpenAPI y pruebas HTTP |
| Operación | Restaurar BD, reiniciar y volver a modo local durante transición | Compose desechable | Sin pérdida no reconciliada; selección y recibos preservados | Runbook y evidencia de ensayo |

**Aceptación externa pendiente:** consultar AEMET con clave del equipo, verificar estación/formatos/unidades/periodicidad/licencia y cuota efectivas; no se ha hecho una descarga autenticada ni se certifica cobertura por consultar la documentación. Revalidar municipal si cambia el proveedor.

**Local frente a cloud:** CI usa fixtures/stubs y no consume cuotas ni secretos reales. Solo el entorno real acredita conectividad TLS/salida, latencia/red, ruteo privado y costes AWS; se verificará después del despliegue. No trasladar cifras de CI a SLO de producción.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | El registro JDBC puede sostener reintento HTTP y reenvío periódico sin pérdida | La extracción depende de la prueba común, no basta el replay al arrancar actual | Nacho/Juanjo: prueba de concepto H-1 de DD-001 antes de implementar |
| H-2 | Hipótesis | Una estación cercana representa suficientemente el entorno del reporte | Distancia no equivale a clima exacto en ese punto | Juanjo/equipo: validar cobertura y mostrar procedencia, sin inferir causalidad |
| R-1 | Riesgo | Cuota, campos o ventanas temporales AEMET difieren de lo supuesto | Frescura y disponibilidad meteorológica | Validación autenticada, límites configurables y fixtures con metadatos; Juanjo |
| R-2 | Riesgo | Conservar recibos/ubicaciones sin política de borrado | Coste y privacidad | Resolver horizonte de reenvío y retención antes de producción; equipo |
| R-3 | Riesgo | Catálogos cambian durante migración o un reintento | Fotografías distintas o pérdida de referencia del activo | Versiones/recibos estables y comparación del corte; Juanjo |
| Q-1 | Pregunta | DD-004 distingue reporte e incidencia operativa; falta acordar identidad del contexto y referencia del detalle común | El ejemplo R-A/R-B de §7.3 conserva ambas fotos y propone referencia a F-A; no deduplicar por UUID operativo ni dar esa elección por aprobada | Fernando/Nacho/Javi/Juanjo: acordar sobre, clave de foto y referencia; recibos por eventId, sin imponer un reportUuid externo |
| Q-2 | Pregunta | DD-001 contempla ahora la excepción de la copia de distritos, pendiente de concretar aquí con el consumidor | Sin proyección local la fachada listDistricts dependería del servicio o quedaría vacía al retirar urban_areas | Nacho/Javi/Juanjo: validar proyección mínima y sincronización o rediseño explícito de consumidor antes de migrar. Tener en cuenta el comentario del profesor en el pitch (§12): descargar una vez y guardar internamente. Con la decisión se escribe el ADR que revisa el 0015 |
| Q-3 | Pregunta | Cómo reutilizar una única geometría Java en dos proyectos | DD-001 evita librería general común; copiar Haversine diverge de ADR-0006 | Nacho/Juanjo: validar módulo mínimo local de geometría o alternativa con un solo origen; ADR posterior |
| Q-4 | Pregunta | Estaciones, variables, umbrales piloto, retención y cuota reales de AEMET | No hay datos autenticados ni cifras aceptadas que lo cierren | Juanjo/equipo: contrastar muestras/metadata y decidir parámetros |
| Q-5 | Pregunta | Tipo/versionado y permisos del backfill, y significado de foto retrospectiva | No existe acceso masivo público de P2 para esta tarea | Fernando/Juanjo: acordar contrato paginado y entrega durable; no tocar repositorios de P2 |
| Q-6 | Pregunta | Horizonte de reenvío y borrado/supresión de recibos | Purgarlos pronto puede cambiar un resultado al repetirse; retenerlos siempre tiene coste | Nacho/Juanjo/equipo: política verificable antes de producción |
| Q-7 | Pregunta | ¿Se requiere completar meteorología después de una foto degradada ya aceptada? | Reescribirla rompería reproducción y selección; requeriría una revisión explícita/versionada | Javi/Juanjo: validar foto inmutable o revisión posterior separada |
| Q-8 | Pregunta | Presupuesto total de ciclos de proveedores, distinto del deadline entre servicios ya propuesto en DD-001 | Dos pasos AEMET y esperas pueden superar un timeout por lectura | Nacho/Juanjo: concretar deadline/backoff del refresco en spec y verificar el límite total |

## 12. Revisión y resultado

- **Revisión de Nacho:** [aprobación con sugerencias del 2026-11-26](https://github.com/josejavigb/urbanpulse-/pull/219#pullrequestreview-6078944454). Incorporadas: idempotencia, 404 de contexto pendiente, cadencias, caídas prolongadas, timeout municipal y criterios de prueba. Gestión de fallos alineada con DD-001. Las preguntas transversales siguen abiertas.
- **Revisión de Fernando:** [aprobación del borrador del 2026-11-27](https://github.com/josejavigb/urbanpulse-/pull/219#pullrequestreview-6092644334); extracción/refresco y caída de AEMET cubiertos, cuota y cobertura pendientes. Su [petición de ejemplo de dos reportes](https://github.com/josejavigb/urbanpulse-/pull/219#discussion_r4723075537) se incorpora en §7.3 y §10; la elección propuesta para el detalle común aún requiere acuerdo, no se considera resuelta Q-1.
- **Resolución:** En revisión. Revisión técnica del borrador original realizada e integrada mediante #219. Esta actualización se prepara para la entrega provisional del 30 de noviembre; validado por el profesor en la sesión del 1 de diciembre (Q-9 resuelta: un contenedor para cada base de datos). Sin ADR aceptados ni implementación del microservicio.
- **Revisión de José (2026-11-27):** [comentario de auditoría](https://github.com/josejavigb/urbanpulse-/pull/219#pullrequestreview-6081920163). Confirma INCIDENT_CREATED y selección auditada en el monolito; DD-003 ya está en develop. Se añade glosario y se retiran cifras piloto no contrastadas de edad/distancia/retención. Cadencias y casos de fallo se mantienen como motivación resumida; su configuración concreta irá a la spec tras validar el DD. Los números de §10 son solo ejemplos de fixture que responden a la petición previa de criterios verificables, no decisiones arquitectónicas ni SLO. No se abre otra entrega provisional.
- **Validación del profesor (sesión del 1 de diciembre de 2026):** Q-9 resuelta: **cada base de datos va en su propio contenedor**, no en un servidor PostgreSQL compartido. El servicio tiene el suyo (DD-001, 7.3 y 7.6). La comunicación por HTTP con *outbox* le vale.
- **Comentario del profesor en el pitch (según recuerda el equipo, pendiente de confirmar):** al preguntar qué hacemos con los datos de distritos, paradas y demás, pidió no descargar constantemente los datos abiertos del Ayuntamiento, sino descargarlos una vez y guardarlos internamente. Ya lo cumplen todas las opciones (ninguna los pide en cada petición), pero apunta a que el refresco de distritos, barrios y paradas sea una descarga inicial y un refresco poco frecuente o a mano, en vez de periódico. No decide dónde viven los catálogos (Q-2).
- **ADR propuesto (2026-12-02):** [0017 — observaciones AEMET](../architecture/adrs/0017-incorporar-observaciones-aemet-al-contexto.md), issue #273. Concreta procedencia temporal, ausencia y foto reproducible; deja abiertos estaciones/cuota/cadencia/retención y contratos transversales. Su revisión no equivale a implementación ni aceptación. Servicio/BD y comunicación se coordinan en #233; geometría/distritos siguen pendientes.
- **Decisiones registradas:** ninguna aceptada en esta entrega (el ADR-0017 está propuesto). ADR previstos en §8: servicio/BD y snapshot, comunicación/resiliencia, AEMET/frescura/retención y revisiones parciales de 0006/0015. Al crearlos se añadirán aquí sus enlaces y cada ADR enlazará a DD-002.
- **Diferencias observadas tras implementar:** no procede; solo diseño. Las respuestas a Q-1–Q-8 y cambios de revisión se registrarán aquí antes de pasar a implementación.
- **Trazabilidad adicional:** [#205](https://github.com/josejavigb/urbanpulse-/issues/205) coordina V1-06/detalle; [#180](https://github.com/josejavigb/urbanpulse-/issues/180) conserva RF08. Experimento 2 con Juanjo, experimento 3 con Javi y kit/observabilidad con Nacho. Según #187 integrado, José asume carga SQL y mediciones del experimento 4; Fernando, índices.

## Checklist de aprobación

- [x] Problema y alcance delimitados.
- [x] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [x] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [ ] Diagramas, datos y contratos coherentes (pendiente revisión de Q-1, Q-2 y Q-3 con los otros DD).
- [x] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [x] Criterios de aceptación verificables y plan de pruebas reproducible.
- [x] Riesgos y cuestiones abiertas explícitos.
- [x] Revisión técnica del borrador original realizada; comentarios enlazados en §12. Q-1–Q-8 siguen en revisión (Q-9 se resolvió en la validación); ADR derivados pendientes de escribir tras la validación, sin marcarlos aceptados.

**Fuentes externas consultadas el 2026-11-25:** [presentación oficial de AEMET OpenData](https://www.aemet.es/es/datos_abiertos/AEMET_OpenData), [API oficial](https://opendata.aemet.es/dist/) y [FAQ oficiales](https://opendata.aemet.es/centrodedescargas/faqs). Solo se ha contrastado documentación pública, no una importación meteorológica real.
