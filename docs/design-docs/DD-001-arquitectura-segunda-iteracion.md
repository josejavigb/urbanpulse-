# DD-001 — Arquitectura de la segunda iteración

| Metadato | Valor |
|---|---|
| Estado | En revisión (validado por el profesor el 1 de diciembre; faltan los ADR derivados) |
| Autoría | Nacho (coordina). Cada dueño de servicio revisa y completa su parte: Juanjo (datos externos), José (auditoría), Fernando (UUID de la incidencia) |
| Fecha / última revisión | 2026-11-18 / 2026-12-03 |
| Iteración | Segunda iteración: pasar del monolito modular de `v0.1.0` a un monolito con dos servicios propios, con trazabilidad y resiliencia |
| Revisores | Todo el equipo; validado por el profesor en la sesión del 1 de diciembre (versión preliminar entregada en el Campus Virtual el 30 de noviembre) |
| Enlaces | Issue #188 · PR #189 · [Reparto de los DD](README.md) · ADR [0001](../architecture/adrs/0001-arquitectura-base-y-stack-tecnologico.md), [0003](../architecture/adrs/0003-monolito-modular-por-dominio.md), [0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md), [0008](../architecture/adrs/0008-convenciones-api-rest-y-contrato-openapi.md), [0015](../architecture/adrs/0015-permitir-que-search-consulte-el-contexto-urbano.md) · [Modelo C4](../architecture/workspace.dsl) |

> Cómo leerlo: **[Hecho]** es algo comprobado en el código o en el enunciado; **[Propuesta]** es lo que proponemos y se puede discutir; las preguntas abiertas están en la sección 11. Los umbrales numéricos son propuestas hasta que se midan (DD-007).

## 1. Resumen ejecutivo

El profesor pide dos servicios nuevos con base de datos propia (datos externos y auditoría), un UUID por incidencia para seguirla entre servicios y estrategias de resiliencia. Hoy todo vive en un monolito modular con una sola base de datos.

Proponemos **mantener el monolito para el núcleo** (identidad, incidencias, ciclo de vida y búsqueda) y **sacar dos servicios**: datos externos (a partir de `urbancontext`) y auditoría (a partir de `identity`). Se comunican por **HTTP**. Lo que no puede perderse (los registros de auditoría y el contexto de cada incidencia) sale del monolito por el **registro de eventos que ya tenemos** (ADR-0004), que reintenta lo que falló: es el patrón *outbox* sin infraestructura nueva. El **UUID entra como columna nueva** de la incidencia, sin cambiar el id numérico ni las URL.

La razón principal: **ninguna petición de un usuario depende de que otro servicio esté en pie**, y no añadimos broker ni pasarela. El riesgo principal es el plazo: tres proyectos que construir, probar y desplegar antes de la entrega final, a principios de enero.

### Mapa de los DD

Este DD es la visión general de la segunda iteración: fija lo que comparten todos los servicios. Los demás concretan cada cambio importante sobre esa base, uno por DD, como pide el temario. Se pueden leer por separado, pero conviene empezar por este.

| DD | Qué decide | Responsable |
|---|---|---|
| [DD-001](DD-001-arquitectura-segunda-iteracion.md) | Arquitectura común: monolito más dos servicios, HTTP con *outbox*, UUID de la incidencia, autenticación entre servicios, resiliencia, paginación y despliegue | Nacho |
| [DD-002](DD-002-servicio-datos-externos.md) | Servicio de datos externos: datos abiertos de Málaga y meteorología de la AEMET, refresco periódico y contexto de cada incidencia | Juanjo |
| [DD-003](DD-003-servicio-auditoria.md) | Servicio de auditoría: registro de todos los cambios de cada incidencia, panel de análisis y rol `AUDITOR` | José |
| [DD-004](DD-004-incidencias-normalizadas.md) | Incidencias normalizadas: varios reportes de ciudadanos en una incidencia, con unión, separación y trazabilidad | Fernando |
| [DD-005](DD-005-imagenes-en-servicio-externo.md) | Imágenes fuera del disco del servidor: almacén de objetos compatible con S3, subida mediada por el backend y recuperación ante fallos | Fernando |
| [DD-006](DD-006-panel-operacion.md) | Panel de operación: mapa, indicadores y filtros compartidos para el personal | Javi |
| [DD-007](DD-007-observabilidad-sli-slo.md) | Observabilidad, SLI y SLO: métricas, logs estructurados, Prometheus, Grafana y el kit común de k6 | Nacho |

### Glosario

| Término | Significado en este documento |
|---|---|
| Monolito | La aplicación Spring Boot actual, con `identity`, `incidents`, `lifecycle`, `search` y `urbancontext` |
| Servicio | Un proceso aparte, con su contenedor y su base de datos: el de datos externos y el de auditoría |
| Registro de eventos | La tabla `event_publication` de Spring Modulith (ADR-0004), donde se guarda cada evento en la misma transacción que el cambio que lo produce |
| *Outbox* (*Transactional Outbox*) | El patrón de guardar el evento en la misma transacción que el cambio de negocio y enviarlo después con un proceso recuperable. Aquí la tabla *outbox* es el registro de eventos de Spring Modulith (7.4) |
| Consistencia eventual | Los datos de otro servicio (la auditoría, los indicadores del panel) pueden ir unos segundos por detrás del monolito, y convergen cuando llegan los eventos |
| Resilience4j | Librería de resiliencia para Java que da *Retry*, *Circuit Breaker*, *Rate Limiter* y *Bulkhead* (7.4) |
| Sobre de eventos | El formato común de todo evento que sale del monolito (7.2) |
| Foto del contexto | La copia del contexto urbano de una incidencia que guarda el monolito al crearla (7.3) |
| Tabla de eventos fallidos | Tabla del monolito donde quedan los eventos que otro servicio rechazó de forma definitiva, para revisarlos a mano (7.4) |

## 2. Contexto y problema

**Situación actual verificable** **[Hecho]**

- **Un monolito modular** Spring Boot 4 (Java 17) con cinco módulos (`identity`, `incidents`, `lifecycle`, `search`, `urbancontext`) más `shared`, cuyas fronteras verifica Spring Modulith (ADR-0003, `ModularityTests`). Una sola base de datos PostgreSQL 16 con Flyway (ADR-0005).
- **Eventos en proceso** con el registro JDBC de Spring Modulith (ADR-0004): tabla `event_publication`, `republish-outstanding-events-on-restart: true` en `application.yml`. Los listeners son asíncronos (`@ApplicationModuleListener`) y deben ser idempotentes.
- **La auditoría vive en `identity`** (spec `identity/008`):
  - Los módulos publican `shared.AuditableAction(eventId, actorId, action, resourceType, resourceId, detail, occurredAt)`.
  - `AuditLogListener` la guarda en `audit_logs`, que solo admite inserciones (un trigger rechaza `UPDATE` y `DELETE`) y no duplica gracias a `event_id` único.
  - Solo el `ADMIN` la consulta, en `GET /api/v1/audit-logs`, paginado por cursor.
- **El contexto urbano vive en `urbancontext`:**
  - `UrbanCatalogImporter` descarga con `@Scheduled` tres fuentes del Ayuntamiento: barrios y distritos en GeoJSON, y las paradas de la EMT, que vienen en un JSON de líneas con sus paradas. Las guarda en `urban_areas` y `urban_assets`.
  - Al recibir `IncidentCreated`, calcula el contexto de la incidencia y lo guarda en `urban_contexts`.
  - `search` lo usa para filtrar por distrito (ADR-0015).
  - Ya existe `ExternalObservation`, con `expiresAt` y una calidad `AVAILABLE`/`DEGRADED`/`UNAVAILABLE`, pero no hay código de meteorología.
