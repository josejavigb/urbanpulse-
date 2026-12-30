## Qué cambia y por qué

<!-- Resumen breve. -->

## Spec

<!-- Enlace a docs/specs/<modulo>/<NNN-slug>/spec.md (no hace falta en cambios triviales). -->

## Issue relacionado

<!-- Closes #N si esta PR termina el Issue; Refs #N si es una parte (p. ej. la spec). No hace falta en cambios triviales. -->

## Checklist

- [ ] Título de la PR en Conventional Commits
- [ ] Issue enlazado (`Closes`/`Refs`) o cambio trivial
- [ ] Sigue la spec y el plan aprobados
- [ ] Tests nuevos o actualizados y `./mvnw -B verify` en verde
- [ ] No toca entidades de otro bloque (o está declarado en el plan)
- [ ] Sin secretos en el código ni en los logs
- [ ] Entrada en `changelog.d/` si el cambio no es trivial (sin editar `CHANGELOG.md`)
- [ ] Si toca `.agents/`, `.claude/` regenerado con `sync-claude`
- [ ] Docs/ADR actualizados si procede
