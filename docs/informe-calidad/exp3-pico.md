# Experimento 3 · Pico de altas

**Responsable:** Javi · **Issue:** #239 · **Estado:** sin ejecutar

Usa la plantilla detallada de [`search/010`](../specs/search/010-adaptacion-analisis/informe-template.md), que cubre todas las secciones de la [plantilla común](plantilla-experimento.md). Además, cumple las reglas comunes del [README](README.md): las tablas de `report.mjs` en `resultados/`, la variabilidad como mediana y rango, `dropped_iterations` por repetición y las capturas de Grafana con su pie.

## Pregunta

¿Cómo afecta un pico de altas de incidencias a quien consulta el mapa, y cuánto tarda el sistema en recuperarse?

## Diseño

- **Modelo:** abierto (tasa de llegada, `ramping-arrival-rate`). Un modelo cerrado bajaría solo la tasa cuando sube la latencia y escondería el pico; con llegadas fijas, lo que el sistema no atiende sale en `dropped_iterations`.
- **Operaciones:** `create_incident` (`POST /api/v1/incidents`, ciudadano) e `incident_map` (`GET /api/v1/search/map-incidents`, operador, la caja de 0,5° de Málaga con `limit=500`, la misma del experimento 1). Las dos a la vez, en una sola ejecución de k6.
- **Condiciones** (spec [`search/009`](../specs/search/009-capacidad-picos/spec.md)):
  - `control`: solo las altas tienen pico; el mapa sigue a su tasa base todo el rato.
  - `mixed`: las mismas altas y el mapa también con pico.

  La carga de altas es idéntica en las dos: la diferencia en el mapa (y en las altas) se debe a que el mapa también sube.