- **La incidencia se identifica con un `Long`** (`bigint generated by default as identity`):
  - en las URL (`/api/v1/incidents/{id}` y todas sus acciones);
  - en el frontend (`/incidents/:id`);
  - en los eventos (`IncidentCreated`, `IncidentStatusChanged`…);
  - en las tablas de los otros módulos (`status_changes`, `assignments`, `notifications`, `duplicate_candidates`, `urban_contexts`, `audit_logs.resource_id`), sin clave ajena entre módulos.
- **Las únicas llamadas HTTP salientes** son las del importador (`HttpURLConnection`, 3 s de conexión y 5 s de lectura). No hay Resilience4j, Actuator ni Micrometer en el `pom.xml`. Los logs no son estructurados (solo el `requestId` en el patrón).
- **Autenticación:** JWT HS256 firmado por `identity` con `JWT_SECRET`, con `sub` (id del usuario) y `roles`, sin Spring Security (ADR-0001; ADR-0007 rechazado). Roles: `CITIZEN`, `OPERATOR`, `TECHNICIAN` y `ADMIN`.
- **Paginación:** casi todos los listados usan cursor (`pageSize` + `pageToken`). Sin paginar quedan:
  - `GET /categories`, `GET /departments` y `GET /search/districts` (catálogos);
  - `GET /search/duplicates/{incidentId}`.
- **Despliegue:** Docker Compose con `postgres:16` y Mailpit siempre, y `backend` y `frontend` con el perfil `app`.

**Problema**

Los requisitos nuevos del profesor no caben en esa forma:

- Los servicios de datos externos y de auditoría deben tener **base de datos independiente**, y hoy comparten la del monolito.
- La incidencia necesita un **UUID** para seguirla entre servicios; hoy solo tiene un id numérico local.
- Al haber varios procesos, puede caerse uno de ellos (o la AEMET, o el Ayuntamiento) mientras los demás siguen. Hay que decidir **qué pasa entonces**: hoy no hay tiempos de espera comunes, ni reintentos, ni degradación definida entre servicios.
- **Toda lectura masiva** debe estar paginada, y quedan cuatro listados sin paginar. Tres son catálogos cerrados, que se quedan así (Q-3, decidida en la sección 12); el cuarto se pagina.

**Motivación**

Los DD-002 a DD-007 dan por supuesto cómo hablan los servicios, cómo se identifica una incidencia, cómo se autentican las llamadas y qué resiliencia es común. Si cada uno lo decide por su cuenta, tendremos cinco formas distintas de hacer lo mismo. Por eso este DD va primero.

## 3. Objetivos, no objetivos y alcance

**Objetivos**

- O1. Los datos externos y la auditoría funcionan como **servicios con su propia base de datos**, y ningún otro proceso lee ni escribe esas bases.
- O2. Cualquier incidencia **se puede seguir en todos los servicios con un único UUID**, en los datos de cada uno: la auditoría y el contexto. En los logs, la correlación técnica es por `requestId` y `eventId`, no por el UUID (7.5).
- O3. **Crear una incidencia y gestionarla sigue funcionando** aunque esté caído el servicio de auditoría, el de datos externos o una fuente externa. Lo que no se pudo hacer se completa solo cuando vuelve, sin perder ni duplicar registros de auditoría.
- O4. **Todas las lecturas masivas están paginadas,** en el monolito y en los servicios nuevos.
- O5. Los cinco trabajamos con **las mismas reglas** (contratos, errores, identificadores, resiliencia), fijadas aquí, y cada DD posterior solo concreta lo suyo.

**No objetivos**

- N1. **No partimos todo el monolito.** `identity`, `incidents`, `lifecycle` y `search` siguen siendo módulos del monolito, con Spring Modulith.
- N2. **No desplegamos en AWS en esta etapa.** Se hace al final para no gastar el periodo gratuito antes de tiempo. El diseño no debe impedirlo: contenedores, configuración por variables de entorno y nada atado a la máquina local.
- N3. No introducimos un broker de mensajes, una pasarela (*gateway*) ni un descubrimiento de servicios. Si alguno hiciera falta, vendría con su ADR.
- N4. No cambiamos el id numérico de la incidencia ni sus URL actuales.
- N5. No diseñamos aquí el detalle de cada servicio (qué fuentes, qué pantallas, qué indicadores): eso va en los DD-002 a DD-006.

**Dentro del alcance:** la división en servicios, la comunicación entre ellos, el formato común de los eventos, el UUID de la incidencia, la autenticación entre servicios, la resiliencia común, la regla de paginación y la topología de Docker Compose.

**Fuera del alcance:** el servicio externo de imágenes (DD-005), las incidencias normalizadas (DD-004), el panel de operación (DD-006), las métricas, SLI y SLO (DD-007) y los RF que quedaron fuera de la v1.

## 4. Requisitos y drivers arquitectónicos

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| RF-01 | Funcional | Servicio de datos externos con base de datos propia, que se actualiza cada cierto tiempo (enunciado) | El servicio arranca con su base de datos y su Flyway. El monolito no tiene credenciales de esa base. Test de integración del servicio | Alta |
| RF-02 | Funcional | Servicio de auditoría con base de datos propia, que recoge todos los estados y cambios de una incidencia y quién los hizo (enunciado) | Cada cambio de estado, asignación y prioridad aparece en el servicio con su UUID y su actor. Test de extremo a extremo con Docker Compose | Alta |
| RQ-01 | Calidad (trazabilidad) | Seguir una incidencia entre servicios (enunciado) | Dado un UUID, se encuentra la incidencia en el monolito, su contexto y todos sus registros de auditoría. Test de integración más una prueba manual | Alta |
| RQ-02 | Calidad (disponibilidad) | El servicio de auditoría está caído mientras se crean y gestionan incidencias | Las peticiones del usuario siguen respondiendo 2xx. Al volver el servicio, llegan todos los registros, sin duplicados (mismo número de `eventId` distintos que acciones). Prueba con `docker compose stop` y un test de integración | Alta |
| RQ-03 | Calidad (disponibilidad) | El servicio de datos externos, la AEMET o el Ayuntamiento no responden | La incidencia se crea igual. El contexto queda pendiente y se completa al volver. Si una fuente falla al refrescar, se sirven los últimos datos buenos marcados como degradados | Alta |
| RQ-04 | Calidad (rendimiento) | Una dependencia lenta no debe bloquear al que la llama | Toda llamada HTTP entre servicios tiene un tiempo de espera por intento y un plazo total. Propuesta: 2 s de conexión y 5 s de lectura por intento, como mucho 3 intentos y 15 s en total, que se ajustarán con la medición (DD-007) | Media |
| RQ-05 | Calidad (escalabilidad) | Toda lectura masiva paginada (enunciado) | Ninguna lectura masiva devuelve una colección sin límite: o va paginada, o es un catálogo cerrado con su tamaño máximo documentado. Revisión del contrato OpenAPI de cada servicio | Alta |
| RC-01 | Restricción | La solución más sencilla que cumpla los atributos de calidad medidos (enunciado y AGENTS.md) | Cada tecnología nueva tiene ADR. Este DD no añade broker ni pasarela | Alta |
| RC-02 | Restricción | Cinco personas y entrega final a principios de enero (confirmado por el profesor), sin entregas intermedias | Plan de la sección 9 dentro del reparto | Alta |
| RC-03 | Restricción | AWS al final, con un nivel gratuito limitado | Pocas piezas que desplegar. Pendiente de confirmar las condiciones de la cuenta (sección 11) | Media |
| RC-04 | Restricción | Sin Spring Security (ADR-0007 rechazado) | La verificación del JWT en los servicios no usa Spring Security | Alta |

## 5. Arquitectura actual y dependencias

