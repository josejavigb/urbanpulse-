#!/usr/bin/env bash
# Genera la configuración de Claude Code (.claude/) a partir de la fuente única en .agents/:
#   .agents/skills/<skill>/        -> .claude/skills/<skill>/   (Codex y Gemini leen .agents/skills directamente)
#   .agents/claude/agents/*.md     -> .claude/agents/           (subagentes, solo Claude)
#   .agents/claude/settings.json   -> .claude/settings.json     (permisos compartidos)
# Ejecútalo tras clonar el repo y cada vez que cambies algo de lo anterior.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
src="$root/.agents"
dst="$root/.claude"
mkdir -p "$dst/skills" "$dst/agents"

# Skills: borra las que ya no existen y copia las actuales.
for d in "$dst/skills"/*/; do
  [ -d "$d" ] || continue
  name="$(basename "$d")"
  [ -f "$src/skills/$name/SKILL.md" ] || rm -rf "$d"
done
for d in "$src/skills"/*/; do
  name="$(basename "$d")"
  [ -f "$d/SKILL.md" ] || continue
  rm -rf "${dst:?}/skills/$name"
  cp -R "$d" "$dst/skills/$name"
done

# Subagentes y permisos.
rm -f "$dst/agents"/*.md
cp "$src/claude/agents/"*.md "$dst/agents/"
cp "$src/claude/settings.json" "$dst/settings.json"

echo "Configuración de Claude Code generada en .claude/"
