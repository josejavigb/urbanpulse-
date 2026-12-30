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
- **Tasas (provisionales):** altas 12/s de base y 40/s en el pico; mapa 15/s de base y 40/s en el pico (solo en `mixed`). Se fijan con un ensayo y con lo que diga el experimento 2 antes de medir: el pico tiene que superar lo que el sistema aguanta sostenido. La base da al menos 100 muestras por ventana de 10 s, el mínimo del kit. Están en [`operations.json`](../../scripts/performance/exp3-spike/operations.json) y quedan en el `meta.json` de cada repetición.
- **Altas sin repetir posición:** la misma rejilla de 10.000 posiciones del experimento 1, a unos 90 m entre sí, para que la detección de duplicados no crezca de forma artificial. El perfil se rechaza si puede programar más altas que posiciones.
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

- **Las altas crecen la base durante la repetición.** Con las tasas actuales son unas 9.000 incidencias nuevas sobre las 10.000 de la referencia, así que el mapa de la recuperación consulta más datos que el de la fase base. La recuperación se mide frente a la base de la misma repetición: una parte de la diferencia puede ser este crecimiento y no el pico. Se anota el número de incidencias al principio y al final de cada repetición y, si el mapa de `control` no vuelve a su base sin pico en el mapa, se bajan las altas del pico en el ensayo. `run.sh` restaura la base al empezar cada repetición, así que el crecimiento no se acumula entre repeticiones.
- **La rejilla de las altas no es un reparto municipal representativo.** Las posiciones están separadas unos 90 m, pero eso no garantiza que no salgan candidatos a duplicado (radio de 100 m) frente a las incidencias de la referencia. Antes de medir se revisa con José su reparto, categorías y cercanía a la referencia, y en cada repetición se anotan los candidatos creados (`select count(*) from duplicate_candidates` antes y después).
- **Metadatos completos.** `spike-report.mjs` no da tabla si a alguna repetición le falta el SHA limpio, la huella de los datos verificados, la máquina, las versiones o `endedAt` (sin terminar), ni si se repite un `runId` o un número de repetición.

## Cómo reproducirlo

Con la `v0.2.1`, la plantilla `urbanpulse_ref_10000` verificada y el entorno de medida arrancado (README del kit):

```bash
scripts/performance/run.sh exp3-spike 1 --condition control
scripts/performance/run.sh exp3-spike 1 --condition mixed
# … hasta tres de cada una, alternando el orden
node scripts/performance/block2/spike-report.mjs scripts/performance/results/exp3-spike/control \
  scripts/performance/results/exp3-spike/mixed > docs/informe-calidad/resultados/exp3-pico.md
```

`spike-report.mjs` no da tabla si las repeticiones no son comparables (código, datos, kit, máquina, parámetros) o si falta alguna.