- **C4 Contexto/Contenedores:** [`workspace.dsl`](../architecture/workspace.dsl), vistas "Contenedores" y "ContenedoresPreliminar". Contenedores actuales: Aplicación web (React), Backend API (Spring Boot, con los cinco módulos como componentes), Base de datos (PostgreSQL 16) y Almacén de adjuntos (disco). Sistemas externos: Datos Abiertos de Málaga, Correo, y el servicio meteorológico y la geocodificación con el tag `Futuro`.
- **Flujo actual de una incidencia:**
  1. El ciudadano la crea con `POST /api/v1/incidents`.
  2. `incidents` publica `IncidentCreated`.
  3. En segundo plano, `urbancontext` calcula el contexto y `search` busca duplicados.
  4. Cada cambio de `lifecycle` publica `IncidentStatusChanged` (lo consumen las notificaciones) y `AuditableAction` (lo guarda `identity`).
- **Dependencias y restricciones:** todo comparte una base de datos y un proceso; la única dependencia externa en tiempo de ejecución es el Ayuntamiento (importación periódica) y el SMTP del correo.

## 6. Alternativas consideradas

Hay cuatro decisiones independientes. Cada una con sus alternativas.

### 6.1. Comunicación entre el monolito y los servicios

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | HTTP síncrono con tiempos de espera, llamado en la misma petición del usuario | Lo más sencillo. Lo que ha planteado el profesor. Sin infraestructura nueva | Si el servicio está caído, la acción del usuario falla o se pierde el registro. La auditoría no puede perder registros (RF-02) | Ninguna medición; es el comportamiento conocido de HTTP |
| B | Eventos con un broker (RabbitMQ, Kafka…) | Desacopla en el tiempo. El broker guarda los mensajes si el consumidor está caído | Una pieza más que desplegar, vigilar y pagar en AWS. Nadie del equipo lo ha usado en el proyecto. Contradice RC-01 si hay una opción más sencilla que cumple | Ninguna |
| C | HTTP, pero enviado **desde un listener del registro de eventos** que ya tenemos (patrón *outbox*) | Ninguna pieza nueva. El evento se guarda en la misma transacción que el cambio. Si el envío falla, la publicación queda incompleta y se reintenta. Reutiliza la idempotencia que ya exigimos (ADR-0004) | Entrega al menos una vez: el receptor tiene que descartar duplicados. Retraso de segundos o minutos mientras el receptor está caído. Hay que programar el reenvío periódico (hoy solo se reenvía al arrancar) | El registro ya funciona en producción local desde #82. Hay que comprobar el reintento con un fallo HTTP (H-1) |
| D | **gRPC** en lugar de REST para las llamadas internas (contrato `.proto`, Protobuf sobre HTTP/2) | Mensajes binarios más pequeños y contrato con generación de código | Las llamadas son pocas y pequeñas, así que la ganancia de rendimiento no se notaría. El frontend necesita REST igualmente, porque el navegador no habla gRPC sin una capa extra. Ya tenemos contratos OpenAPI y su prueba en el CI. Depurar y observar binarios es más difícil. Y no quita la dependencia síncrona: seguirían haciendo falta plazos y reintentos | El temario: gRPC no es siempre más rápido que REST, y REST se recomienda para el navegador y para operaciones CRUD |

**Criterios de comparación:** no perder registros (RF-02), que el usuario no note la caída de otro servicio (RQ-02, RQ-03), la sencillez (RC-01) y el plazo (RC-02).

**Elección propuesta:** **C para lo que sale del monolito y no puede perderse** (auditoría y contexto de la incidencia), y **A para las consultas** que hace el frontend a cada servicio (el panel de auditoría lee del servicio de auditoría). B queda descartada en esta iteración: C da la misma garantía de entrega sin una pieza nueva. Además, el temario desaconseja una arquitectura orientada a eventos completa en un monolito modular, y la justifica solo cuando hay varios consumidores de dominios distintos o picos que absorber. D también queda descartada: REST basta para el volumen que tenemos y es lo que ya usa el frontend. **Se reconsideraría** si hubiera varios consumidores del mismo evento en procesos distintos o si el volumen de eventos hiciera lento el registro JDBC (lo diría la medición del DD-007).

### 6.2. Cómo se introduce el UUID de la incidencia

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | **Columna nueva `uuid`** en `incidents`, única y no nula, generada al crear. El `Long` sigue siendo la clave interna y la de las URL | Una migración pequeña y reversible. No toca las tablas, URL ni pantallas de los demás módulos. Los contratos entre servicios usan solo el UUID | Conviven dos identificadores: hay que dejar claro cuál se usa en cada sitio | `gen_random_uuid()` es nativo en PostgreSQL 13+; ya usamos UUID en `duplicate_candidates` y `audit_logs.event_id` |
| B | El UUID **sustituye al `Long`** como clave en todas partes | Un solo identificador | Migración en todas las tablas de cinco módulos, en todas las URL, en los cursores de paginación y en el frontend, a mitad de iteración | Inventario de la sección 2: 10 tablas fuera de `incidents` y una veintena de rutas |
| C | Columna nueva (como A) y **además se aceptan los UUID en las URL** (`/incidents/{uuid}`) | Un enlace se puede compartir entre servicios | Doble forma de cada ruta, o romper las actuales. Más contrato que mantener sin que nadie lo pida | Ninguna |

**Elección propuesta:** **A.** Cumple el requisito (el UUID viaja en todo lo que cruza un servicio) con el menor cambio. Si más adelante se quiere C, se puede añadir sin romper nada. La respuesta de la incidencia en la API incluye el campo `uuid` para que el frontend y el panel de auditoría lo puedan mostrar y usar como filtro.

### 6.3. Autenticación de los usuarios en los servicios nuevos

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A1 | Cada servicio **valida el mismo JWT con el secreto compartido** (HS256, como hoy) | Ningún cambio en `identity`. Sencillo | Quien tenga el secreto puede **emitir** tokens, también de `ADMIN`. Habría que repartir `JWT_SECRET` a tres procesos | `JwtTokenService` usa HS256 hoy |
| A2 | `identity` **firma con clave privada** (RS256) y los servicios **solo tienen la pública** | Un servicio comprometido no puede crear tokens. Cada servicio sigue siendo independiente | Cambio pequeño en `identity` (generar y cargar el par de claves). Los tokens emitidos antes del cambio dejan de valer (duran 1 h) | jjwt 0.12 admite RS256 |
| B | Una **pasarela** delante que valida el token y reenvía | Un solo punto de control | Una pieza más (y un punto único de fallo). En AWS lo daría un balanceador con reglas de ruta, pero en local habría que montarla | Ninguna |

**Elección propuesta:** **A2.** Cuesta poco más que A1 y quita el riesgo principal (cualquier servicio podría fabricar un token de administrador). B queda descartada en esta iteración (N3, RC-01).

### 6.4. Cómo llegan las peticiones del frontend a cada servicio

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | El frontend llama a cada servicio en **su propia URL**, configurada por variable de entorno | Nada que reenviar | Hay que configurar CORS en cada servicio y una URL por servicio en el frontend. La web compilada sigue necesitando un servidor |
| B | **Un solo origen con nginx en el contenedor del frontend:** sirve la web compilada y reparte por prefijo (`/api/...` al monolito, `/audit/api/...` al de auditoría…) | Sin CORS. El frontend no sabe cuántos servicios hay. Es el servidor web estándar, ligero, y la misma imagen sirve en local y en AWS. Sustituye a `vite preview`, así que no es una pieza más | Un fichero de configuración de nginx que mantener |
| C | Un solo origen con el *proxy* de `vite preview`, como hoy | Ya está montado | La documentación de Vite dice que `vite preview` no es un servidor de producción: sirve para previsualizar |
| D | El monolito sirve la web y reenvía `/audit/api` al servicio | Un contenedor menos | Si el monolito cae, el panel de auditoría también, justo lo que se quiere evitar (7.4). Reenvío escrito a mano |

