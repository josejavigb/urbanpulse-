# AGENTS.md — UrbanPulse

Instrucciones para cualquier asistente de IA (Claude Code, Codex/ChatGPT, Gemini CLI) y para las personas del equipo.
Este fichero es la **fuente única**: `CLAUDE.md` y `GEMINI.md` solo lo importan. Si una skill externa contradice algo de aquí, manda este fichero.

## Proyecto

Plataforma de gestión de incidencias urbanas de Málaga: proyecto de la asignatura en la UMA, desarrollado por 5 personas. Ahora construimos la **primera versión, preliminar y móvil**.

Stack: Spring Boot 4 (Java 17) · PostgreSQL 16 · React + TypeScript en `frontend/` (pendiente de crear) · Docker Compose. AWS llegará más adelante.

**Alcance de la v1:** solo nivel urbano, con los datos abiertos del Ayuntamiento de Málaga. **Fuera de la v1:** mapas (RF08), servicio meteorológico, correo, geocodificador externo y cualquier predicción o modelo (RF20, RF25, RAG). No los implementes ni prepares código para ellos. En `workspace.dsl` llevan el tag `Futuro`.

Principio del enunciado: **la solución más sencilla que cumpla los atributos de calidad medidos.** No añadas tecnologías (colas, cachés, servicios nuevos, librerías grandes) sin un ADR aprobado.

## Mapa del repositorio

- `src/main/java/com/urbanpulse/backend/`: backend, hoy organizado por capas (`controller/`, `service/`, `repository/`, `dto/`, `model/`), según ADR-0001. El equipo decidirá si pasa a `backend/` cuando exista `frontend/`.
- `frontend/`: SPA móvil (ADR-0009), todavía sin crear.
- `docs/architecture/`: modelo C4 (`workspace.dsl`) y ADR (`adrs/`). Léelos antes de tomar decisiones estructurales.
- `docs/specs/<modulo>/<NNN-slug>/`: `spec.md` y `plan.md` de cada funcionalidad. `<modulo>` es el dominio del bloque: `identity`, `incidents`, `lifecycle`, `search`, `urbancontext` o `frontend`.
- `docs/api/openapi.json`: instantánea del contrato de la API (ADR-0008).
- `.agents/`: contexto bajo demanda y skills para IA. Las humanas y los humanos empiezan por `.agents/README.md`.

## Comandos

- Base de datos local: `docker compose up -d`
- Todos los tests del backend: `mvn -B verify` (con `./mvnw` o `mvnw.cmd` cuando exista el wrapper)
- Un solo test: `mvn -Dtest=NombreDelTest test`
- Arrancar el backend: `mvn spring-boot:run`, y Swagger en http://localhost:8080/swagger-ui.html
- Frontend (cuando exista): `cd frontend && npm ci && npm test && npm run build`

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

## Decisiones: vigentes y en revisión

Índice completo en `docs/architecture/adrs/README.md`.

- **Vigente: ADR-0001.** Monolito Spring Boot + PostgreSQL, código **por capas**, JWT manual con JJWT, `ddl-auto: update`.
- **En revisión, contradicen a 0001: ADR-0003** (módulos por dominio), **ADR-0005** (Flyway) y **ADR-0007** (Spring Security).
  - **No las apliques por tu cuenta:** no reorganices paquetes, no añadas Flyway ni Spring Security.
  - Solo se implementan cuando el equipo las acepte y tu tarea sea precisamente esa.
- **En revisión, compatibles con 0001.** Se siguen ya como convenciones:
  - 0004: eventos.
  - 0006: geo.
  - 0008: API.
  - 0009: frontend.
  - 0010: adjuntos.
  - 0011: tests.

## Bloques y propiedad

| Bloque | Entidades | RF | Paquete objetivo (si se acepta ADR-0003) |
|---|---|---|---|
| P1 | User, Category, Department, AuditLog + errores y seguridad | RF01, RF02, RF18, RF19 | `identity`, `shared` |
| P2 | Incident, Attachment | RF03–RF06, RF13 | `incidents` |
| P3 | StatusChange, Assignment, Notification | RF09–RF12, RF14 | `lifecycle` |
| P4 | DuplicateCandidate | RF07, RF08, RF15–RF17 | `search` |
| P5 | UrbanAsset, UrbanContext, ExternalObservation + utilidades geo | RF21–RF24, RF26 | `urbancontext`, `shared.geo` |

