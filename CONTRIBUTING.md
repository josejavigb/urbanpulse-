# Cómo contribuir a UrbanPulse

Normas del equipo para trabajar en el repositorio. Las reglas completas, que también siguen los asistentes de IA, están en [AGENTS.md](AGENTS.md): si algo de aquí no coincide, manda AGENTS.md. Para preparar el entorno y arrancar el proyecto, mira [docs/development.md](docs/development.md).

## Quién es dueño de qué

Cada bloque es dueño de un módulo y de sus entidades:

| Bloque | Módulo | RF |
|---|---|---|
| P1 | `identity`, `shared` | RF01, RF02, RF18, RF19 |
| P2 | `incidents` | RF03–RF06, RF13 |
| P3 | `lifecycle` | RF09–RF12, RF14 |
| P4 | `search` | RF07, RF08, RF15–RF17 |
| P5 | `urbancontext`, `shared.geo` | RF21–RF24, RF26 |

- **Trabaja dentro de tu bloque.** Para usar algo de otro módulo, pasa por su fachada pública (el paquete raíz), nunca por su repositorio ni por sus entidades.
- **Si necesitas cambiar el código de otro bloque**, decláralo en tu plan y pide a su dueño que lo revise.
- **En el frontend**, cada bloque tiene sus pantallas en `frontend/src/features/<módulo>/` y su ruta en `src/app/routes.tsx`. La base (`api/`, `session/`, `app/`, `ui/`, `lib/`) es de P1.

## Flujo de trabajo

### 1. Issue

Toda PR necesita un issue previo, salvo los cambios triviales: una línea, una errata o un renombrado local.

- **Plantilla:**
  - **Reporte de bug**, si algo no funciona;
  - **Propuesta de funcionalidad**, si es un RF o algo que ve el usuario;
  - **Tarea técnica**, si es una refactorización, una migración, configuración, tests o documentación.
- **Título** como un commit, en minúsculas y sin corchetes: `feat(incidents): crear incidencia`.
- **Labels:**
  - `block: <módulo>`, o `documentation` si no es de un módulo;
  - el tipo (`bug`, `enhancement`, `refactor`…);
  - la prioridad (`priority: low`, `priority: medium` o `priority: high`);
  - la etapa del reparto (`etapa: 1` a `etapa: 4`, `docs/reparto.md`, sección 4).
- **Asignado** a quien lo va a hacer, y **añadido al Project UrbanPulse**. Muévelo por sus columnas según avance: Backlog → Ready → In Progress → In Review. Al fusionar la PR pasa solo a Done.
- **Milestone** con la versión en la que sale, `v0.2.0` o `v1.0.0`, solo si es funcionalidad del producto o la tarea que cierra la versión. La documentación, los tests y los experimentos no llevan milestone.

### 2. Spec → plan → build → test

Para cualquier funcionalidad, o cambio que toque más de un fichero o un contrato:

1. **Spec** en `docs/specs/<módulo>/<NNN-slug>/spec.md`: qué y por qué, con criterios de aceptación verificables (Dado / Cuando / Entonces), el contrato de la API, los eventos y los datos. **Espera a que otra persona la apruebe.**
2. **Plan** en `plan.md`, junto a la spec: pasos pequeños, cada uno con sus ficheros, el test que lo demuestra y el comando para verificarlo. **Espera la aprobación.**
3. **Build:** un paso cada vez, con el cambio mínimo. Nada de refactorizaciones ni "mejoras" que nadie ha pedido.
4. **Test:** los tests de cada paso, en verde antes de seguir. Al final, la suite completa y una revisión contra la spec.

**Excepciones:**
- **Cambio trivial:** sin spec ni plan, pero con test si cambia el comportamiento.
- **Bug:** primero un test que lo reproduzca (en rojo), después el arreglo. El test lleva `@Tag("regression")`.

Plantillas y procedimiento completo: [.agents/skills/feature-workflow/](.agents/skills/feature-workflow/).

### 3. Ramas y commits