**Elección propuesta:** **B.** Lo propuso José en la revisión. Caddy haría lo mismo que nginx, pero su ventaja (HTTPS automático) no cuenta aquí, porque en AWS el HTTPS lo pone el balanceador. Una pasarela dedicada (por ejemplo, Spring Cloud Gateway) queda descartada por N3.

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** aparece la AEMET como sistema externo (deja de ser `Futuro`) y el servicio de imágenes del DD-005. Aparece el rol `AUDITOR`.
- **Contenedores (L2):** el monolito pierde la base de datos de la auditoría y la del catálogo urbano; aparecen dos servicios con su base de datos cada uno.
- **Componentes (L3):** sin cambios en el monolito, salvo que `identity` deja de guardar la auditoría y `urbancontext` deja de importar catálogos.

**Contenedores propuestos (L2).** Se actualizará en `workspace.dsl` con los ADR (hito H4); este diagrama es la propuesta.

```mermaid
flowchart LR
    U[Usuarios<br/>ciudadano, operador, técnico,<br/>administrador, auditor] --> W[Aplicación web<br/>React, servida por nginx]
    W -->|/api| M[Monolito<br/>identity, incidents, lifecycle,<br/>search, urbancontext]
    W -->|/audit/api| A[Servicio de auditoría]
    M -->|HTTP desde el registro<br/>de eventos: outbox| A
    M -->|HTTP desde el registro<br/>de eventos: contexto| E
    M --- MDB[(BD monolito)]
    A --- ADB[(BD auditoría)]
    E --- EDB[(BD datos externos)]
    E -->|refresco periódico| OD[Datos Abiertos Málaga]
    E -->|refresco periódico| AE[AEMET OpenData]
    M --> IMG[Servicio de imágenes<br/>DD-005]
    M --> SMTP[Correo SMTP]
```

**Escenario 1: un operador valida una incidencia con la auditoría caída.**

```mermaid
sequenceDiagram
    participant Op as Operador
    participant M as Monolito
    participant R as Registro de eventos (BD monolito)
    participant A as Servicio de auditoría
    Op->>M: POST /incidents/{id}:validate
    M->>M: cambia el estado
    M->>R: guarda AuditableAction (misma transacción)
    M-->>Op: 200 OK
    R->>A: POST /internal/v1/audit-events (después del commit)
    A--xR: sin respuesta (caído): la publicación queda incompleta
    Note over R: el reenvío periódico lo vuelve a intentar
    R->>A: POST /internal/v1/audit-events (mismo eventId)
    A-->>R: 201 (o 200 si ya lo tenía)
    R->>R: publicación completada
```

**Escenario 2: un ciudadano crea una incidencia con el servicio de datos externos caído.** La incidencia se crea y el ciudadano recibe su `201`. El contexto aparece en el detalle como "pendiente". Cuando el servicio vuelve, el reenvío completa la publicación de `IncidentCreated`, el monolito pide el contexto con el UUID y la ubicación, y guarda la foto que recibe.

### 7.2. Interfaces y contratos

**Reglas comunes para todos los servicios** **[Propuesta]**

- Las mismas convenciones de ADR-0008:
  - rutas `/api/v1`;
  - errores ProblemDetail con `code` y `requestId`;
  - paginación por cursor (`pageSize` de 1 a 100, `pageToken`);
  - fechas `Instant` en UTC.
- Cada servicio publica su OpenAPI y tiene su propia prueba de contrato, como `OpenApiContractTest`.
- **Las rutas internas,** las que solo llama otro servicio, van bajo `/internal/v1/...`. No se publican hacia fuera (ver 7.5).
- **Reintentos seguros desde el frontend:** si una operación del usuario se puede repetir sin querer (subir una imagen, unir dos incidencias), lleva la cabecera `Idempotency-Key` con un UUID que genera el cliente, y el servidor devuelve la misma respuesta si la recibe dos veces. Es una convención común, no de cada DD; se añadirá al ADR-0008.
- **La cabecera `X-Request-ID` se propaga** en cada llamada entre servicios, para seguir una petición en los logs de todos (DD-007).
- **Entre servicios, la incidencia se identifica solo por su UUID.** El `Long` no sale nunca del monolito.

**Formato común de los eventos que salen del monolito**

Hoy `AuditableAction` ya lleva casi todo esto. La propuesta es un sobre común para cualquier evento enviado a otro servicio:

```json
{
  "eventId": "6f1c…",
  "type": "INCIDENT_VALIDATED",
  "version": 1,
  "occurredAt": "2026-11-18T10:15:30Z",
  "incidentUuid": "0b8e…",
  "actor": { "id": 42, "role": "OPERATOR", "name": "Laura Gómez" },
  "data": { "fromStatus": "REPORTED", "toStatus": "VALIDATED", "reason": "…" }
}
```

- `eventId`: lo genera el monolito al crear el evento. Es la clave de idempotencia: el receptor que ya lo tiene responde éxito sin volver a guardarlo.
- `type`: el código de la acción, el mismo que ya usa `AuditableAction` (`INCIDENT_VALIDATED`, `INCIDENT_ASSIGNED`, `INCIDENT_PRIORITY_CHANGED`…). Así la auditoría no necesita traducir códigos. Los eventos que no son de auditoría (por ejemplo, pedir el contexto de una incidencia nueva) usan un código nuevo con el mismo formato, como `INCIDENT_CREATED`. El receptor ignora los tipos que no conoce.
- `version`: un cambio incompatible en `data` sube la `version`.
- `actor`: es nulo para las acciones del sistema, como el cierre automático (spec `lifecycle/006`). `actor.name` es opcional: lo rellena el monolito cuando el receptor lo necesita, porque ningún servicio puede consultar los usuarios de `identity`. Cuándo se envía (por ejemplo, solo para el personal) lo decide el DD-003.
- `incidentUuid`: es nulo si la acción no es sobre una incidencia (por ejemplo, crear una categoría).
- El contenido de `data` lo define el DD de cada servicio. Qué tipos de evento recibe la auditoría se decide en el DD-003.

**Contratos previstos** (el detalle, en cada DD)

| Servicio | Ruta | Quién la llama | Dónde se concreta |
|---|---|---|---|
| Auditoría | `POST /internal/v1/audit-events` (idempotente por `eventId`) | Monolito, desde el registro de eventos | DD-003 |
| Auditoría | `GET /audit/api/v1/audit-events?incidentUuid=…` y las del panel (paginadas). Dentro del servicio son `/api/v1/...`; el prefijo `/audit` lo pone el *proxy* (6.4) | Frontend, roles `AUDITOR` y `ADMIN` | DD-003 |
| Datos externos | Contexto de un punto en un instante: ubicación, UUID de la incidencia e instante, y devuelve barrio, distrito, activos cercanos y tiempo | Monolito, desde el registro de eventos | DD-002 |
| Datos externos | `GET /internal/v1/districts` (paginada), para la copia local de distritos | Monolito, en segundo plano | DD-002 (Q-2) |

**Regla de paginación (RQ-05)**

- Todo listado nuevo, en cualquier servicio, va paginado por cursor.
- En el monolito se pagina `GET /search/duplicates/{incidentId}`.
- Los catálogos cerrados (`categories`, `departments`, `districts`) **no se paginan**: no son lecturas masivas, porque los crea el administrador o vienen de una fuente fija y tienen pocas decenas de elementos. Su tamaño máximo se documenta en el contrato OpenAPI. Si alguno creciera, se pagina (Q-3, decidida por el equipo).

### 7.3. Modelo y gestión de datos

**Una base de datos por servicio** **[Propuesta]**

Cada servicio es un proceso aparte, en su propio contenedor, y solo se comunica con el monolito por HTTP (6.1). Lo que se decide aquí es solo dónde guarda cada uno sus datos.

