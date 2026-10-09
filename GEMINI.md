@./AGENTS.md

## Solo para Gemini CLI

- Las skills del proyecto se cargan solas desde `.agents/skills/` (lo puedes comprobar con el comando `/skills`).
- Antes de editar ficheros en las fases spec y plan, presenta el contenido y espera confirmación. No encadenes spec, plan y build en una misma respuesta.
- Para revisar el resultado sin el sesgo de haberlo escrito, abre una sesión nueva y pídele que compare el diff con `docs/specs/.../spec.md` usando la sección "Revisión final" de la skill `feature-workflow`.
