# Catálogo de skills externas

Cómo usar cada una: [GUIA.md](GUIA.md).

Las skills de **esta carpeta** (`feature-workflow`, `backend-module`, `frontend-feature`, `testing`, `adr`) son del proyecto, están en el repositorio y cargan solas. Aquí se recogen las **externas** que hemos revisado: qué aportan, cómo se instalan en cada herramienta y si las recomendamos.

**Dónde instalarlas:** a nivel de usuario (global), no en el repositorio. Cada persona usa una herramienta distinta, y meter 30 skills de terceros en el repo es ruido, duplicación y deuda de actualización.

**Seguridad:** una skill son instrucciones que la IA sigue, y a veces scripts que ejecuta. Anthropic no revisa los marketplaces de terceros. Antes de instalar, mira el repositorio. Nunca instales una skill que pida secretos.

**Prioridad:** si una skill externa contradice `AGENTS.md` o una skill del proyecto (por ejemplo, la ubicación de las specs o el estilo de la API), manda lo del proyecto.

## Recomendadas para todo el equipo

### 1. `addyosmani/agent-skills`: proceso de ingeniería (MIT)

25 skills que cubren el ciclo definir → planificar → construir → verificar → revisar → entregar. Incluye `spec-driven-development`, `planning-and-task-breakdown`, `test-driven-development`, `incremental-implementation`, `code-review-and-quality`, `code-simplification`, `security-and-hardening`, `api-and-interface-design`, `documentation-and-adrs` y los comandos `/spec`, `/plan`, `/build`, `/test`, `/review`. Es la versión genérica de nuestro `feature-workflow`; las plantillas y rutas las ponemos nosotros.

| Herramienta | Instalación |
|---|---|
| Claude Code | `/plugin marketplace add addyosmani/agent-skills` y después `/plugin install agent-skills@addy-agent-skills` |
| Codex (CLI ≥ 0.122) | `codex plugin marketplace add addyosmani/agent-skills` y después `codex plugin add agent-skills@agent-skills` |
| Gemini CLI | `gemini skills install https://github.com/addyosmani/agent-skills.git --path skills` |

### 2. `DietrichGebert/ponytail`: contra la sobreingeniería (MIT)

Antes de escribir código, obliga a recorrer una escalera: ¿hace falta?, ¿ya existe en el código?, ¿lo da la librería estándar?, ¿la plataforma?, ¿una dependencia ya instalada?, ¿una línea? Encaja con el principio del enunciado ("la solución más sencilla") y con nuestra regla de no duplicar. Requiere `node` en el PATH para sus hooks.

| Herramienta | Instalación |
|---|---|
| Claude Code | `/plugin marketplace add DietrichGebert/ponytail` y después `/plugin install ponytail@ponytail` |
| Codex | `codex plugin marketplace add DietrichGebert/ponytail` y después `codex plugin add ponytail@ponytail` |
| Gemini CLI | `gemini extensions install https://github.com/DietrichGebert/ponytail` |

### 3. Inteligencia de código (LSP), solo para Claude Code

Claude ve los errores de compilación justo después de editar y navega por símbolos, en vez de buscar texto. Es muy útil en Java.

| Plugin | Requisito previo | Instalación |
|---|---|---|
| `jdtls-lsp` | Binario `jdtls` (Eclipse JDT Language Server) en el PATH | `/plugin install jdtls-lsp@claude-plugins-official` |
| `typescript-lsp` | `npm install -g typescript-language-server typescript` | `/plugin install typescript-lsp@claude-plugins-official` |

## Opcionales (según el bloque)

| Skill | Para qué | Cuándo | Instalación |
|---|---|---|---|
| `security-guidance` (Anthropic, oficial) | Avisos de seguridad mientras se edita | P1 (seguridad) y revisiones | Claude: `/plugin install security-guidance@claude-plugins-official` |
| `frontend-design` (Anthropic, oficial) | Interfaces menos genéricas y mejor diseñadas | Quien haga pantallas | Claude: `/plugin install frontend-design@claude-plugins-official` |
| `webapp-testing` (`anthropics/skills`, Apache-2.0) | Pruebas E2E web con Playwright. Los E2E móviles no son obligatorios y su herramienta no está decidida (ADR-0011): encaje con React Native sin verificar | Test de humo antes de la demo | Claude: `/plugin marketplace add anthropics/skills` y después `/plugin install example-skills@anthropic-agent-skills` |
| `react-best-practices`, `web-design-guidelines` (`vercel-labs/agent-skills`, MIT) | Reglas de rendimiento React y de UX/accesibilidad, orientadas a web: encaje con React Native sin verificar | Frontend | Cualquier herramienta: `npx skills add vercel-labs/agent-skills --skill react-best-practices --skill web-design-guidelines -g --copy` |
| `graphify` (`Graphify-Labs/graphify`, MIT/Apache-2.0) | Convierte el repo en un grafo consultable, para que la IA no tenga que leer todo el código | Cuando el código crezca (unos 50 o más ficheros). Hoy no compensa | `uv tool install graphifyy`, después `graphify install` (Claude), `graphify install --platform codex` o `graphify install --platform gemini`. Genera `graphify-out/`, que está en `.gitignore` |

`npx skills add` (de vercel-labs/skills) instala en Claude Code (`~/.claude/skills`), Codex y Gemini CLI. En Windows, usa `--copy`: los enlaces simbólicos requieren permisos de administrador o el modo desarrollador.

## Revisadas y no recomendadas

| Herramienta | Motivo |
|---|---|
| **OmniRoute** (`diegosouzapw/OmniRoute`) | No es una skill: es un **proxy** que reenvía las peticiones de tu IA (es decir, nuestro código) a cientos de proveedores, incluidos gratuitos de los que no sabemos qué hacen con los datos. El propio proyecto marca 13 proveedores con riesgo de incumplir sus términos de uso. Para el repositorio del equipo, no. Si alguien lo usa a título personal, que sea bajo su responsabilidad y nunca con secretos ni `.env` |
| Packs comunitarios de Spring Boot (`rrezartprebreza/spring-boot-skills`, `jdubois/dr-jskill`…) | Genéricos o pensados para crear proyectos desde cero. Nuestra skill `backend-module` recoge nuestras convenciones (módulos, ProblemDetail, eventos, Flyway), que es lo que la IA necesita |

## Herramientas y dónde buscan las skills del proyecto

| Herramienta | Instrucciones | Skills del proyecto |
|---|---|---|
| Claude Code | `CLAUDE.md` (importa `AGENTS.md`) | `.claude/skills/`, copia generada con `.agents/scripts/sync-claude.*` |
| Codex (ChatGPT) | `AGENTS.md` | `.agents/skills/` |
| Gemini CLI | `GEMINI.md` (importa `AGENTS.md`) | `.agents/skills/` |