- Cada servicio tiene su propia base de datos, en su propio contenedor, con su usuario y su contraseña, y su propio Flyway. Ningún servicio tiene credenciales de la base de otro.
- **Cada base de datos en su propio contenedor PostgreSQL** (`postgres`, `audit-db` y `external-data-db`), como pidió el profesor en la validación. Cada servicio solo conoce la URL de la suya.
- En AWS, una instancia (o un contenedor) de base de datos por servicio. El coste se revisa con las condiciones de la cuenta (Q-5).

**Titularidad de los datos**

| Dato | Dueño hoy | Dueño propuesto | Qué queda en el monolito |
|---|---|---|---|
| Registros de auditoría (`audit_logs`) | `identity` | Servicio de auditoría | Nada, cuando termine la transición (sección 9) |
| Catálogos urbanos (`urban_areas`, `urban_assets`, `urban_source_states`) y observaciones externas | `urbancontext` | Servicio de datos externos | Nada, salvo la copia local de la lista de distritos si el DD-002 la decide (su Q-2) |
| Contexto de cada incidencia (`urban_contexts`) | `urbancontext` | Lo calcula el servicio; **el monolito guarda una foto** al crear la incidencia | La foto, para el detalle y el filtro por distrito (ADR-0015) |
| La incidencia y su `uuid` | `incidents` | `incidents` | Todo |

Guardar la foto del contexto en el monolito es lo que permite que el detalle de la incidencia y la bandeja filtrada por distrito **no dependan de que el servicio de datos externos esté en pie** (RQ-03). Además, el contexto de una incidencia es el del momento en que se creó (el tiempo que hacía entonces), así que no hace falta volver a pedirlo.

**El UUID**

- Migración nueva en `incidents`: columna `uuid uuid not null unique`. Las filas existentes se rellenan con `gen_random_uuid()` en la misma migración, y las nuevas lo reciben al crearse.
- Los eventos del monolito que salen hacia otros servicios llevan `incidentUuid`. Los eventos internos entre módulos (`IncidentCreated`…) pueden seguir llevando el `Long`, y añaden el UUID solo los que lo necesiten para salir. El detalle lo decide Fernando en la spec de `incidents`.
- Con el DD-004 (incidencias normalizadas), **el UUID es el de la incidencia normalizada**. Cada reporte de un ciudadano tendrá su propio identificador, enlazado a ella.

**Datos que ya existen**

- **Auditoría:** se copian los registros de `audit_logs` al servicio una sola vez, con su `event_id`, para no perder la historia de la demo. El DD-003 decide si vale la pena o si se empieza de cero.
- **Catálogos urbanos:** no se copian, porque el servicio los vuelve a descargar.

### 7.4. Fallos, concurrencia y resiliencia

**Principio:** ninguna petición de un usuario espera a otro servicio propio. Lo que el monolito envía a otros servicios va por el registro de eventos, después del commit. Lo que un servicio necesita de fuera (Ayuntamiento, AEMET) lo trae en segundo plano y lo guarda.

| Situación | Qué pasa | Qué ve el usuario |
|---|---|---|
| Servicio de auditoría caído | La publicación queda incompleta y se reenvía | Nada. El panel de auditoría no carga y muestra un error con "Reintentar". Al volver, aparecen todos los registros |
| Servicio de datos externos caído | El contexto de la incidencia queda pendiente y se reenvía | La incidencia se crea. En el detalle, "contexto pendiente" |
| AEMET o Ayuntamiento caídos o lentos | El servicio de datos externos conserva los últimos datos buenos, con `quality = DEGRADED` y su fecha | El contexto indica que los datos son de una fecha anterior |
| Servicio de imágenes caído | Lo decide el DD-005 (es la única llamada externa en la petición del usuario) | — |
| Monolito caído | No se puede usar la aplicación. El panel de auditoría sigue leyendo lo que ya tiene | — |

**El patrón *outbox*, con los nombres del temario** **[Propuesta, validada el 1 de diciembre]**

- ***Transactional Outbox*:** el cambio de negocio y el evento pendiente se guardan en la misma transacción local. La tabla *outbox* es el registro de eventos de Spring Modulith (`event_publication`, ADR-0004), así que no hace falta una tabla nueva.
- ***Polling Publisher*:** el listener envía el evento después del commit y, si falla, el reenvío periódico (cada 15 s) lo vuelve a intentar. Es la variante del temario que consulta la tabla cada cierto tiempo, pero publicando por HTTP en vez de en un broker.
- ***Idempotent Consumer*:** cada receptor descarta los duplicados por `eventId`, porque la entrega es al menos una vez.
- **Consistencia eventual:** la auditoría y los indicadores del panel pueden ir unos segundos por detrás; lo que el usuario hace en el monolito nunca espera a otro servicio.

**Mecanismos comunes** **[Propuesta]**

**Librería común: Resilience4j.** El temario la usa para los cuatro mecanismos de resiliencia, y sus métricas salen solas por Actuator (DD-007). Así no escribimos a mano reintentos ni cortes de circuito en cada servicio. Va solo en los proyectos que llaman a otro servicio, el monolito y el servicio de datos externos; el de auditoría solo recibe, así que no la lleva. Necesita su ADR (sección 8) y comprobar qué versión funciona con Spring Boot 4 (H-4).

**Se comprometen dos mecanismos;** los otros dos se añaden solo si hacen falta:

| Mecanismo | Pregunta que responde | Dónde se aplica | Configuración de partida (propuesta) |
|---|---|---|---|
| ***Retry*** | ¿Repetimos la llamada que acaba de fallar? | Toda llamada HTTP saliente idempotente: entre servicios y a proveedores externos. **Excepción:** la escritura de adjuntos en el almacén de imágenes no se reintenta de forma automática. Hace un único intento del SDK por petición y, si el resultado es incierto, se consulta la operación; solo se reenvía el fichero con la misma clave cuando se confirma que el objeto no existe ([DD-005](DD-005-imagenes-en-servicio-externo.md), 7.4) | Como mucho 3 intentos, espera creciente (0,5 s y 1 s) con *jitter* del ±25 %, solo ante errores transitorios (ver abajo) |
| ***Circuit Breaker*** | ¿Conviene seguir llamando a algo que está fallando? | Cada servicio o proveedor al que se llama: auditoría y datos externos desde el monolito; Ayuntamiento y AEMET desde el servicio de datos externos (DD-002). Para el almacén de imágenes lo decide el DD-005, que propone empezar sin él y decidirlo con la medición | Ventana de 10 llamadas, abre con un 50 % de fallos a partir de 5 llamadas, 10 s abierto y 2 llamadas de prueba. Solo cuentan como fallo los errores de red, los tiempos de espera (también `408`), `429`, los 5xx y los `401` o `403` de la clave de servicio, que hacen fallar todos los envíos. Un evento rechazado por no ser válido (cualquier otro `4xx`, como `400` o `422`) no cuenta: va a la tabla de eventos fallidos, y así unos pocos eventos mal formados no cortan el envío de los buenos. Con el circuito abierto, la publicación queda pendiente y la recoge el reenvío periódico, sin martillear al servicio caído |
| ***Rate Limiter*** (condicionado) | ¿Cuántas llamadas admitimos por periodo? | Solo si la cuota de la AEMET lo exige: a la salida, hacia la AEMET (DD-002) | Lo decide y lo fija el DD-002 con la cuota real (su Q-4) |
| ***Bulkhead*** (condicionado) | ¿Cuántas llamadas simultáneas admitimos? | Solo si la medición del DD-005 lo pide: las subidas al almacén de imágenes, para que un almacén lento no ocupe todos los hilos de Tomcat | Semáforo; lo decide y lo fija el DD-005 con la medición |

El *Rate Limiter* a la entrada de nuestra API (por ejemplo, contra abusos en el inicio de sesión) queda fuera de esta iteración; se reconsidera al desplegar en AWS.

