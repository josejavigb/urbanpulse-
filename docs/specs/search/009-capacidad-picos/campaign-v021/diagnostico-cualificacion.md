# Diagnóstico de solo lectura · cualificación320 fallida

Refs #238/#370. No ejecuta cargas, restaura bases ni cambia configuración.
No iniciar otra cualificación ni oficiales hasta acordarlo con Nacho. No hacer
up/build/restart para obtener estos datos: perdería parte del estado observado.

## 1. Conservar evidencia

En Git Bash del worktreev0.2.1 ya utilizado:

```bash
set -euo pipefail
set +x
export MSYS_NO_PATHCONV=1
unset EXP2_QUALIFICATION_APPROVED
test "$(git rev-parse HEAD)" = 9934ae72f2fc80cbfef73350340662218c8049c3
DIAG="data/exp2-qualify-20261230T114821Z-r1-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$DIAG"
```

Conservar meta.json,summary.json,samples.json.gz,runner.log,CSV yprivacy.log
originales sin editar. Compartir meta/summary saneados tras privacy; necesitamos
media de latencia,VUs y timestamps/fases además de los percentiles comunicados.
Si constan, conservar http_req_waiting/blocked/receiving e iteration_duration
para distinguir esperas/red/ejecución; una métrica ausente no se estima.
El CSV/hash ya está contrastado; no hace falta volver a subirlo.

## 2. Prometheus histórico, mientras se conserve

Este intervalo amplio abarca preparación/carga/recuperación; las fases exactas
se obtienen del meta/manifiesto, no del nombre del contenedor. No tomar ausencia
de serie como cero. Conservar status y warnings de la API en los JSON originales.

```bash
prom_query() {
  curl --fail --silent --show-error --get 'http://localhost:9090/api/v1/query_range' \
    --data-urlencode "query=$2" \
    --data-urlencode 'start=2026-12-30T11:47:00Z' \
    --data-urlencode 'end=2026-12-30T11:54:00Z' \
    --data-urlencode 'step=15s' > "$DIAG/$1.json"
}
prom_query cpu 'process_cpu_usage{job="backend"}'
prom_query uptime 'process_uptime_seconds{job="backend"}'
prom_query hikari-active 'hikaricp_connections_active{job="backend"}'
prom_query hikari-pending 'hikaricp_connections_pending{job="backend"}'
prom_query hikari-max 'hikaricp_connections_max{job="backend"}'
prom_query hikari-acquire 'rate(hikaricp_connections_acquire_seconds_sum{job="backend"}[1m])/rate(hikaricp_connections_acquire_seconds_count{job="backend"}[1m])'
prom_query gc-pause 'rate(jvm_gc_pause_seconds_sum{job="backend"}[1m])'
prom_query heap 'sum(jvm_memory_used_bytes{job="backend",area="heap"})'
prom_query postgres-active 'pg_stat_activity_count{state="active"}'
```

Si una métrica no está exportada o la retención expiró, registrar «no disponible»;
no añadir exporters ni cambiar observabilidad para reconstruir retrospectivamente.
No hay cAdvisor en el kit común: no se presupone una serie histórica de throttling.

## 3. Cuotas y cgroup actuales, sin imprimir el entorno

```bash
docker inspect urbanpulse-backend --format 'CPUs={{.HostConfig.NanoCpus}} Quota={{.HostConfig.CpuQuota}} Period={{.HostConfig.CpuPeriod}} Memory={{.HostConfig.Memory}} OOM={{.State.OOMKilled}} Started={{.State.StartedAt}}' > "$DIAG/backend-runtime.txt"
docker exec urbanpulse-backend sh -c 'for f in /sys/fs/cgroup/cpu.max /sys/fs/cgroup/cpu.stat /sys/fs/cgroup/memory.events /sys/fs/cgroup/memory.current /sys/fs/cgroup/memory.swap.current; do if test -r "$f"; then echo "$f"; cat "$f"; fi; done' > "$DIAG/backend-cgroup-current.txt"
wsl.exe -e sh -c 'date -u; free -m; vmstat 1 10' > "$DIAG/wsl-current.txt"
```

Son capturas **actuales**, no series de la carga anterior. cpu.stat es acumulado
desde el arranque: sin un antes/después alineado no permite atribuir throttling
a ese ensayo. Fichero ausente puede corresponder a otra versión de cgroup; no
habilitar controles ni instalar herramientas para hacer pasar la prueba.

En PowerShell5.1, estado actual del host sin listar usuarios o procesos:

```powershell
Get-Date -Format o
Get-CimInstance Win32_OperatingSystem | Select-Object FreePhysicalMemory,TotalVisibleMemorySize
Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory | Select-Object AvailableMBytes,PagesInputPersec,PagesOutputPersec
Get-CimInstance Win32_PageFileUsage | Select-Object CurrentUsage,PeakUsage
Get-CimInstance Win32_PerfFormattedData_PerfOS_Processor | Where-Object Name -eq '_Total' | Select-Object PercentProcessorTime
```

Los contadores actuales no acreditan swap durante la cualificación. Guardar
privadamente el estado del host y compartir solo lo saneado. No cerrar programas,
cambiar memoria/CPU/VUs ni repetir una carga como parte de este diagnóstico.
Esos pasos se acordarán y registrarán antes de un nuevo ensayo si procede.
