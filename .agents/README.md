# Desarrollo asistido con IA en UrbanPulse

Guía para el equipo. Las reglas que siguen las IAs están en [`AGENTS.md`](../AGENTS.md); esto explica cómo preparar tu herramienta y cómo pedirle las cosas.

## Qué hay aquí

```
AGENTS.md                ← reglas para todas las IAs (fuente única)
CLAUDE.md / GEMINI.md    ← importan AGENTS.md y añaden 3-5 líneas propias de cada herramienta
.agents/
├── README.md            ← esta guía
├── context/domain.md    ← glosario, ciclo de vida y RF (se lee bajo demanda)
├── skills/              ← skills DEL PROYECTO (Codex y Gemini las leen de aquí)
│   ├── CATALOG.md       ← skills EXTERNAS recomendadas y cómo instalarlas
│   ├── GUIA.md          ← cómo usar cada skill (del proyecto y externas)
│   ├── feature-workflow/  spec → plan → build → test, con plantillas
│   ├── backend-module/    convenciones Spring Boot por módulo + ejemplos
│   ├── frontend-feature/  convenciones del cliente web React + TS (ADR-0012)
│   ├── testing/           qué test escribir, comandos y ejemplos
│   └── adr/               cómo escribir o sustituir un ADR
├── claude/              ← lo que solo usa Claude Code (fuente)
│   ├── agents/spec-verifier.md   subagente revisor
│   └── settings.json             permisos compartidos (tests sin preguntar; commit y push con confirmación; `.env` bloqueado solo en Claude Code)
└── scripts/sync-claude.{ps1,sh}   ← genera .claude/ a partir de skills/ y claude/
.claude/                 ← GENERADO por el script, no se edita a mano
```

**¿Por qué `.agents` con punto?** Es la ruta estándar en la que Codex y Gemini CLI descubren skills solos. Claude Code solo mira `.claude/`, de ahí el script de sincronización: todo se edita en `.agents/` y `.claude/` es una copia generada. El CI comprueba que coinciden (ver [docs/deployment.md](../docs/deployment.md) y ADR-0011).

## Preparar tu herramienta (una vez)

| Herramienta | Qué hacer |
|---|---|
| **Claude Code** | Tras clonar, ejecuta una vez `powershell -ExecutionPolicy Bypass -File .agents\scripts\sync-claude.ps1` (o `bash .agents/scripts/sync-claude.sh`) para generar `.claude/`. Recomendado: el plugin `agent-skills` y los LSP `jdtls-lsp` / `typescript-lsp` (ver [CATALOG](skills/CATALOG.md)). Comprueba con `/context` que aparece `CLAUDE.md` y con `/skills` que salen las 5 del proyecto |
| **ChatGPT → Codex** (CLI, extensión del IDE o app de escritorio) | Nada obligatorio: Codex lee `AGENTS.md` y `.agents/skills/` solo. El **chat normal de ChatGPT no lee el repo**: para trabajar en el código, usa Codex |
| **Gemini CLI** | Nada obligatorio: lee `GEMINI.md`, que importa `AGENTS.md`, y `.agents/skills/`. Comprueba con `/memory show` y `/skills` |

Instala las skills externas a nivel de **usuario**, no en el repositorio (ver [CATALOG](skills/CATALOG.md)).

## Cómo pedir las cosas: prompts tipo

Sustituye lo que va entre `<>`. Funcionan en las tres herramientas. Las notas de Claude aprovechan sus subagentes para no llenar el contexto.

**1. Spec**

```
Vamos a hacer <RF03: registrar incidencia> en el módulo <incidents>. Usa la skill feature-workflow.
Primero investiga, sin leer módulos enteros, qué hay ya en <incidents> y <identity> que podamos reutilizar.
Después escribe la spec en docs/specs/incidents/<001-registrar-incidencia>/spec.md y para.
Si algo no está claro, pregúntame antes de inventar.
```

En Claude: activa **plan mode** (Shift+Tab) y añade "usa un subagente Explore para la investigación".

**2. Plan** (en una sesión nueva o tras `/clear`, si la spec ocupó mucho contexto)

```
Lee docs/specs/incidents/<001-...>/spec.md (aprobada). Escribe plan.md siguiendo la plantilla:
pasos pequeños, cada uno con sus ficheros, su test y su comando de verificación. Para cuando lo tengas.
```

**3. Build + test, paso a paso**

```
Implementa el paso <1> del plan y solo ese paso. Escribe sus tests, ejecútalos y enséñame la salida.
Marca el paso como hecho en plan.md. No empieces el siguiente.
```

**4. Revisión final**

```
Todos los pasos están hechos. Ejecuta ./mvnw -B verify y haz la revisión final de feature-workflow.
```

En Claude: "Lanza el subagente spec-verifier con docs/specs/incidents/<001-...>/spec.md y después /code-review".

**Bug**

```
Bug: <al paginar con dos incidencias con el mismo createdAt, una sale repetida>.
Escribe primero un test con @Tag("regression") que lo reproduzca y enséñame que falla. Después arréglalo.
```

**Duda de arquitectura**

```
¿Dónde debería ir <la lógica X>? Responde según los ADR y la tabla de módulos de AGENTS.md. No escribas código.
```

## Hábitos que marcan la diferencia

- **Una tarea por sesión.** Entre tareas distintas, `/clear` (Claude) o una sesión nueva. Si has corregido lo mismo dos veces, empieza de cero con un prompt mejor.
- **Pide evidencia, no promesas:** la salida de los tests, el diff, el comando que se ejecutó.
- **Tú apruebas spec y plan.** La IA propone; el equipo decide. Un ADR pasa a `accepted` solo con la revisión de 2 personas.
- **No pegues secretos** (`.env`, tokens) en el chat de ninguna IA. El bloqueo técnico de `.env` es solo de Claude Code (`settings.json`): Codex y Gemini no lo tienen.
- **Revisa lo que se integra:** el CI comprueba los tests y el contrato, pero no si la funcionalidad es la que se pidió. Eso lo revisa una persona en el PR.

## Mantener esta carpeta

- ¿Algo que la IA hace mal de forma repetida? Añade una línea concreta a `AGENTS.md`, o a la skill que corresponda si solo aplica a una tarea. `AGENTS.md` debe seguir siendo corto: si crece más allá de unas 150 líneas, lo que sobra va a una skill.
- Tras editar una skill, el subagente o los permisos: ejecuta `.agents/scripts/sync-claude.ps1` (o `.sh`) y sube a la vez `.agents/` y `.claude/`.