- **Tiempos de espera en las llamadas entre servicios** (RQ-04), configurables por variable de entorno y ajustados después con la medición:
  - **por intento:** 2 s para conectar y 5 s para leer la respuesta;
  - **por llamada:** como mucho **3 intentos** (el primero y dos reintentos), con esperas de 0,5 s y 1 s entre ellos, y un **plazo total de 15 s** que corta lo que quede, aunque falten intentos.

  Estas llamadas van siempre en segundo plano (desde el registro de eventos), nunca en la petición de un usuario, así que ese plazo no lo nota nadie.

  El cliente municipal que ya existe (`MunicipalSourceClient`, con 3 s y 5 s) no cambia: bajarlo exige probarlo antes con el servidor del Ayuntamiento (DD-002).
- **Qué reintenta el *Retry*:** solo las operaciones idempotentes, y solo ante:
  - errores de red;
  - respuestas 5xx;
  - `408`;
  - `429`, respetando la cabecera `Retry-After` si llega, sin pasar del plazo total.
- **Reenvío periódico:** si la llamada agota sus intentos, la publicación queda incompleta en el registro de eventos. Se vuelve a enviar con el reenvío periódico, por ejemplo **cada 15 s**, para las que llevan **más de 30 s** sin completarse. Así, con el receptor en pie, un evento llega en menos de 60 s aunque falle el primer envío, que es el SLO propuesto en el DD-007 y el DD-003. Hoy solo se reenvían al arrancar.
- **Errores de configuración:** un `401` o `403` por la clave de servicio no significa que el evento esté mal, sino que lo está la configuración. Se tratan como transitorios (la publicación queda incompleta) y disparan una alerta (DD-007). Así, una clave mal puesta no manda todos los eventos a la tabla de fallidos.
- **Fallos definitivos:** cualquier otro `4xx` (por ejemplo, `400` o `422`) significa que el evento no es válido y que repetirlo no lo va a arreglar.
  - **Qué se guarda:** el listener guarda el evento en la **tabla de eventos fallidos** del monolito, dentro de su propia transacción, para revisarlo a mano.
  - **Si guardar falla:** el listener lanza la excepción y la publicación sigue incompleta. El evento no se pierde.
  - **Si la publicación se reenvía:** la tabla es idempotente por `eventId`, así que no se duplica aunque el evento se procese dos veces.
  - **Cuándo se completa la publicación:** solo después de guardarlo. Así el reenvío periódico no lo reintenta sin fin.
  - **Qué va al log:** solo, con nivel `ERROR`, el `eventId`, el `type` y el código de error.
  - **Alerta:** la define el DD-007.
- **Cuánto se guardan los eventos en el monolito:** el sobre puede llevar textos de los usuarios (por ejemplo, el motivo de un cambio de estado). Para que no se queden en el monolito más de lo necesario (RGPD, 7.5):
  - **Eventos entregados:** se borran del registro de eventos en cuanto se completan (`spring.modulith.events.completion-mode=delete`). Hoy se marcan como completados y se quedan.
  - **Eventos fallidos:** se borran de su tabla cuando se reenvían con éxito después de corregir la causa. Los que nadie reenvía se borran a los **30 días** (propuesta), y en el log solo queda su `eventId`.
  - Esto no cambia lo que ya guardan las tablas propias de cada módulo (por ejemplo, el motivo en `status_changes`): su retención la decide su dueño.
- **Idempotencia:** todo receptor descarta duplicados por `eventId`. La auditoría ya lo hace con `event_id` único. El servicio de datos externos descarta duplicados por `eventId` (el detalle, en el DD-002), y el monolito guarda una sola foto del contexto por incidencia.
- **Orden:** no se garantiza. Cada evento lleva su `occurredAt`, y el panel de auditoría ordena por ese instante, no por el de llegada.
- **Salud:** cada servicio expone `/actuator/health`. Docker Compose lo usa para `depends_on: condition: service_healthy`. El detalle, en el DD-007.

### 7.5. Seguridad

- **Fronteras de confianza:**
  - Desde fuera solo se llega al frontend y, a través de él, a las rutas `/api` de cada servicio.
  - Las rutas `/internal/v1/...` solo se publican en la red interna de Docker (y en AWS, en la red privada).
  - Además, cada llamada interna lleva una clave de servicio en una cabecera, leída de una variable de entorno distinta por servicio.
- **Usuarios:**
  - `identity` sigue siendo el único que emite tokens, firmados con RS256 (6.3).
  - Cada servicio verifica la firma con la clave pública y comprueba el rol en el servicio, como hoy con `requireAnyRole`. No se usa Spring Security (ADR-0007).
- **Rol `AUDITOR`:** nuevo en `identity.Role`. Con `ADMIN`, es el único que lee la auditoría; `ADMIN` no hereda los demás roles (spec `identity/005`). El detalle, en el DD-003.
- **Secretos:** la clave privada del JWT, las claves de servicio, la clave de la API de la AEMET y las contraseñas de cada base de datos van en variables de entorno, nunca en el repositorio ni en los logs.
- **Datos personales:**
  - El servicio de datos externos guarda sobre todo datos públicos. Pero el UUID, la ubicación y la fecha de una incidencia se pueden vincular a la persona que la creó, así que se tratan como datos personales en el sentido del RGPD (Reglamento (UE) 2016/679). Se aplica su principio de minimización (artículo 5.1.c): se guardan lo justo y solo donde hacen falta. La retención la decide el DD-002, donde sigue abierta.
  - **Regla común para los logs, en todos los servicios:** no se escriben UUID de incidencias, ubicaciones, textos de los ciudadanos ni datos de personas. La correlación técnica es por `requestId` (una petición) y `eventId` (un evento). Para seguir una incidencia concreta, se buscan sus `eventId` en la auditoría, que es el sitio autorizado para relacionarlos con su UUID.
  - La auditoría guarda ids de usuario y acciones, solo para `AUDITOR` y `ADMIN`. Su retención se decide en el DD-003.

### 7.6. Operación y despliegue

**Organización del repositorio** **[Propuesta]**

- El monolito sigue en la raíz.
- Cada servicio nuevo es un proyecto Spring Boot independiente (Java 17, Spring Boot 4, su `pom.xml`, su `mvnw` y su `Dockerfile`) en `services/audit/` y `services/external-data/`.
- Mismo lenguaje y mismas convenciones que el monolito: el equipo ya las conoce.
- Las pocas piezas comunes (manejador de ProblemDetail, cursor y verificación del JWT) se copian en cada servicio en vez de crear una librería compartida. Son pocas clases, y una librería obligaría a versionarla y publicarla. La excepción que estudia el DD-002 (su Q-3) es la geometría de ADR-0006, que no se debe reimplementar.
- El CI ejecuta los tests de cada servicio solo si cambian sus ficheros.

**Docker Compose propuesto**

| Contenedor | Perfil | Qué ve |
|---|---|---|
| `postgres` (base de datos del monolito) | siempre | — |
| `audit-db` (base de datos de la auditoría) | `app` | — |
| `external-data-db` (base de datos de los datos externos) | `app` | — |
| `mailpit` | siempre | — |
| `backend` (monolito) | `app` | Su base de datos, SMTP, y las rutas internas de los dos servicios |
| `audit-service` | `app` | Su base de datos |
| `external-data-service` | `app` | Su base de datos, Datos Abiertos y la AEMET |
| `frontend` (nginx) | `app` | Sirve la web compilada y reparte `/api` al monolito y `/audit/api` a la auditoría. El DD-002 no añade rutas públicas al servicio de datos externos; si algún día las tuviera, irían bajo `/external-data/api` |
| Prometheus y Grafana | `observability` | Las métricas de los tres (DD-007) |

**AWS (al final, N2):**

