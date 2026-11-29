#requires -Version 7.0
[CmdletBinding()]
param([switch]$Plan)

$ErrorActionPreference = 'Stop'
$repository = 'josejavigb/urbanpulse-'
$endpoint = "repos/$repository"
$groups = @(
    @{
        Title = 'Etapa 3 · Métricas y atributos de calidad'
        Description = 'Informe de los cuatro experimentos de k6 sobre la versión congelada v0.2.0, con entorno, datos y tres repeticiones por condición.'
        Issues = @(182, 184, 194, 195, 236, 237, 238, 239, 240)
    }
    @{
        Title = 'Etapa 4 · Entrega final'
        Description = 'Funcionalidades de la segunda iteración, servicios independientes, resiliencia, integración del frontend y despliegue en AWS.'
        Issues = @(196, 197, 198, 199, 200, 202, 203, 206, 208, 226, 227, 228, 241, 242, 243, 244, 245, 246, 247)
    }
)

function Invoke-Api([string[]]$Arguments) {
    $response = & gh api @Arguments
    if ($LASTEXITCODE -ne 0) { throw "GitHub no completó la petición. Comprueba gh auth status y el acceso a $repository." }
    return (($response -join [Environment]::NewLine) | ConvertFrom-Json -Depth 50)
}

# Leer primero todos los hitos y las tareas para detectar conflictos antes de escribir.
$pages = Invoke-Api -Arguments @('--paginate','--slurp',"$endpoint/milestones?state=all&per_page=100")
$milestones = @(foreach ($page in $pages) { foreach ($entry in $page) { $entry } })
foreach ($group in $groups) {
    $matches = @($milestones | Where-Object title -eq $group.Title)
    if ($matches.Count -gt 1 -or ($matches.Count -eq 1 -and $matches[0].state -ne 'open')) {
        throw "Revisa el hito existente '$($group.Title)' antes de continuar."
    }
    $group.Number = if ($matches.Count -eq 1) { $matches[0].number } else { $null }
    foreach ($number in $group.Issues) {
        $issue = Invoke-Api -Arguments @("$endpoint/issues/$number")
        $current = $issue.milestone.number
        $fromVersion = $number -in @(226,227,228) -and $current -eq 3
        if ($null -ne $current -and $current -ne $group.Number -and -not $fromVersion) {
            throw "La issue #$number ya está en el hito #$current. Revisa esa asignación antes de cambiarla."
        }
    }
}

foreach ($group in $groups) {
    if ($Plan) {
        Write-Output "$($group.Title) — $($group.Issues -join ', ')"
        continue
    }
    if ($null -eq $group.Number) {
        $new = Invoke-Api -Arguments @('--method','POST',"$endpoint/milestones",'-f',"title=$($group.Title)",'-f',"description=$($group.Description)")
        $group.Number = $new.number
    }
    foreach ($number in $group.Issues) {
        $issue = Invoke-Api -Arguments @("$endpoint/issues/$number")
        if ($issue.milestone.number -eq $group.Number) { continue }
        if ($null -ne $issue.milestone.number -and -not ($number -in @(226,227,228) -and $issue.milestone.number -eq 3)) {
            throw "La asignación de #$number ha cambiado desde la comprobación inicial."
        }
        $updated = Invoke-Api -Arguments @('--method','PATCH',"$endpoint/issues/$number",'-F',"milestone=$($group.Number)")
        if ($updated.milestone.number -ne $group.Number) { throw "No se pudo verificar la asignación de #$number." }
    }
    Write-Output "Hito #$($group.Number) · $($group.Title) · $($group.Issues.Count) asignaciones verificadas."
}
