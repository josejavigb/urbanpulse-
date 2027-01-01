# AGENTS.md — UrbanPulse

Instrucciones para cualquier asistente de IA (Claude Code, Codex/ChatGPT, Gemini CLI) y para las personas del equipo.
Este fichero es la **fuente única**: `CLAUDE.md` y `GEMINI.md` solo lo importan. Si una skill externa contradice algo de aquí, manda este fichero.

## Proyecto

Plataforma de gestión de incidencias urbanas de Málaga: proyecto de la asignatura en la UMA, desarrollado por 5 personas. La primera versión (`v0.1.0`, preliminar y móvil) ya se entregó. Ahora construimos la segunda iteración, que termina con la entrega final (`v1.0.0`) desplegada en AWS (`docs/reparto.md`).

Stack: Spring Boot 4 (Java 17) · PostgreSQL 16 · React + TypeScript + Vite en `frontend/`, con mapas Leaflet (ADR-0012) · Docker Compose. AWS llegará más adelante.

**Alcance:** solo nivel urbano, con los datos abiertos del Ayuntamiento de Málaga. La "v1" de las specs y ADR anteriores es la `v0.1.0`, que dejó fuera la meteorología, la dirección normalizada, la similitud por texto, los informes exportables y cualquier predicción o modelo. **La entrega final (`v1.0.0`) cubre los 26 RF de `docs/rf.md`:** la meteorología llega con el servicio de datos externos (DD-002), la dirección normalizada sale del callejero municipal, sin geocodificador externo (RF04, #335), los duplicados suman la similitud por texto (RF16, #334) y los informes exportables tienen su issue (RF19, #45). **Fuera de alcance** (profesor, 2026-12-15): lo que el enunciado marca en rojo, es decir, el actor analista, entrenar y evaluar modelos, el RAG y `KnowledgeDocument`. RF20 (asistencia inteligente) y RF25 (correlación histórica) se quedan en lo que ya hay, sin modelos; no implementes ni prepares código para modelos ni RAG. En `workspace.dsl`, lo que todavía no existe lleva el tag `Futuro`; los modelos no se dibujan. El correo entró en la `v0.1.0` como segundo canal de notificaciones (ADR-0013, decisión del equipo del 2026-10-30).

Principio del enunciado: **la solución más sencilla que cumpla los atributos de calidad medidos.** No añadas tecnologías (colas, cachés, servicios nuevos, librerías grandes) sin un ADR aprobado.

## Mapa del repositorio

- `src/main/java/com/urbanpulse/backend/`: backend, organizado por módulos de dominio (ADR-0003): `identity`, `incidents`, `lifecycle`, `search`, `urbancontext` y `shared`. El equipo decidirá si pasa a `backend/` ahora que existe `frontend/`.
- `frontend/`: cliente web React + TypeScript + Vite, mobile-first, con mapas Leaflet (ADR-0012). La guía visual, en `docs/frontend/guia-visual/`.
- `docs/architecture/`: modelo C4 (`workspace.dsl`) y ADR (`adrs/`). Léelos antes de tomar decisiones estructurales. Resumen en `docs/architecture.md`.
- `docs/development.md` (entorno local y tests), `docs/deployment.md` (configuración, despliegue y CI) y `CONTRIBUTING.md` (normas del equipo para personas).
- `docs/specs/<modulo>/<NNN-slug>/`: `spec.md` y `plan.md` de cada funcionalidad. `<modulo>` es el dominio del bloque: `identity`, `incidents`, `lifecycle`, `search`, `urbancontext` o `frontend`.
- `docs/design-docs/`: Design Docs (DD) de la segunda iteración, con la plantilla del profesor (`plantilla.md`) y su reparto (`README.md`). El reparto del trabajo de la iteración, en `docs/reparto.md`.
- `docs/api/openapi.json`: instantánea del contrato de la API (ADR-0008). La verifica `OpenApiContractTest`; cómo regenerarla y resolver conflictos, en `docs/api/README.md`.
- `.agents/`: contexto bajo demanda y skills para IA. Las humanas y los humanos empiezan por `.agents/README.md`.

## Comandos

- Base de datos local: `docker compose up -d`
- Todos los tests del backend: `./mvnw -B verify` (en Windows, `mvnw.cmd -B verify`)
- Un solo test: `./mvnw -Dtest=NombreDelTest test`
- Arrancar el backend: `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`, con `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` en el entorno (`node scripts/jwt-keys.mjs`, `docs/development.md`), y Swagger en http://localhost:8080/swagger-ui.html
- Frontend: `cd frontend && npm ci && npm run lint && npm run build && npm test` (lo que ejecuta el CI). `npm run dev` para desarrollar, con el backend arrancado.
- Datos de la demo: `node scripts/demo-data/generate.mjs`, con el backend arrancado con el perfil `dev` (`scripts/demo-data/README.md`). Sus tests: `node --test 'scripts/demo-data/**/*.test.mjs'`.
- Carga de datos por SQL (experimentos de volumen y demo con un año de historia): `node scripts/volume-data/volume.mjs generate --size <N>`, `restore <N>` y `verify`, con `docker compose up -d` (`scripts/volume-data/README.md`). Sus tests: `node --test 'scripts/volume-data/**/*.test.mjs'`; el SQL lo prueba `VolumeDataIntegrationTest`.

## Forma de trabajar: spec → plan → build → test

Para toda funcionalidad o cambio que toque más de un fichero o un contrato:

1. **Spec**: qué y por qué, con criterios de aceptación verificables, en `docs/specs/...`. **Para** y espera la aprobación de una persona.
2. **Plan**: pasos pequeños; cada uno con sus ficheros, el test que lo demuestra y el comando para verificarlo. **Para** y espera la aprobación.
3. **Build**: un paso del plan cada vez, con el cambio mínimo. Nada de refactors ni "mejoras" que nadie ha pedido.
4. **Test**: escribe los tests del paso y ejecútalos. No avances con un test en rojo. Al final, ejecuta la suite completa y revisa contra la spec.

Excepciones:

- Cambio trivial (una línea, una errata, un renombrado local): sin spec ni plan, pero con test si cambia el comportamiento.
- Bug: primero un test que lo reproduzca (rojo), después el arreglo (verde). Márcalo con `@Tag("regression")`.

Procedimiento completo y plantillas: `.agents/skills/feature-workflow/`.

## Decisiones: vigentes y rechazadas

Según el campo `status` de cada ADR. Índice completo en `docs/architecture/adrs/README.md`.

- **Vigentes (`accepted`):**
  - 0001: monolito Spring Boot + PostgreSQL local con Docker. Seguridad mínima: `spring-security-crypto` (hash de contraseñas) + JWT manual con `jjwt`, sin el framework completo de Spring Security. Su organización por capas queda sustituida por 0003, y su `ddl-auto: update` por 0005.
  - 0002: arquitectura como código: modelo C4 en Structurizr DSL (`workspace.dsl`) y ADR en Markdown.
  - 0003: módulos por dominio, verificados con Spring Modulith.
  - 0005: esquema con Flyway y `ddl-auto: validate`.
  - 0008: convenciones de la API y contrato OpenAPI.
  - 0011: pruebas incrementales e integración continua con GitHub Actions.
  - 0012: frontend web React + TypeScript + Vite con mapas Leaflet. Sustituye a 0009 y a la parte de cliente de 0011.
  - 0004: eventos de dominio en proceso, con el registro JDBC de Spring Modulith.
  - 0006: cálculo geoespacial en la aplicación (`shared.geo`), sin PostGIS.
  - 0017: observaciones AEMET históricas elegibles, máximo inicial 6 h/25 km y refresco PT1H. Aceptado en #402.
  - 0034: amplía 0006 con copias geo puras equivalentes por proceso, mismos fixtures/casos/valores.
  - 0013: correo como segundo canal de notificaciones, con Spring Mail por SMTP y Mailpit en local.
  - 0019: `search` solo puede usar de `lifecycle` `AssignmentService.incidentIdsAssignedTo` (filtro por departamento de RF07 y ámbito del técnico en el panel), escuchar sus eventos de estado, prioridad y asignación para la tabla de resumen del panel (DD-006) y leer con el método paginado del relleno las fechas de resolución y cierre y el departamento activo. Sustituye a 0014.
  - 0015: `search` puede listar distritos y filtrar lotes acotados de incidencias mediante `urbancontext.UrbanContextService` (RF07).
  - 0016: RF08 devuelve una selección limitada de puntos con `truncated`, sin cursor ni COUNT; excepción exclusiva del mapa a 0008. Los demás listados mantienen su paginación.
  - 0018: `uuid` estable e inmutable de la incidencia junto al `Long`, que sigue siendo la clave y va en las URL; `IncidentCreated` lleva `incidentUuid` e `IncidentService.uuidOf`/`idOf` traducen entre los dos.
  - 0028: subida de adjuntos con reserva `PENDING`, `Idempotency-Key` por fichero (opcional por ahora, deuda D-31 de `incidents`), 202 si el resultado es incierto, conciliación periódica, cuotas y fotos sin EXIF. Amplía los formatos de 0010 con MOV.
  - 0027: observabilidad con Actuator y Micrometer en un puerto de gestión interno, logs JSON con `requestId`, Prometheus, Grafana y `postgres_exporter` (perfil `observability`) y k6 en contenedor (perfil `loadtest`).
  - 0029: el reporte del ciudadano se separa de la incidencia operativa: tabla `reports`, varios reportes por incidencia, unión decidida por un operador desde un candidato de `search` (`IncidentService.merge`) y separación reversible con `POST /incidents/{id}:split`. El id de `/incidents/{id}` es el del reporte para el ciudadano y el de la incidencia operativa para el personal (spec `incidents/018`, en dos PR).
  - 0031: adjuntos nuevos en un almacén de objetos privado compatible con S3 (SeaweedFS en local, Amazon S3 en el despliegue), con subida y descarga por el backend, detrás del puerto `AttachmentStorage`. Sustituye a 0010. Implantado (spec `incidents/019`): los adjuntos anteriores se siguen leyendo del disco.
  - 0032: caché en la memoria del servicio de auditoría (Caffeine con Spring Cache, 60 s), solo para `state-durations`.
  - 0033: caché en memoria (Caffeine y Spring Cache) de los indicadores del panel, 30 s, en el monolito y solo para la consulta sin límite de departamento. `IndicatorsCalculator.everything` es lo único que se guarda: no la llames para un técnico (spec `search/015`). Salvo estas dos cachés, lo demás sigue sin caché (0027).
  - Segunda iteración, que se implanta en la etapa 4 (`workspace.dsl` los dibuja como `Futuro` hasta que existan):
    - 0020: servicio de auditoría con su propia base de datos (`audit-db`), registro de solo añadir y tablas resumen, alimentado desde el registro de eventos del monolito.
    - 0021: rol `AUDITOR`, que solo lee la auditoría y no hereda permisos.
    - 0022: el monolito más dos servicios (auditoría y datos externos), una base de datos por servicio y nginx en el frontend. Sustituye en parte a 0003: el monolito deja de ser el único proceso.
    - 0023: comunicación entre servicios por HTTP desde el registro de eventos (*Transactional Outbox*), con sobre común (`eventId`, `incidentUuid`), receptores idempotentes, tabla de eventos fallidos y clave de servicio. Amplía 0004.
    - 0024: tokens firmados con RS256; `identity` firma con la clave privada y cada servicio verifica con la pública. Cambia la firma HS256 de 0001. Implantado en el monolito (spec `identity/015`); los servicios copian la verificación al crearse.
    - 0025: resiliencia común con Resilience4j (tiempos de espera, *Retry* y *Circuit Breaker*) en el monolito y en datos externos.
    - 0026: cabecera `Idempotency-Key` para repetir sin duplicar las operaciones que la declaren. Complementa 0008.
- **Rechazadas (`rejected`):**
  - **0007 (Spring Security): no la apliques.** No añadas Spring Security: manda el JWT manual de 0001. Se puede retomar con un ADR nuevo al desplegar en AWS.

### Estado de implantación

0003 y 0005 están implantados (spec `identity/001`):

- **Esquema con Flyway:** cada tabla o columna nueva llega en una migración nueva de tu módulo, en `src/main/resources/db/migration/` (convención en "Convenciones → Base de datos"). Con `ddl-auto: validate`, si una entidad no coincide con las migraciones, la aplicación no arranca.
- **Base de datos local anterior a Flyway:** recréala una vez con `docker compose down -v` y `docker compose up -d`.
- **Fronteras entre módulos:** `ModularityTests` (Spring Modulith) falla en el CI si un módulo usa clases internas de otro o si hay ciclos.
- **Eventos entre módulos:** `@ApplicationModuleListener` es asíncrono con `@EnableAsync` (#77). El registro JDBC de publicaciones (#82, ADR-0004) usa Flyway y las propiedades compartidas de `application.yml`; las publicaciones incompletas se reenvían al arrancar. La entrega es al menos una vez: todos los consumidores, incluidos los de P3/P4/P5, deben ser idempotentes.
- **Errores ProblemDetail (ADR-0008, spec `identity/002`):** implantados. Cada excepción de dominio extiende `shared.DomainException` (estado HTTP, `code` y mensaje), sin `@ResponseStatus`. El manejador de `shared` responde siempre ProblemDetail con `code` y `requestId`:
  - validación (cuerpo o parámetros): 422 `VALIDATION_ERROR` con `errors[]`;
  - petición que no se puede interpretar: 400 `MALFORMED_REQUEST`;
  - error no previsto: 500 `INTERNAL_ERROR`, sin detalles en el cuerpo.

  Cada respuesta lleva la cabecera `X-Request-ID`, y cada línea de log, su identificador.
- **Autenticación (ADR-0001, spec `identity/003`):** implantada. `POST /api/v1/auth/register` (siempre ciudadano) y `POST /api/v1/auth/login` (JWT de 1 h, firmado con RS256: ADR-0024, spec `identity/015`). Las cuentas de operadores, técnicos y auditores las da de alta el `ADMIN` con `POST /api/v1/users`, y las lista con `GET /api/v1/users` (specs `identity/012` e `identity/013`). `CurrentUserService.currentUserId()` lee el token de la cabecera `Authorization: Bearer`; sin token, o con uno no válido, responde 401. `currentUserRoles()` devuelve los roles del token. En tus tests, simula `CurrentUserService` con `@MockitoBean`. Cada acción protegida exige su rol en el servicio con `requireAnyRole(Role...)`, que da 401 sin token y 403 `FORBIDDEN` (`identity.ForbiddenException`) sin el rol; `ADMIN` no hereda los demás roles (spec `identity/005`, guía en la skill `backend-module`). Con `@MockitoBean`, `requireAnyRole` pasa sin configurar nada. En las acciones de estado y en `:assign` no basta: el test tiene que dar también el rol con `currentUserRoles()`, o reciben 403 (`lifecycle.ActionRules`, spec `lifecycle/023`).
- **Catálogo (`identity.CatalogService`, specs `identity/004` e `identity/006`):** categorías y departamentos son reales, y cada categoría tiene su departamento. Para otros módulos:
  - `categoryExists(categoryId)`: la categoría existe y está activa (solo se puede elegir una activa en una incidencia nueva);
  - `departmentOf(categoryId)`: el departamento de la categoría, activa o no;
  - `departmentExists(departmentId)`: el departamento existe y está activo.

  `GET /api/v1/categories` y `GET /api/v1/departments` los listan sin token. Crearlos, editarlos y darlos de baja (baja lógica) es solo para `ADMIN`. Simula `CatalogService` en tus tests.
- **Directorio de usuarios (`identity.UserDirectory`, specs `identity/009`, `identity/011` e `identity/014`):** no lee el usuario actual ni exige rol, así que sirve desde un listener. Simúlalo en tus tests con `@MockitoBean`.
  - `emailOf(userId)`: el correo de un usuario (normalizado), o vacío si no existe o el id es `null`.
  - `nameOf(userId)`: su nombre completo, con la misma regla (spec `shared/005`); `roleOf(userId)`, su rol (spec `shared/004`).
  - `teamNameOf(teamId)`: el nombre de un equipo, también si está de baja; vacío si no existe o si el id es `null` (spec `lifecycle/023`).
  - `departmentIdsOf(userId)`: los departamentos activos de un técnico; vacío si no tiene, no es técnico o no existe.
  - `technicianIdsIn(departmentId)`: los técnicos de un departamento activo.
  - `departmentOfTeam(teamId)`: el departamento de un equipo, si el equipo y el departamento están activos; vacío si no, si no existe o si el id es `null`.
  - `memberIdsOf(teamId)`: los miembros de un equipo activo de un departamento activo que siguen siendo técnicos de ese departamento; vacío en cualquier otro caso.
  - Si la consulta falla, lanzan la excepción: nunca devuelven vacío por un error, así que un fallo no se confunde con "sin departamentos". El `ADMIN` fija los departamentos de un técnico al darlo de alta (`POST /api/v1/users`, spec `identity/012`) y los cambia con `PUT /api/v1/users/{id}/departments`.
- **Equipos de técnicos (spec `identity/014`):** el `ADMIN` crea los equipos de cada departamento y elige sus miembros entre los técnicos del departamento (`/api/v1/departments/{id}/teams` y `/api/v1/teams/{id}`, baja lógica). El `OPERATOR` y el `ADMIN` listan los equipos activos de un departamento y sus técnicos (`GET /api/v1/departments/{id}/technicians`, solo `id` y `fullName`). Quitar un departamento a un técnico lo saca de sus equipos en la misma transacción. `GET /api/v1/users/me` trae `teamIds`, los equipos activos del técnico con la misma regla que `memberIdsOf`; la app lo pide solo al arrancar y al iniciar sesión, así que el servidor sigue decidiendo con 403.
- **Arranque local:** el backend necesita `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY`, el par de claves de los tokens RS256 (ADR-0024, spec `identity/015`), que se genera con `node scripts/jwt-keys.mjs`. Con el perfil `dev` hay un usuario de ejemplo por rol (`docs/development.md`).
- **Registro de auditoría (RF18, spec `identity/008`):** implantado. Para dejar constancia de un cambio relevante, publica `shared.AuditableAction` en tu servicio, dentro de la transacción y solo si la acción cambia algo; `identity` lo guarda en `audit_logs` (solo se añaden filas) y el `ADMIN` y el `AUDITOR` lo consultan en `GET /api/v1/audit-logs`. Si la acción es sobre una incidencia, añade su UUID con `withIncident(uuid)`, y si cambia su estado, `withStatusChange(origen, destino)`: los necesita el servicio de auditoría (DD-003, spec `shared/005`) y los enseña `/audit-logs`, así que no repitas los estados en el texto (spec `lifecycle/027`). Si afecta a otra incidencia, como al unir o separar, su UUID va en `withRelatedIncident(uuid)` (spec `lifecycle/030`). El `AUDITOR` (ADR-0021, spec `identity/013`) solo lee la auditoría: no hereda ningún permiso, así que no lo añadas a los roles de tus acciones. Guía en la skill `backend-module`.
- **Correo (ADR-0013, spec `lifecycle/005`):** cada usuario elige si recibe también por correo sus notificaciones (`GET`/`PUT /api/v1/notification-preferences`, desactivado por defecto). Si lo tiene activo, la notificación nace en `PENDING` y `EmailNotificationListener` la envía con `JavaMailSender` después del commit: reserva el envío (`SENDING`) y lo intenta hasta 3 veces solo si el servidor rechaza la conexión, sin duplicar nunca el correo (`SENT` o `FAILED`, spec `lifecycle/008`). En tus tests, simula `JavaMailSender` con `@MockitoBean`; en local, Mailpit (`docs/development.md`).
- **Envío de la auditoría (spec `lifecycle/022`):** con `urbanpulse.audit.mode=remote` (por defecto en Docker Compose; en la aplicación, `local`), `identity` envía además cada `AuditableAction` al servicio de auditoría, con el mismo `eventId`. Del ciudadano van el id y el rol, nunca el nombre. `audit_logs` se sigue guardando igual, y `node scripts/audit-compare/compare.mjs --since <instante>` compara los dos registros (`scripts/audit-compare/README.md`). Sus tests: `node --test 'scripts/audit-compare/**/*.test.mjs'`.
- **Acciones del sistema (spec `lifecycle/006`):** el cierre automático por plazo guarda `actorId` nulo ("Sistema") en `StatusChange`, `IncidentStatusChanged` y la auditoría; quien consuma esos eventos debe tolerar un actor nulo.
- **Canal de entrega a los servicios (ADR-0023, ADR-0025, spec `shared/004`):** implantado. El primer destino es la auditoría (`identity.audit.AuditDeliveryListener`, spec `lifecycle/022`); datos externos aún no. Para entregar un evento a otro servicio, en un listener con `@Async` y `@TransactionalEventListener`, sin transacción propia para no retener una conexión durante la llamada, construye un `shared.delivery.EventEnvelope` (con `UserDirectory.nameOf` y `roleOf` para el actor) y llama a `ServiceDeliveryClient.deliver(destino, sobre)`: si termina bien, la publicación se completa; si lanza, queda pendiente y se reenvía sola cada 15 s. Las publicaciones se borran al completarse: en tus tests no cuentes filas completadas de `event_publication` (usa `EventPublicationTestSupport` para las de formato antiguo). Los eventos rechazados van a `failed_events`, que el `ADMIN` reenvía en `/api/v1/failed-events`. Si necesitas la respuesta del servicio, usa `deliverAndRead(destino, sobre, Tipo.class)`: mismas reglas, y un 2xx que no se puede leer va a `failed_events` sin reintentar (spec `shared/006`).
- **Observabilidad (ADR-0027, spec `shared/001`):** implantada. Actuator solo en el puerto de gestión (`MANAGEMENT_PORT`, 8081, sin publicar) con `health` y `prometheus`; las métricas de HTTP usan la ruta como plantilla, nunca ids. Si añades una métrica, no le pongas etiquetas con ids ni datos personales. Cómo levantar Prometheus y Grafana: `docs/development.md`.
- **Adjuntos en el almacén externo (ADR-0031, spec `incidents/019`):** implantado. `URBANPULSE_STORAGE_ACTIVE_LOCATION` decide dónde van los nuevos: `LOCAL` por defecto en la aplicación y en los tests, `OBJECT` en Docker Compose (servicio `object-store`). Cada base de datos necesita su propio depósito, porque la conciliación borra lo que no tiene fila (`docs/deployment.md`, "Adjuntos").
- **`spring.jpa.open-in-view: false` (spec `incidents/019`):** la conexión se suelta al terminar cada transacción, no al terminar la petición. Construye el DTO dentro del servicio: leer una relación diferida desde el controlador lanza `LazyInitializationException`.
- **Contrato OpenAPI (ADR-0008, spec `identity/007`):** implantado. `OpenApiContractTest` compara `/v3/api-docs` con `docs/api/openapi.json` y falla si no coinciden. Si tu PR cambia la API, regenera con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y sube el fichero. Todos los endpoints piden el token en el contrato salvo los marcados con `@SecurityRequirements`.
- Ningún bloque reorganiza código ajeno.

## Bloques y propiedad

| Bloque | Entidades | RF | Módulo (ADR-0003) |
|---|---|---|---|
| P1 | User, Category, Department, AuditLog + errores y seguridad | RF01, RF02, RF18, RF19 | `identity`, `shared` |
| P2 | Incident, Attachment | RF03–RF06, RF13 | `incidents` |
| P3 | StatusChange, Assignment, Notification | RF09–RF12, RF14 | `lifecycle` |
| P4 | DuplicateCandidate | RF07, RF08, RF15–RF17 | `search` |
| P5 | UrbanAsset, UrbanContext, ExternalObservation + utilidades geo | RF21–RF24, RF26 | `urbancontext`, `shared.geo` |

Reglas de módulos (ADR-0003):

- La **API pública** de un módulo es su paquete raíz (servicio de fachada, eventos y DTO que intercambia con otros módulos). Los subpaquetes son internos.
- Cada bloque es **dueño de sus entidades**. Otro bloque las usa solo a través del `Service` del dueño: **nunca** con su `Repository` ni modificando su entidad. Se referencia por id, sin `@ManyToOne` entre módulos.
- Sin ciclos entre bloques. Dependencias permitidas:
  - P2 → P1
  - P3 → P2, P1
  - P4 → P2, P1, y P3 solo según ADR-0019: `lifecycle.AssignmentService.incidentIdsAssignedTo` (filtro por departamento de RF07, spec `lifecycle/002`), los eventos de estado, prioridad y asignación, y el método paginado del relleno con las fechas de resolución y cierre y el departamento activo (DD-006).
  - P4 → P5 solo mediante `urbancontext.UrbanContextService` para listar el catálogo de distritos y filtrar lotes acotados de IDs candidatos, según ADR-0015. No devolver listas completas de incidencias por distrito.
  - P5 → P2 (solo sus eventos), P1
  - P3 implementa `incidents.TechnicianIncidentAccess` (spec `incidents/011`); es la única interfaz de un módulo que implementa otro
- Lo que no debe bloquear una petición (RF26, RF14, RF16) se comunica con eventos (ADR-0004).
- Distancias y geometría con **una implementación por proceso** (ADR-0034 amplía ADR-0006, la mantiene P5): shared.geo en el monolito y copia pura equivalente en datos externos, con los mismos fixtures/casos/valores de prueba. Los módulos de un mismo proceso comparten su implementación; no reimplementes Haversine en cada bloque.
- Trabaja dentro de tu bloque. Si necesitas cambiar el de otro, decláralo en el plan para que su dueño lo revise.

## Convenciones

- **API REST:** ADR-0008. Rutas `/api/v1`, acciones `POST /incidents/{id}:validate`, paginación por cursor, creación con `201` + `Location`, errores ProblemDetail, fechas `Instant` en UTC y la unidad en el nombre del campo.
- **Base de datos:** ADR-0005. Esquema con Flyway y `ddl-auto: validate`; migraciones `V<yyyyMMddHHmm>__<modulo>_<desc>.sql` en `src/main/resources/db/migration/`; una migración ya integrada no se edita nunca; tablas en plural y snake_case. Define bien las entidades (nombres, nulos, longitudes).
- **Idioma:** código en inglés (clases, campos, JSON) y mensajes de commit en inglés (es lo único en inglés fuera del código); comentarios, docs, specs y ADR en español.
- **DTO:** siempre `record`, con Bean Validation en la entrada. Nunca expongas entidades.
- **Seguridad:** ADR-0001: `spring-security-crypto` (hash de contraseñas) + JWT manual con `jjwt`, sin el framework completo de Spring Security (0007 está rechazada). Cada acción protegida exige su rol en el servicio con `CurrentUserService.requireAnyRole(...)` (spec `identity/005`). Los secretos van en variables de entorno, nunca en el repositorio ni en los logs.
- **Sin duplicar:** antes de crear algo, busca si ya existe en el proyecto. No dejes código muerto ni comentado.

## Deuda técnica

Cuando una spec toma una decisión a conciencia que puede dar problemas más adelante (una dependencia simulada, un alcance recortado, una limitación conocida), se registra en `docs/specs/<modulo>/deuda-tecnica.md` del módulo que la toma, en una tabla con las columnas ID, Decisión, Por qué, Riesgo si no se revisa, Revisar cuando, Se resuelve con, Origen (spec) y Estado. El ID es único dentro del módulo: `D-<N>` o `D-<letra del módulo><N>` (p. ej. `D-01` en `incidents`, `D-L1` en `lifecycle`). Cada PR que añade o resuelve una entrada actualiza la tabla en el mismo PR. No hace falta crear el fichero si el módulo todavía no tiene ninguna decisión así.

## Tests (ADR-0011)

- Lógica nueva → test unitario. Endpoint → test web (códigos, ProblemDetail, 401/403). Persistencia y flujos del bloque → test de integración con Testcontainers (`postgres:16`, sin H2; ADR-0005).
- Fronteras entre módulos → `ModularityTests` con Spring Modulith (ADR-0003), que ya se ejecuta en el CI. Contrato de la API → `OpenApiContractTest` (ADR-0008), que ya se ejecuta en el CI. Testcontainers ya está disponible (`TestcontainersConfiguration`).
- Frontend: Vitest + Testing Library, con la API simulada con MSW y la geolocalización simulada (ADR-0012). Los E2E no son obligatorios.
- **Nunca** borres, desactives (`@Disabled`) ni debilites un test para que pase. Si crees que el test está mal, explícalo y pregunta.
- No digas "funciona" sin haber ejecutado los tests. Muestra la salida como evidencia.
- Guía práctica: `.agents/skills/testing/`.

## Git

- Ramas cortas: `<tipo>/<descripcion-en-kebab-case>`, en inglés. Tipos: `feature/`, `fix/`, `docs/`, `refactor/`, `test/` y `hotfix/`. Ejemplo: `feature/create-incident`.
- `feature/`, `fix/`, `docs/`, `refactor/` y `test/` salen de `develop` y van por PR contra `develop`. `develop → main` también va por PR. `develop` acumula el trabajo ya revisado; `main` recibe `develop` en cada entrega o hito estable.
- `hotfix/` sale de `main`, va por PR a `main` y después se lleva a `develop` con otro PR (`main → develop`).
- Cero pushes directos a `develop` y a `main`. Para integrar hace falta el CI en verde y 1 revisión.
- Mensajes con Conventional Commits, en inglés: `feat(incidents): create incident`. El tipo del commit (`feat`, `fix`, `docs`, `refactor`, `test`…) no tiene que coincidir con el prefijo de la rama.
- PR pequeño, con la spec enlazada si la hay y con el Issue (`Closes`/`Refs`).
- Las PR no editan `CHANGELOG.md`. Cada PR no trivial (funcionalidad, arreglo, contrato o proceso del equipo) añade `changelog.d/<issue>-<slug>.md` con su categoría y su entrada. Quien prepara una versión los pasa a `CHANGELOG.md` y borra los ficheros (`changelog.d/README.md`).
- No hagas commit ni push si la persona no lo pide.

## Issues y Project

- **Cuándo:** toda PR necesita un Issue previo, salvo que sea un cambio trivial (una línea, una errata, un renombrado local — la misma excepción que ya se aplica a spec y plan). Un cambio trivial sigue llevando PR, pero no Issue.
- **Cómo:** antes de abrir la rama, crea el Issue en GitHub con la plantilla que toque (**bug** si algo no funciona, **funcionalidad** si es un RF o algo visible para el usuario, **tarea técnica** para refactorizaciones, migraciones, configuración, tests o docs), título `tipo(modulo): descripción` en minúsculas y sin corchetes, como el commit (p. ej. `feat(incidents): create incident`), label `block: <módulo>` (identity, incidents, lifecycle, search, urbancontext, frontend) o `documentation` si no es de un módulo concreto, label de tipo (`bug`, `enhancement`, `refactor`, `dependencies`…), prioridad (`priority: low/medium/high`), etapa (`etapa: 1` a `etapa: 4`), asignado a quien lo va a hacer, y añadido al Project **UrbanPulse**.
- **Etapa:** la label `etapa: N` dice en qué etapa del reparto se trabaja (`docs/reparto.md`, sección 4): 1, documentos (DD y ADR); 2, terminar y congelar la `v0.2.0`; 3, métricas y experimentos; 4, la entrega final. La llevan todos los Issues.
- **Milestone:** dice en qué versión sale lo que implementa el Issue: `v0.2.0` (etapa 2) o `v1.0.0` (entrega final, etapa 4). Solo lo llevan la funcionalidad del producto y la tarea que cierra cada versión (congelarla o desplegarla). Cambios de proceso, documentación interna, tests y experimentos no llevan milestone, aunque sí su etapa.
- **Enlace con la PR:** la PR que termina el Issue lo referencia con `Closes #N` en la descripción, para que se cierre solo al fusionarla; las PR anteriores del mismo Issue (p. ej. la de la spec) usan `Refs #N`.
- **Tablero:** mueve el Issue por las columnas del Project (Backlog → Ready → In Progress → In Review) según avanza el trabajo; al mergear la PR se mueve solo a `Done`.

## Cuándo parar y preguntar

- La spec es ambigua o contradice un ADR.
- La tarea exige una tecnología nueva, cambiar un contrato público o tocar otro bloque.
- Falla un test existente por algo que no tiene que ver con tu cambio.

## Contexto bajo demanda (léelo solo si la tarea lo necesita)

- Dominio (estados, transiciones, glosario, RF): `.agents/context/domain.md`
- Guía de uso de cada skill: `.agents/skills/GUIA.md`
- Índice de ADR: `docs/architecture/adrs/README.md`
- Skills del proyecto: `.agents/skills/` (`feature-workflow`, `backend-module`, `frontend-feature`, `testing`, `adr`)