- Cada contenedor pasa tal cual.
- Cada base de datos, en su propia instancia gestionada o contenedor.
- Las rutas, en el mismo nginx o en las reglas del balanceador.
- El coste y el servicio concreto (ECS, una sola máquina con Compose…) se deciden cuando toque, con su ADR.

**Reversión:** mientras dura la transición (sección 9), una propiedad por servicio (`urbanpulse.audit.mode=local|remote`, `urbanpulse.context.mode=local|remote`) permite volver al comportamiento de `v0.1.0` sin desplegar código nuevo.

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Monolito para el núcleo más dos servicios (datos externos y auditoría) | Cumple el enunciado sin partir lo que funciona | Tres proyectos que construir, probar y desplegar | Sí: [ADR-0022](../architecture/adrs/0022-separar-auditoria-y-datos-externos-en-servicios.md), que sustituye en parte el ADR-0003 |
| HTTP enviado desde el registro de eventos (*outbox*) para lo que no puede perderse; HTTP directo para las consultas | Sin piezas nuevas; no se pierden registros | Entrega al menos una vez; retraso mientras el receptor está caído | Sí: [ADR-0023](../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md), comunicación entre servicios. Amplía el ADR-0004 |
| Sobre común de eventos con `eventId`, `type`, `version` e `incidentUuid` | Un solo formato que entienden todos | Hay que versionarlo | Va en el [ADR-0023](../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md), el de comunicación |
| UUID como columna nueva; el `Long` sigue en las URL | Cambio pequeño y reversible | Dos identificadores que convivir | Sí: [ADR-0018](../architecture/adrs/0018-uuid-estable-de-la-incidencia-junto-al-id-numerico.md), identificador de la incidencia (Fernando) |
| JWT firmado con RS256; los servicios solo tienen la clave pública | Un servicio no puede fabricar tokens | Generar y guardar un par de claves | Sí: [ADR-0024](../architecture/adrs/0024-firmar-los-tokens-con-rs256.md), que modifica el ADR-0001 |
| Una base de datos por servicio, cada una en su propio contenedor PostgreSQL (validado por el profesor) | Independencia de datos real: si cae una base de datos, las demás siguen | Tres contenedores de base de datos en local y más coste en AWS | Va en el [ADR-0022](../architecture/adrs/0022-separar-auditoria-y-datos-externos-en-servicios.md), el de servicios |
| Foto del contexto guardada en el monolito | El detalle y los filtros no dependen del servicio | El dato se duplica (a propósito) | Sí: revisa el ADR-0015 |
| Resiliencia común con Resilience4j (*Retry* con *jitter* y *Circuit Breaker*; *Rate Limiter* y *Bulkhead* solo si la cuota o la medición los piden), tiempos de espera y reenvío periódico | Mecanismos probados y con métricas, sin escribirlos a mano en cada servicio | Una librería nueva en los dos proyectos que llaman a otros servicios (monolito y datos externos) y su configuración | Sí: [ADR-0025](../architecture/adrs/0025-resiliencia-comun-con-resilience4j.md), resiliencia |
| Todas las lecturas masivas paginadas; los catálogos cerrados, sin paginar y con tamaño máximo documentado | Cumple el requisito sin cambiar contratos que funcionan | Hay que vigilar que los catálogos sigan siendo pequeños | No (convención de ADR-0008) |
| nginx en el contenedor del frontend, en lugar de `vite preview` | Un solo origen y un servidor apto para producción | Una configuración de nginx que mantener | Va en el [ADR-0022](../architecture/adrs/0022-separar-auditoria-y-datos-externos-en-servicios.md), el de servicios |
| Cabecera `Idempotency-Key` común para las operaciones del usuario que se pueden repetir | Una sola forma de reintentar sin duplicar, en todos los DD | El servidor guarda la clave y la respuesta durante un tiempo | Sí: [ADR-0026](../architecture/adrs/0026-repetir-operaciones-con-idempotency-key.md), que complementa el ADR-0008 (un ADR aceptado no se reescribe) |

Los ADR derivados se escribieron después de la validación del 1 de diciembre (ADR-0022 a ADR-0026, y el ADR-0018 del UUID), y cada uno enlaza a este DD. Están en `proposed` hasta que los aprueben dos personas. Falta el de la foto del contexto, que revisa el ADR-0015.

## 9. Plan de implementación y migración

El orden respeta las etapas del [reparto](../reparto.md): primero se termina la primera versión (etapa 2) y después se construye esto (etapa 4). Cada paso es una spec con su plan y su PR, como hasta ahora.

1. **Base común (Nacho).** Los ADR de la sección 8. El JWT con RS256 y el rol `AUDITOR` en `identity`. El reenvío periódico del registro de eventos, la tabla de eventos fallidos y la configuración común de Resilience4j. Docker Compose con una base de datos por servicio y nginx en el frontend.
2. **UUID de la incidencia (Fernando).** Migración, campo `uuid` en la API y en los eventos que salen. **Va primero entre los servicios**, porque los dos lo usan.
3. **Servicio de auditoría (José), en paralelo con el anterior:**
   1. El servicio recibe los eventos (`POST /internal/v1/audit-events`) y el monolito se los envía, **sin dejar todavía de guardarlos en local**. Se comparan los dos durante unos días de pruebas.
   2. El panel lee del servicio (`/audit/api/v1/audit-events`) y se retira `GET /api/v1/audit-logs` del monolito.
   3. Se retira la tabla local con una migración nueva, nunca editando la antigua.
4. **Servicio de datos externos (Juanjo), con el mismo esquema:**
   1. El servicio importa catálogos y meteorología.
   2. El monolito pide el contexto al servicio en vez de calcularlo.
   3. Se retiran los catálogos locales.
5. **Pruebas de resiliencia (todos, con el DD-007):** las de la sección 10, con cada servicio caído.

**Dependencias:** el paso 2 desbloquea los pasos 3 y 4. El paso 1 desbloquea la autenticación del panel de auditoría.

**Impacto en versiones anteriores:**

- Las URL y los ids actuales no cambian.
- Los tokens emitidos antes del cambio a RS256 dejan de valer: como mucho, una hora de sesión.
- Los catálogos (`categories`, `departments`, `districts`) no cambian: siguen sin paginar (Q-3).

**Reversión:** con `mode=local` en cada propiedad de la transición, mientras exista la tabla local.

## 10. Estrategia de verificación y evaluación

| Requisito | Prueba / experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| RF-01, RF-02 | Test de integración de cada servicio con su base de datos (Testcontainers) | CI | Verde | Test en el CI |
| RQ-01 | Crear una incidencia, gestionarla y buscar su UUID en los tres servicios | Docker Compose local | Aparece en los tres | Test de extremo a extremo o prueba manual con capturas |
| RQ-02 | Parar la auditoría (`docker compose stop audit-service`), hacer N cambios, arrancarla | Docker Compose local y datos de la demo | Las N acciones llegan; `eventId` distintos = N; ninguna petición del usuario falla | Script y su salida; test de integración del listener con el receptor simulado |
| RQ-03 | Parar el servicio de datos externos y crear incidencias; simular la caída de la AEMET | Docker Compose local | Todas responden `201`; el contexto se completa al volver | Script y su salida |
| RQ-04 | Receptor lento simulado (responde a los 10 s) | Test de integración | Cada intento se corta a los 5 s de lectura; como mucho 3 intentos; la llamada termina antes de 15 s en total; la petición del usuario no espera | Test |
| RQ-04 | Receptor que responde `429` con `Retry-After` | Test de integración | Se reintenta tras la espera indicada, sin pasar del plazo total | Test |
| RQ-02 | Receptor que falla 5 veces seguidas | Test de integración | El *Circuit Breaker* se abre, las siguientes llamadas fallan al momento sin llegar al receptor, las publicaciones quedan pendientes y se entregan al cerrarse el circuito. Cinco eventos rechazados con `422` no lo abren | Test y métricas de Resilience4j |
| RQ-02 | Receptor que responde `400` | Test de integración | El evento queda en la tabla de fallidos y la publicación se completa; en el log solo `eventId`, `type` y código | Test |
| RQ-02 | Receptor que responde `400` y falla el guardado en la tabla de fallidos | Test de integración | La publicación sigue incompleta y el evento no se pierde | Test |
| RQ-02 | Receptor que responde `401` (clave de servicio errónea) | Test de integración | La publicación sigue incompleta y salta la alerta; nada va a la tabla de fallidos | Test |
| RQ-05 | Revisión de cada contrato OpenAPI | CI | Ninguna lectura masiva sin `pageToken`; los catálogos cerrados, con su tamaño máximo documentado | Prueba de contrato |
| Rendimiento | k6 sobre la creación de incidencias, con y sin los servicios en pie | Máquina de medición (DD-007) | Mismo p95 con el servicio caído (umbral en el DD-007) | Informe de k6 |

