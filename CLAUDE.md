@AGENTS.md

## Solo para Claude Code

- **Plan mode** (Shift+Tab) para las fases spec y plan, y para cualquier cambio en varios ficheros. Sal de él solo cuando la persona apruebe.
- **Investigación con subagentes.** "Usa un subagente Explore para ver cómo X…" lo mantiene fuera del contexto principal. No leas módulos enteros en el hilo principal.
- **Al terminar el build**, antes del PR, lanza el subagente `spec-verifier` con la ruta de la spec. Después, `/code-review` sobre el diff.
- Entre tareas sin relación, `/clear`. Si has corregido lo mismo dos veces, `/clear` y vuelve a empezar con un prompt mejor.
- `.claude/` es **generado**: las skills se editan en `.agents/skills/` y el subagente y los permisos en `.agents/claude/`. Después, ejecuta `.agents/scripts/sync-claude.ps1` (Windows) o `sync-claude.sh`. **No edites `.claude/` a mano.**
- Al compactar, conserva la lista de ficheros modificados, la spec activa y los comandos de test.
