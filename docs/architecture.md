# Arquitectura

Cómo está construido UrbanPulse y por qué. El **qué** está en el modelo C4 (`docs/architecture/workspace.dsl`), y el **por qué** de cada decisión, en los [ADR](architecture/adrs/README.md). Este documento es el resumen para leerlo de una vez: si algo cambia, mandan el modelo y los ADR.

## Principio

El proyecto busca **la solución más sencilla que cumpla los atributos de calidad medidos**. El núcleo es un **monolito modular** Spring Boot con su base PostgreSQL y fronteras verificadas. Auditoría y datos externos son procesos con bases independientes (ADR-0022); la comunicación HTTP sale del registro durable de eventos, sin broker. Solo hay dos cachés, cada una en la memoria de su proceso: la del tiempo en cada estado, en el servicio de auditoría (60 s, ADR-0032), y la de los indicadores del panel, en el monolito (30 s, ADR-0033). Una tecnología nueva necesita un ADR aprobado.

## Visión general

```mermaid
flowchart LR
    ciudadano([Ciudadano])
    personal([Operador, técnico,<br/>administrador y auditor])

    subgraph UrbanPulse
        web["Aplicación web<br/>React + TypeScript + Vite, Leaflet"]
        api["Backend API<br/>Spring Boot 4, Java 17"]
        db[("PostgreSQL 16")]
        objects[("Adjuntos nuevos<br/>almacén de objetos (S3)")]
        files[("Adjuntos anteriores<br/>sistema de ficheros")]
    end

    datos["Datos abiertos<br/>Ayuntamiento de Málaga"]
    smtp["Servidor de correo<br/>(Mailpit en local)"]
    osm["Teselas de<br/>OpenStreetMap"]

    ciudadano --> web
    personal --> web
    web -- "REST /api/v1 (JSON, JWT)" --> api
    web -- "REST /audit/api (JSON, JWT)" --> audit
    web -. mapas .-> osm
    api --> db
    api --> objects
    api --> files
    api -- "eventos de auditoría (HTTP)" --> audit["Servicio de auditoría<br/>Spring Boot 4, Java 17"]
    audit --> auditdb[("PostgreSQL 16<br/>auditoría")]
    api -- "resolución HTTP desde outbox" --> external["Servicio de datos externos<br/>ingesta y resolución idempotente"]
    external --> externaldb[("PostgreSQL 16<br/>datos externos")]
    external -- "refresco municipal programado" --> datos
    external -- "observaciones horarias" --> aemet["AEMET OpenData"]
    api -- SMTP --> smtp
```

| Contenedor | Tecnología | Responsabilidad | ADR |
|---|---|---|---|
| Aplicación web | React 19, TypeScript, Vite, `react-router`, Leaflet | Interfaz mobile-first para todos los roles. Solo pinta y envía datos: las reglas están en el backend | 0012 |
| Backend API | Spring Boot 4 (Java 17), Spring Modulith | API REST, reglas de negocio, máquina de estados, permisos y tareas programadas | 0001, 0003 |
| Base de datos | PostgreSQL 16, esquema con Flyway | Todas las entidades y el registro de eventos | 0005 |
| Adjuntos | Almacén de objetos privado compatible con S3 (SeaweedFS en local, Amazon S3 en el despliegue), detrás del puerto `AttachmentStorage`. Los anteriores siguen en el sistema de ficheros | Fotos y vídeos de las incidencias, fuera de la base de datos | 0031 |
| Datos abiertos de Málaga | GeoJSON por HTTP | Barrios, distritos y paradas de la EMT | 0006 |
| Correo | SMTP (Spring Mail); Mailpit en local | Segundo canal de las notificaciones | 0013 |
| Servicio de auditoría | Spring Boot 4 (Java 17), con su propia base PostgreSQL 16 | Guarda una copia de cada acción auditada, en un registro que no se modifica. El auditor y el administrador la consultan con su token: la historia de cada incidencia y los indicadores | 0020, 0022 |
| Servicio de datos externos | Spring Boot 4 (Java 17), PostgreSQL 16 propio | Catálogos municipales versionados, ingesta AEMET, refresco, recibos idempotentes y resolución desde copias locales. El monolito conserva foto/selección y referencias históricas (specs urbancontext/013–014) | 0017, 0022, 0023, 0025, 0027, 0034 |

