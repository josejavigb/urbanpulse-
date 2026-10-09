# Genera la configuración de Claude Code (.claude/) a partir de la fuente única en .agents/:
#   .agents\skills\<skill>\        -> .claude\skills\<skill>\   (Codex y Gemini leen .agents\skills directamente)
#   .agents\claude\agents\*.md     -> .claude\agents\           (subagentes, solo Claude)
#   .agents\claude\settings.json   -> .claude\settings.json     (permisos compartidos)
# Ejecútalo tras clonar el repo y cada vez que cambies algo de lo anterior.
# Uso (desde la raíz del repo):  powershell -ExecutionPolicy Bypass -File .agents\scripts\sync-claude.ps1
$ErrorActionPreference = 'Stop'

$root = Resolve-Path (Join-Path $PSScriptRoot '..\..')
$src  = Join-Path $root '.agents'
$dst  = Join-Path $root '.claude'
$srcSkills = Join-Path $src 'skills'
$dstSkills = Join-Path $dst 'skills'
$dstAgents = Join-Path $dst 'agents'
New-Item -ItemType Directory -Force -Path $dstSkills, $dstAgents | Out-Null

# Skills: borra las que ya no existen y copia las actuales.
Get-ChildItem -Path $dstSkills -Directory | Where-Object {
    -not (Test-Path (Join-Path (Join-Path $srcSkills $_.Name) 'SKILL.md'))
} | Remove-Item -Recurse -Force

Get-ChildItem -Path $srcSkills -Directory | Where-Object {
    Test-Path (Join-Path $_.FullName 'SKILL.md')
} | ForEach-Object {
    $target = Join-Path $dstSkills $_.Name
    if (Test-Path $target) { Remove-Item $target -Recurse -Force }
    Copy-Item -Path $_.FullName -Destination $target -Recurse
}

# Subagentes y permisos.
Get-ChildItem -Path $dstAgents -Filter *.md | Remove-Item -Force
Copy-Item -Path (Join-Path $src 'claude\agents\*.md') -Destination $dstAgents
Copy-Item -Path (Join-Path $src 'claude\settings.json') -Destination (Join-Path $dst 'settings.json') -Force

Write-Host 'Configuración de Claude Code generada en .claude/'