Reglas, con la estructura actual o con la futura:

- Cada bloque es **dueño de sus entidades**. Otro bloque las usa solo a través del `Service` del dueño: **nunca** con su `Repository` ni modificando su entidad. Se referencia por id.
- Sin ciclos entre bloques. Dependencias permitidas:
  - P2 → P1
  - P3 → P2, P1
  - P4 → P2
  - P5 → P2 (solo sus eventos)
- Lo que no debe bloquear una petición (RF26, RF14, RF16) se comunica con eventos (ADR-0004).
- Distancias y geometría con **una sola implementación** compartida (ADR-0006, la mantiene P5). No reimplementes Haversine.
- Trabaja dentro de tu bloque. Si necesitas cambiar el de otro, decláralo en el plan para que su dueño lo revise.

## Convenciones

- **API REST:** ADR-0008. Rutas `/api/v1`, acciones `POST /incidents/{id}:validate`, paginación por cursor, errores ProblemDetail, fechas `Instant` en UTC y la unidad en el nombre del campo.
- **Base de datos:** hoy, `ddl-auto: update` (ADR-0001). Define bien las entidades (nombres, nulos, longitudes) y no cambies la estrategia de esquema por tu cuenta.
- **Idioma:** código en inglés (clases, campos, JSON) y mensajes de commit en inglés (es lo único en inglés fuera del código); comentarios, docs, specs y ADR en español.
- **DTO:** siempre `record`, con Bean Validation en la entrada. Nunca expongas entidades.
- **Seguridad:** usa el mecanismo vigente (ADR-0001). Comprueba el rol en cada endpoint protegido. Los secretos van en variables de entorno, nunca en el repositorio ni en los logs.
- **Sin duplicar:** antes de crear algo, busca si ya existe en el proyecto. No dejes código muerto ni comentado.

## Tests (ADR-0011)

- Lógica nueva → test unitario. Endpoint → test web (códigos, ProblemDetail, 401/403). Persistencia y flujos del bloque → test de integración con Testcontainers.
- **Nunca** borres, desactives (`@Disabled`) ni debilites un test para que pase. Si crees que el test está mal, explícalo y pregunta.
- No digas "funciona" sin haber ejecutado los tests. Muestra la salida como evidencia.
- Guía práctica: `.agents/skills/testing/`.

## Git

- Ramas cortas: `feat/<modulo>-<slug>`, `fix/<modulo>-<slug>`. Mensajes con Conventional Commits: `feat(incidents): create incident`.
- PR pequeño, con la spec enlazada. Para integrar hace falta el CI en verde y 1 revisión. Nunca hagas push directo a `main`.
- No hagas commit ni push si la persona no lo pide.

## Issues y Project

- **Cuándo:** toda PR necesita un Issue previo, salvo que sea un cambio trivial (una línea, una errata, un renombrado local — la misma excepción que ya se aplica a spec y plan). Un cambio trivial sigue llevando PR, pero no Issue.
- **Cómo:** antes de abrir la rama, crea el Issue en GitHub con título con el mismo prefijo que el commit (`feat:`, `fix:`, `docs:`...), label `block: <módulo>` (identity, incidents, lifecycle, search, urbancontext, frontend) o `documentation` si no es de un módulo concreto, prioridad (`priority: low/medium/high`), asignado a quien lo va a hacer, y añadido al Project **UrbanPulse**.
- **Milestone:** solo si el Issue implementa algo dentro del alcance de esa versión (un RF de la v1, por ejemplo). Cambios de proceso, documentación interna o tareas que no sean funcionalidad del producto no llevan milestone.
- **Enlace con la PR:** la PR referencia el Issue con `Closes #N` en la descripción, para que se cierre solo al fusionarla.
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