La `v0.1.0` dejó fuera el servicio meteorológico, la dirección normalizada y cualquier predicción o modelo. En la entrega final (`v1.0.0`), la meteorología llega con el servicio de datos externos (DD-002) y la dirección normalizada sale del callejero municipal, sin geocodificador externo (RF04, #335); las predicciones, los modelos y el RAG quedan fuera de alcance (lo que el enunciado marca en rojo, decisión del profesor del 2026-12-15), y RF20 y RF25 se quedan en lo que ya hay, sin modelos. En el C4, lo que todavía no existe lleva el tag `Futuro`.

## Backend: módulos por dominio

El código del backend se organiza por dominio, no por capas (ADR-0003). Cada módulo es un paquete de `com.urbanpulse.backend`, y cada bloque del equipo es dueño del suyo:

| Módulo | Bloque | Responsabilidad | RF | API pública (paquete raíz) |
|---|---|---|---|---|
| `identity` | P1 | Usuarios, registro y login con JWT, roles, categorías, departamentos y registro de auditoría | RF01, RF02, RF18, RF19 | `CurrentUserService`, `CatalogService`, `UserDirectory`, `Role` |
| `incidents` | P2 | Incidencias, localización, adjuntos y comentarios | RF03–RF06, RF13 | `IncidentService`, `AttachmentService`, `CommentService`; eventos `IncidentCreated` y `CommentAdded` |
| `lifecycle` | P3 | Cambios de estado, asignación, prioridad, avisos en la app y por correo, y cierre automático por plazo ([mapa del módulo](specs/lifecycle/README.md)) | RF09–RF12, RF14 | `StatusChangeService`, `AssignmentService`, `PriorityService`, `NotificationService`; eventos `IncidentStatusChanged` e `InformationRequested` |
| `search` | P4 | Búsqueda y filtros del personal, mapa, duplicados, estadísticas y análisis zonal | RF07, RF08, RF15–RF17 | `IncidentMapService`, `StaffIncidentInboxService`, `DuplicateSearchService`, `DuplicateDetectionService` |
| `urbancontext` | P5 | Barrio, distrito y activos cercanos de cada incidencia, a partir de los datos abiertos, con degradación controlada | RF21–RF24, RF26 | `UrbanContextService`, `UrbanContextOperatorService` |
| `shared` | P1 | Lo común: errores (`DomainException` y ProblemDetail), paginación por cursor, utilidades geo, el evento `AuditableAction` y el canal de entrega a los servicios (`shared.delivery`, spec `shared/004`) | — | — |

**Reglas de las fronteras:**
- **API pública:** la de un módulo es su paquete raíz. Los subpaquetes (`web/`, `domain/`…) son internos.
- **Entidades:** cada módulo es dueño de las suyas. Otro módulo las usa solo a través de la fachada del dueño, nunca con su repositorio. Entre módulos se referencian por id, sin relaciones JPA.
- **Verificación:** `ModularityTests` (Spring Modulith) lo comprueba en cada build y falla si un módulo usa clases internas de otro o si aparece un ciclo.

```mermaid
flowchart LR
    incidents["incidents (P2)"] --> identity["identity (P1)"]
    lifecycle["lifecycle (P3)"] --> incidents
    lifecycle --> identity
    search["search (P4)"] --> incidents
    search --> identity
    search -. "solo lo que permiten ADR-0019 y ADR-0035" .-> lifecycle
    search -. "solo UrbanContextService (ADR-0015)" .-> urbancontext
    urbancontext["urbancontext (P5)"] -. "solo sus eventos" .-> incidents
    urbancontext --> identity
```

### Comunicación entre módulos

- **Llamadas síncronas** a la fachada de otro módulo, cuando la petición necesita la respuesta. Por ejemplo, `lifecycle` le pide a `incidents` que cambie el estado con bloqueo de fila.
- **Eventos de dominio** cuando el trabajo no debe bloquear la petición (ADR-0004). Se publican dentro de la transacción de la acción y se consumen después del commit, en otro hilo (`@ApplicationModuleListener`):

| Evento | Publica | Consume | Para qué |
|---|---|---|---|
| `IncidentCreated` | `incidents` | `urbancontext` y `search` | Calcular el contexto urbano (RF26) y buscar candidatos a duplicado (RF16) sin retrasar el alta |
| `IncidentStatusChanged` | `lifecycle` | `lifecycle` (avisos) | Avisar al ciudadano del cambio de estado |
| `InformationRequested` | `lifecycle` | `lifecycle` (avisos) | Avisar al ciudadano de que le piden información |
| `IncidentAssigned` | `lifecycle` | `lifecycle` (avisos) | Avisar al departamento, al técnico o al equipo asignados |
| `IncidentPriorityChanged` | `lifecycle` | — (lo escuchará `search` para el panel, DD-006) | Mantener los indicadores del panel sin consultar `lifecycle` |
| `CommentAdded` | `incidents` | `lifecycle` (avisos) | Avisar al operador cuando el ciudadano responde |
| `AuditableAction` | cualquier módulo | `identity` | Guardar la entrada en el registro de auditoría (RF18), con la incidencia y los estados si los trae (spec `shared/005`), y enviarla al servicio de auditoría en modo `remote` (spec `lifecycle/022`) |

**Garantías de los eventos:**
- El registro JDBC de Spring Modulith guarda cada evento con la transacción que lo publica. Si un consumidor falla o la aplicación se para, el evento se reenvía al arrancar.
- Como la entrega es **al menos una vez**, todos los consumidores son idempotentes (por ejemplo, con claves únicas por evento).

### Tareas programadas

- **Cierre automático** (`lifecycle`): cada día cierra las incidencias que llevan N días resueltas sin reabrir. El actor del cambio es nulo, que significa "Sistema".
- **Importación de catálogos** (`urbancontext`): descarga diaria de los datos abiertos. Está desactivada por defecto ([deployment.md](deployment.md)).
- **Conciliación de adjuntos** (`incidents`): caduca las subidas reservadas que no terminaron y borra los ficheros sin fila (ADR-0028).
- **Correos atascados** (`lifecycle`): marca `FAILED` los correos que llevan demasiado tiempo en `SENDING`, sin reenviarlos.
- **Métricas del registro de eventos** (`shared`): cuenta las publicaciones pendientes para Prometheus (ADR-0027).

## Ciclo de vida de una incidencia

```mermaid
stateDiagram-v2
    [*] --> REPORTED: el ciudadano la crea
    REPORTED --> VALIDATED: validar
    REPORTED --> REJECTED: rechazar
    REPORTED --> REPORTED: pedir información
    VALIDATED --> ASSIGNED: asignar a un departamento
    VALIDATED --> REJECTED: rechazar
    ASSIGNED --> REJECTED: rechazar, si nunca se resolvió
    ASSIGNED --> ASSIGNED: reasignar a otro departamento
    ASSIGNED --> IN_PROGRESS: el técnico empieza
    IN_PROGRESS --> RESOLVED: el técnico resuelve
    IN_PROGRESS --> ASSIGNED: reasignar en curso, o el técnico la devuelve
    RESOLVED --> CLOSED: cerrar, o pasa el plazo
    RESOLVED --> REOPENED: reabrir
    REOPENED --> ASSIGNED: reasignar
    REJECTED --> [*]
    CLOSED --> [*]
```

- **Transición no permitida:** la API responde `409 INVALID_STATUS_TRANSITION`.
- **Historial:** cada cambio queda en él con su actor y su motivo, y también en la auditoría.
- **Cambios simultáneos:** se serializan con un bloqueo de fila. Si otra persona la tiene bloqueada demasiado tiempo, responde `409 INCIDENT_LOCKED`.

## Datos

- **Esquema con Flyway** (ADR-0005): una migración nueva por cambio, con el nombre del módulo. Hibernate solo valida (`ddl-auto: validate`).
- **Tablas por módulo:**
  - `identity`: `users`, `categories`, `departments`, `user_departments`, `teams`, `team_members`, `audit_logs`;
  - `incidents`: `incidents`, `attachments`, `comments`;
  - `lifecycle`: `status_changes`, `assignments`, `priority_changes`, `priority_suggestions`, `auto_close_deadlines`, `notifications`, `notification_preferences`;
  - `search`: `duplicate_candidates`;
  - `urbancontext`: `urban_areas`, `urban_assets`, `urban_source_states`, `urban_contexts`, `external_observations`;
  - comunes: `event_publication`, el registro de eventos (cada publicación se borra al completarse), y `failed_events`, los eventos que un servicio rechazó (spec `shared/004`).
- **Sin claves ajenas entre módulos:** cada módulo guarda el id del otro como un número.
- **`audit_logs` solo admite añadir filas:** un trigger rechaza `UPDATE` y `DELETE`.
- **Geometría en la aplicación** (ADR-0006): Haversine y punto en polígono en Java (`shared.geo`), sin PostGIS. Con los volúmenes de Málaga basta.

## API

Convenciones de ADR-0008:
- Rutas bajo `/api/v1`. Las acciones van como `POST /incidents/{id}:validate`.
- Una creación responde `201` con la cabecera `Location`. Los listados se paginan por cursor (`pageSize`, `pageToken` y `nextPageToken`).
- Las fechas son `Instant` en UTC, y la unidad va en el nombre del campo (`accuracyMeters`).
- **Errores siempre en ProblemDetail**, con `code` y `requestId`. Los clientes deciden qué mostrar por el `code`, nunca por el texto.
- **Trazabilidad:** cada respuesta lleva la cabecera `X-Request-ID`, y cada línea de log, su identificador.
- **Contrato:** la instantánea está en `docs/api/openapi.json`. `OpenApiContractTest` falla si la API cambia sin actualizarla, y el frontend genera sus tipos desde ella.

## Seguridad

- **Autenticación** (ADR-0001): JWT firmado a mano con `jjwt` (1 hora) y contraseñas con BCrypt (`spring-security-crypto`), sin el framework completo de Spring Security. ADR-0007, que lo proponía, está rechazado para la v1.
- **Autorización:** cada acción protegida exige su rol en el servicio, con `CurrentUserService.requireAnyRole(...)`. Sin token responde `401`, y con un rol que no toca, `403 FORBIDDEN`. `ADMIN` no hereda los permisos de los demás roles.
- **Roles:** `CITIZEN` (cualquiera que se registra), `OPERATOR`, `TECHNICIAN`, `ADMIN` y `AUDITOR`, que solo lee la auditoría (ADR-0021, spec `identity/013`). Ningún rol hereda los permisos de otro.
- **Secretos:** solo en variables de entorno, nunca en el repositorio ni en los logs. Los logs tampoco llevan datos personales como el correo.

## Frontend

Aplicación web mobile-first en `frontend/` (ADR-0012), diseñada para 360 px y adaptada al ordenador.

- **Sesión:** el token se guarda en `sessionStorage`, y la sesión caduca con él.
- **Navegación:** `react-router`, con una ruta por pantalla y los roles que pueden verla (`src/app/access.ts`). La navegación superior cambia según el rol.
- **Cliente de la API:** tipos generados desde el contrato, el token en cada petición y errores tipados con su `code`.
- **Mapas:** Leaflet con teselas de OpenStreetMap.
- **Estilo:** la guía visual de `docs/frontend/guia-visual/`, con una sola paleta (`tokens.css`) y un solo componente de cada cosa (`src/ui/`).
- **Organización:** cada bloque tiene sus pantallas en `src/features/<módulo>/`. Detalle en `frontend/README.md`.

## Atributos de calidad

| Atributo | Cómo se cubre |
|---|---|
| Disponibilidad del alta (RF26) | El contexto urbano y los avisos se calculan por eventos, después del commit. Si los datos abiertos no responden, la incidencia se crea igual |
| Integridad | Máquina de estados en el backend, bloqueo de fila en los cambios de estado y consumidores idempotentes |
| Trazabilidad (RF18) | Historial de estados y prioridad, registro de auditoría de solo añadir y `X-Request-ID` en cada log |
| Seguridad | JWT, rol comprobado en cada acción de servicio, BCrypt, secretos fuera del repositorio |
| Mantenibilidad | Módulos con fronteras verificadas (`ModularityTests`), contrato de la API comprobado y ADR para cada decisión costosa |
| Usabilidad en el móvil | Diseño para 360 px, todo lo que se toca mide al menos 48 px, errores anunciados con `aria-live` |
| Calidad continua | CI en cada PR: tests del backend con PostgreSQL real (Testcontainers), lint, build y tests del frontend |

## Modelo C4 y decisiones

- **Modelo C4:** [`architecture/workspace.dsl`](architecture/workspace.dsl), en Structurizr (ADR-0002). Tiene las vistas de contexto, contenedores y componentes, y las de la versión preliminar. Cómo verlo: [`architecture/README.md`](architecture/README.md).
- **Decisiones:** índice de ADR en [`architecture/adrs/README.md`](architecture/adrs/README.md).

| ADR | Decisión |
|---|---|
| 0001 | Monolito Spring Boot + PostgreSQL, JWT manual |
| 0002 | Arquitectura como código: C4 en Structurizr y ADR en Markdown |
| 0003 | Monolito modular por dominio, verificado con Spring Modulith |
| 0004 | Eventos de dominio en proceso, con registro JDBC |
| 0005 | Esquema con Flyway y `ddl-auto: validate` |
| 0006 | Cálculo geoespacial en la aplicación, sin PostGIS |
| 0007 | Spring Security: rechazado para la v1 |
| 0008 | Convenciones de la API REST y contrato OpenAPI |
| 0009 | Cliente React Native: sustituido por 0012 |
| 0010 | Adjuntos en disco detrás de un puerto: sustituido por 0031 |
| 0011 | Estrategia de pruebas e integración continua |
| 0012 | Cliente web React + TypeScript con Leaflet |
| 0013 | Correo como segundo canal de notificaciones |
| 0014 | `search` consulta las asignaciones de `lifecycle` para filtrar por departamento: sustituido por 0019 |
| 0015 | `search` consulta `UrbanContextService` para listar distritos y filtrar lotes acotados por distrito |
| 0016 | RF08 devuelve puntos limitados y `truncated`, sin cursor ni COUNT; los demás listados conservan ADR-0008 |
| 0017 | Observaciones AEMET históricas elegibles, con procedencia temporal (aceptado) |
| 0018 | UUID estable de la incidencia junto al id numérico |
| 0019 | Lo que `search` puede usar de `lifecycle` para el panel de operación |
| 0020 | Servicio de auditoría con su propia base de datos, alimentado desde el registro de eventos |
| 0021 | Rol `AUDITOR`, de solo lectura de la auditoría |
| 0022 | Servicios de auditoría y de datos externos, una base de datos por servicio y nginx para la web |
| 0023 | Comunicación con los servicios por HTTP desde el registro de eventos, con un sobre común |
| 0024 | Tokens firmados con RS256 y verificados con la clave pública |
| 0025 | Resiliencia común con Resilience4j |
| 0026 | Cabecera `Idempotency-Key` para repetir sin duplicar |
| 0027 | Observabilidad con Actuator, Micrometer, Prometheus y Grafana, y medición con k6 |
| 0028 | Subida de adjuntos con reserva, idempotencia por fichero y conciliación |
| 0029 | Reporte del ciudadano separado de la incidencia operativa |
| 0031 | Adjuntos en un almacén de objetos privado compatible con S3 |
| 0032 | Caché en memoria para el tiempo en cada estado, en el servicio de auditoría |
| 0033 | Indicadores del panel guardados 30 s en la memoria de la aplicación |
| 0034 | Implementación geo equivalente por proceso; amplía 0006 sin reescribirlo |