- **Fases**, sin huecos, después de 30 s de calentamiento (1 VU, una iteración por segundo): base 90 s → subida 30 s → pico 90 s → bajada 30 s → recuperación 240 s. Unos 9 min por repetición.
- **Tasas:** altas 12/s de base y 260/s en el pico; mapa 15/s de base y 40/s en el pico (solo en `mixed`). Salen del ensayo de calibración (abajo): en esta máquina las cuatro mesetas del ensayo, hasta 240 altas/s, cumplen el SLO, así que el pico va al límite del pool y no hay indicios de que supere la capacidad de altas (ver "Calibración"). La base da al menos 100 muestras por ventana de 10 s, el mínimo del kit. Están en [`operations.json`](../../scripts/performance/exp3-spike/operations.json) y quedan en el `meta.json` de cada repetición.
- **Altas sin repetir posición:** el conjunto de 43.750 posiciones del experimento 2 (`pool-43750.json`, el de José), copiado en `scripts/performance/exp3-spike/samples.json`, que no se sube; `spike.js` comprueba su huella (`samplesSha256`). Cada alta usa una posición y su categoría, sin repetir en la repetición. La rejilla de 10.000 del experimento 1 limitaba el pico a unas 44 altas/s; con el pool, y la base a 12/s, llega a unas 260/s. El perfil se rechaza si puede programar más altas que posiciones.
- **Cuentas:** las 50 de ciudadano y las 10 de operador de la base de referencia (`ACCOUNTS=volume`).
- **Repeticiones:** tres por condición, alternando el orden (control, mixto, mixto, control, control, mixto).
- **Máquina:** la de Javi (#369). Se describe al medir: CPU con núcleos e hilos, RAM, disco, sistema operativo y recursos de Docker o WSL2.

## Análisis

La fase de cada muestra se saca del calendario: los escenarios empiezan al acabar la preparación (`setup()`), y cada fase empieza donde termina la anterior. Lo que termina en el margen final no cuenta.

- **Por fase y operación:** p50, p95 y p99, peticiones por segundo, errores HTTP y `dropped_iterations`, calculados con las muestras de esa fase. Entre repeticiones, la mediana con el mínimo y el máximo.
- **Vuelta a los SLO:** si en la subida o el pico se incumple el p95 o los errores de alguna operación (DD-007, 7.2; estricto, como el umbral `p(95)<800` del kit: 800 ms ya incumple), la primera ventana de 10 s después del pico en que las dos los cumplen otra vez. Si no se incumplen, se dice.
- **Recuperación HTTP:** la primera secuencia de **3 ventanas seguidas** de la recuperación, con al menos 100 muestras por operación, en que las dos operaciones tienen el **p95 como mucho un 20 % por encima** del de su fase base, los **errores como mucho un punto por encima** y las **peticiones por segundo dentro del 15 %** de la base. Se da desde el final del pico y desde el final de la bajada. Si no ocurre antes de terminar, "no recuperado en X s", nunca cero.
- **Recuperación interna:** k6 no la ve. Se mira en Grafana el trabajo pendiente del registro de eventos (`sli_outbox_pending`, `sli_outbox_oldest_age_seconds`) hasta que vuelve a su nivel de la fase base; sin esa métrica, "no verificable".

## Antes de medir

Condiciones del ensayo, que se comprueban y se anotan aquí antes de dar resultados (revisión de #373):

- **Las altas crecen la base durante la repetición.** Con estas tasas son unas 36.000 incidencias nuevas sobre las 10.000 de la referencia, así que el mapa de la recuperación consulta más datos que el de la fase base. La recuperación se mide frente a la base de la misma repetición: una parte de la diferencia puede ser este crecimiento y no el pico. Se anota el número de incidencias al principio y al final de cada repetición y, si el mapa de `control` no vuelve a su base sin pico en el mapa, se bajan las altas del pico en el ensayo. `run.sh` restaura la base al empezar cada repetición, así que el crecimiento no se acumula entre repeticiones.
- **Posiciones de las altas.** Son las del experimento 2, ya revisadas por José. Aun así, en cada repetición se anotan los candidatos a duplicado creados (`select count(*) from duplicate_candidates` antes y después).
- **Metadatos completos.** `spike-report.mjs` no da tabla si a alguna repetición le falta el SHA limpio, la huella de los datos verificados, la máquina, las versiones o `endedAt` (sin terminar), ni si se repite un `runId` o un número de repetición.

## Calibración

Un ensayo corto solo de altas, con el adaptador del experimento 2, para saber cuántas altas por segundo aguanta esta máquina: rampa de 60 a 240 altas/s en cuatro mesetas de 20 s ([`calibration-create.json`](../../scripts/performance/exp3-spike/calibration-create.json)), unos 4 min. No es una medida oficial del experimento 2. Se hace con el mismo entorno que las repeticiones del 3, sin los límites de CPU de la campaña del 2: con el entorno de medida arrancado y `pool-43750.json` en `scripts/performance/exp2-capacity/`:

```bash
cp scripts/performance/exp2-capacity/pool-43750.json scripts/performance/exp2-capacity/samples.json
node scripts/performance/block2/capacity-config.mjs scripts/performance/exp3-spike/calibration-create.json \
  scripts/performance/exp2-capacity/samples.json --condition exp3-calibration > scripts/performance/exp2-capacity/operations.json
scripts/performance/run.sh exp2-capacity 1 --condition exp3-calibration --size 10000
DIR="$(ls -d scripts/performance/results/exp2-capacity/exp3-calibration/*-r1 | tail -1)"
for level in 1 3 5 7; do
  node scripts/performance/block2/kit-results-cli.mjs run --operation create_incident --scenario "capacity_${level}_measure" \
    --meta "$DIR/meta.json" --summary "$DIR/create_incident/summary.json"
done
```

La capacidad sostenida es la meseta más alta que cumple el p95 y los errores del SLO sin `dropped_iterations`. La base de altas se queda muy por debajo y el pico se pone por encima, hasta el límite del pool (unas 260/s). Si las cuatro mesetas cumplen, el pico va al límite del pool y se anota que no supera la capacidad.

Resultado (2027-01-01, PC de Javi, `cb2331e9`, una repetición, no oficial):

| Meseta | Altas/s servidas | p50 (ms) | p95 (ms) | p99 (ms) | Errores | `dropped_iterations` | SLO |
|---|---|---|---|---|---|---|---|
| 60/s | 60,05 | 9,1 | 16,5 | 21,7 | 0 % | 0 | cumple |
| 120/s | 120,05 | 7,8 | 11,7 | 16,1 | 0 % | 0 | cumple |
| 180/s | 180,05 | 7,7 | 22,9 | 42,0 | 0 % | 0 | cumple |
| 240/s | 240,05 | 7,1 | 16,9 | 92,4 | 0 % | 0 | cumple |

Las cuatro mesetas cumplen. Con una repetición y mesetas de 20 s es una carga candidata de esta máquina, no una capacidad sostenible acreditada; basta para ver que el pico no puede pasar de lo que aguanta, porque el pool no deja ir más allá de 260/s. Tampoco se traslada a esta máquina la capacidad del experimento 2 (#449), medida con otras cuotas de CPU. El pico se queda en el límite, 260/s, unas 22 veces la base; la p99 ya sube en la última meseta (92 ms). Así, el experimento mide si el sistema absorbe un pico de altas muy grande (y, en `mixed`, con el mapa también en pico) y cuánto tarda en volver, no qué pasa al pasar de la capacidad. Se anota como limitación en el informe. Las repeticiones se hacen con el mismo entorno que el ensayo, sin límites de CPU, y cada una anota los candidatos a duplicado creados, porque posiciones distintas no evitan candidatos cercanos.

## Cómo reproducirlo

Con la `v0.2.2`, la plantilla `urbanpulse_ref_10000` verificada y el entorno de medida arrancado (README del kit):

```bash
cp scripts/performance/exp2-capacity/pool-43750.json scripts/performance/exp3-spike/samples.json
scripts/performance/run.sh exp3-spike 1 --condition control
scripts/performance/run.sh exp3-spike 1 --condition mixed
# … hasta tres de cada una, alternando el orden
node scripts/performance/block2/spike-report.mjs scripts/performance/results/exp3-spike/control \
  scripts/performance/results/exp3-spike/mixed > docs/informe-calidad/resultados/exp3-pico.md
```

`spike-report.mjs` no da tabla si las repeticiones no son comparables (código, datos, kit, máquina, parámetros) o si falta alguna.