**Qué solo se puede validar en la nube:** la latencia de red real entre servicios y el comportamiento del balanceador. En local medimos la lógica y la resiliencia. Las cifras de latencia de AWS serán otras y se medirán al desplegar.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | Si el listener que envía por HTTP lanza una excepción, Spring Modulith deja la publicación incompleta y se puede reenviar con un reenvío periódico | Si no, el *outbox* hay que hacerlo a mano | Prueba de concepto en el paso 1 (Nacho) |
| H-2 | Hipótesis | La foto del contexto guardada en el monolito basta para el detalle, la bandeja y el panel | Si no, el panel llamaría al servicio en la petición | Revisarlo con el DD-002 y el DD-006 (Juanjo, Javi) |
| H-4 | Hipótesis | Hay una versión de Resilience4j que funciona con Spring Boot 4 (el temario usa `resilience4j-spring-boot3`) | Si no, los reintentos se hacen con `@Retryable` y el límite de concurrencia con `@ConcurrencyLimit` de Spring Framework 7, sin librerías nuevas. Se pierde el *Circuit Breaker*: el reenvío periódico del registro de eventos cubre su papel en las llamadas entre servicios | Prueba de concepto en el paso 1 (Nacho) |
| R-1 | Riesgo | Plazo: tres proyectos, cinco personas y la primera versión aún sin terminar | Llegar a la entrega final (principios de enero) sin un servicio terminado | Orden de la sección 9 y transición con `mode=local`, para entregar aunque un servicio no esté completo |
| R-2 | Riesgo | Duplicados por la entrega al menos una vez | Registros de auditoría repetidos | Idempotencia por `eventId` en todos los receptores, con test |
| R-3 | Riesgo | Se copian piezas comunes en tres proyectos | Que diverjan (por ejemplo, el formato de errores) | Prueba de contrato en cada servicio y revisión cruzada |
| R-4 | Riesgo | Más tiempo de CI con tres proyectos | PR más lentas | Ejecutar cada proyecto solo si cambian sus ficheros |
| Q-5 | Pregunta (equipo) | ¿Qué condiciones tiene la cuenta de AWS que vamos a usar (créditos, instancias gratuitas)? | Cambia cuántas instancias de base de datos podemos tener | Antes del despliegue (Nacho) |

## 12. Revisión y resultado

- **Comentarios de revisión (PR #189):**
  - José aprobó el contrato de la auditoría (7.2). En una segunda revisión pidió sustituir `vite preview` por nginx, actualizar las fechas, añadir un glosario y citar el RGPD.
  - Juanjo pidió tres aclaraciones del contrato común:
    - el `429` como error transitorio, y que el guardado del fallo y la publicación sean atómicos;
    - distinguir el tiempo de espera por intento del plazo total;
    - una sola regla para el UUID en los logs.
  - Juanjo aprobó tras la primera ronda de cambios. José, al cerrar el DD-003 (PR #222), pidió llevar al DD-001 el borrado de los eventos entregados y de los fallidos.
- **Problemas resueltos en la revisión:**
  - **Coherencia con los demás DD (30/11):** el reenvío periódico pasa a cada 15 s para lo que lleva más de 30 s pendiente, para cumplir el SLO de entrega en menos de 60 s del DD-007 y el DD-003. La pregunta sobre la base de datos independiente (antes Q-2) queda solo en el DD-002 (Q-9), para no repetirla.
  - **H-3** (¿sirve el *proxy* de `vite preview` para un solo origen?) ya no aplica: nginx en el contenedor del frontend (6.4 B).
  - **429 y fallos definitivos:** `408` y `429` son transitorios; `401` y `403` por la clave de servicio, errores de configuración con alerta; el resto de `4xx`, a la tabla de eventos fallidos de forma segura (7.4).
  - **Tiempos de espera:** 2 s y 5 s por intento, 3 intentos y 15 s de plazo total; el cliente municipal mantiene sus 3 s y 5 s (7.4).
  - **UUID en los logs:** no se escribe. Correlación por `requestId` y `eventId` (7.5).
  - **Retención en el monolito:** los eventos entregados se borran del registro y los fallidos, al reenviarse o a los 30 días (7.4).
  - **Rutas del servicio de datos externos:** el DD-002 no añade rutas públicas, así que nginx solo reparte `/api` y `/audit/api` (7.6).
- **Validación del profesor (sesión del 1 de diciembre de 2026):**
  - **Q-1, comunicación:** HTTP con *outbox* le vale. Se mantiene 6.1 C; no hace falta broker.
  - **Base de datos independiente** (Q-9 del DD-002, antes Q-2 de este DD): **un contenedor para cada base de datos**, no una base lógica en un servidor compartido. Cambian 7.3, 7.6 y la sección 8.
  - **Entrega final:** a principios de enero, sin entregas intermedias.
  - Además, comentó que bastaba con un DD general. Se mantienen los siete, uno por decisión importante.
  - El resto de preguntas abiertas las decide el equipo.
- **Temario nuevo (3 de diciembre):** con los documentos de *Transactional Outbox*, arquitecturas orientadas a eventos, gRPC, cachés y resiliencia, el DD-001 nombra el patrón *outbox* con los términos del temario, añade gRPC como alternativa descartada (6.1 D) y adopta Resilience4j como librería común de resiliencia (7.4): *Retry* y *Circuit Breaker* comprometidos; *Rate Limiter* y *Bulkhead* solo si la cuota de la AEMET o la medición del DD-005 los piden. Las cachés solo se añaden si una medición lo justifica (DD-007).
- **Decididas por el equipo después de la validación (1 de diciembre):**
  - **Q-3, paginación de catálogos:** los catálogos cerrados (categorías, departamentos y distritos) no se paginan; se documenta su tamaño máximo. El requisito se refiere a las lecturas masivas (7.2).
  - **Q-4, UUID en las URL:** no. El UUID va en los contratos entre servicios y en las respuestas, y las URL siguen con el id numérico (6.2 A).
  - Sigue abierta la Q-5 (condiciones de la cuenta de AWS), que se resuelve antes del despliegue.
- **Resolución:** revisado por el equipo y validado en la sesión del 1 de diciembre, con los cambios anteriores.
- **Decisiones registradas:** ninguna todavía. ADR previstos en la sección 8.
- **Diferencias observadas tras implementar:** —

## Checklist de aprobación

- [x] Problema y alcance delimitados.
- [x] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [x] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [x] Diagramas, datos y contratos coherentes.
- [x] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [x] Criterios de aceptación verificables y plan de pruebas reproducible.
- [x] Riesgos y cuestiones abiertas explícitos.
- [x] Revisión técnica realizada; ADR enlazados cuando corresponde (los de la sección 8 se escriben ahora, tras la validación del 1 de diciembre).