- **Ramas cortas** con el formato `<tipo>/<descripción-en-kebab-case>`, en inglés. Tipos: `feature/`, `fix/`, `docs/`, `refactor/`, `test/` y `hotfix/`. Ejemplo: `feature/create-incident`.
- **De dónde salen:**
  - las ramas salen de `develop` y vuelven por PR a `develop`;
  - `develop` pasa a `main` por PR en cada entrega o hito estable;
  - un `hotfix/` sale de `main`, vuelve a `main` por PR y después se lleva a `develop` con otra PR.
- **Nunca hay pushes directos** a `develop` ni a `main`.
- **Commits con Conventional Commits, en inglés:** `feat(incidents): create incident`, `fix(lifecycle): …`, `docs: …`, `test: …`.

### 4. Pull request

- **Pequeña**, con la plantilla de PR rellena:
  - la spec enlazada;
  - `Closes #N` si termina el issue, o `Refs #N` si es una parte (por ejemplo, la PR de la spec).
- **CHANGELOG:** la PR no edita `CHANGELOG.md`. Si no es trivial, añade su entrada en `changelog.d/<issue>-<slug>.md` ([formato](changelog.d/README.md)).
- **Contrato:** si cambia la API, la PR trae `docs/api/openapi.json` regenerado (`./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`).
- **Deuda técnica:** si la spec toma una decisión a conciencia que puede dar problemas, se apunta en `docs/specs/<módulo>/deuda-tecnica.md` en la misma PR.
- **Para fusionar:** el CI en verde y la aprobación de al menos una persona. Si hay conflictos, trae `develop` a tu rama y resuélvelos tú.

### 5. Revisión

- Revisa contra la spec: que cada criterio tenga su test, que no se salga del alcance y que respete las fronteras entre módulos.
- Comenta con sugerencias concretas y breves. Si algo bloquea, explica por qué.
- Si una PR toca tu bloque, revisa esa parte, aunque no seas quien la revisa.

## Calidad mínima

- **Tests** según lo que cambie:
  - lógica nueva → test unitario;
  - endpoint → test web, con los códigos, el ProblemDetail, 401 y 403;
  - persistencia → test de integración con Testcontainers (PostgreSQL real, sin H2);
  - frontend → Vitest con Testing Library y MSW.
- **Nunca** borres, desactives ni debilites un test para que pase. Si crees que está mal, coméntalo con el equipo.
- **Antes de subir:** `./mvnw -B verify`, y si tocas el frontend, `cd frontend && npm run lint && npm run build && npm test`. Es lo mismo que ejecuta el CI.
- **Secretos:** solo en variables de entorno, nunca en el repositorio ni en los logs.

## Convenciones

- **Idioma:** el código (clases, campos, JSON) y los mensajes de commit, en inglés. Comentarios, documentación, specs y ADR, en español.
- **API REST** (ADR-0008):
  - rutas en `/api/v1`, y acciones como `POST /incidents/{id}:validate`;
  - paginación por cursor;
  - errores ProblemDetail con `code`;
  - DTO como `record` con Bean Validation, nunca entidades.
- **Base de datos** (ADR-0005): una migración Flyway nueva por cambio, con el nombre `V<yyyyMMddHHmm>__<módulo>_<descripción>.sql`. Una migración ya integrada no se edita.
- **Decisiones de arquitectura:** si un cambio es costoso de deshacer, afecta a varios módulos o a un atributo de calidad, o trae una tecnología nueva, necesita un ADR (`docs/architecture/adrs/`, skill `adr`). Si cambia la estructura, también se actualiza el modelo C4 (`workspace.dsl`).

## Asistentes de IA

Podéis usar Claude Code, Codex o Gemini CLI. Todos leen las mismas reglas en [AGENTS.md](AGENTS.md), y el flujo spec → plan → build → test vale igual con IA.

- **La persona sigue siendo responsable** de lo que sube: revisa el diff y ejecuta los tests.
- **Las skills del proyecto** se editan en `.agents/skills/`. `.claude/` se genera con `.agents/scripts/sync-claude.sh` (o `.ps1`), y el CI comprueba que está sincronizado.
- **Cómo preparar cada herramienta y prompts de ejemplo:** [.agents/README.md](.agents/README.md).
