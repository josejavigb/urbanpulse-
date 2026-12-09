# Contratos provisionales de adaptación y análisis offline · Bloque 2

Issue #184 · [Spec/plan](../../../docs/specs/search/010-adaptacion-analisis/spec.md) · [Plantilla](../../../docs/specs/search/010-adaptacion-analisis/informe-template.md).

Kit real publicado en #338 (Nacho), pendiente de revisión. `kit-results.mjs` y su CLI conectan las salidas existentes con B2; el descriptor anterior se conserva como preparación histórica. El DD-007 orienta la integración: kit, autenticación, métricas y SLO de Nacho; dataset/restauración de José; capacidad de Juanjo y pico de Javi. No hay runner, HTTP, autenticación, instalación de k6, exportador ni restauración propios, campaña oficial ni SLO por defecto.

## Adaptador de resultados reales · #238/#338

`normalizeKitWindows`: nombres oficiales → create/map, etiquetas y tiempos UTC conservados. Solo ventanas completas de 10 s, `verifiable=true` y ≥100 muestras acreditan latencias/rates para análisis. Las parciales conservan conteos y `reportedMetrics`, pero sus métricas de decisión son nulas; los drops ausentes nunca se inventan como cero. No se recuperan datos que el exportador haya descartado.

`normalizeKitRun`: lee percentiles oficiales y veredictos del resumen de la operación en phase=measure. Se requieren los tres percentiles, error HTTP, checks y sus thresholds. Un fallo funcional no se suma al error HTTP. Throughput usa la duración acreditada en `meta.parameters.measure` (formato del kit) o `measureSeconds`; sin ella es nulo. Un `--measure-seconds` que contradice el manifiesto se rechaza, no sustituye el denominador. Sin métrica propia de drops, drops nulos (no se atribuyen los globales a una operación por suposición).

`evaluateCapacityLevels`: tres repeticiones únicas y comparables por nivel, con `meta.parameters.capacity = {load, loadUnit, singleLevel: true}`. Una ejecución que atraviesa varios niveles no aporta un resumen independiente para cada uno. La capacidad observada es el último nivel ensayado que cumple todos los thresholds oficiales en todas las repeticiones; se informa por separado el primer incumplimiento y la variabilidad. Datos/campañas incompatibles devuelven notVerifiable y no un punto de capacidad. Esto no es una búsqueda del máximo físico ni certifica una campaña oficial.

Uso sin red ni escritura de resultados oficiales:

```bash
node scripts/performance/kit/windows.mjs ruta/samples.json.gz > /tmp/windows.json
node scripts/performance/block2/kit-results-cli.mjs windows --input /tmp/windows.json --operation incident_map
node scripts/performance/block2/kit-results-cli.mjs run --meta ruta/meta.json --summary ruta/incident_map/summary.json --operation incident_map --measure-seconds 120
node scripts/performance/block2/kit-results-cli.mjs capacity --input ruta/index.json --operation incident_map
```

La primera orden requiere #338 disponible; no está copiada aquí. El índice es una lista de `{load, loadUnit, runs:[{meta, summary, measureSeconds}]}`; rutas relativas al índice. Todas las rutas apuntan a artefactos ya recogidos por el kit. No son un comando de carga ni configuran las tasas finales. SHA, dataset, kit/SLO, recursos, cuentas y parámetros deben coincidir entre repeticiones; diferencias entre niveles se limitan a `parameters.capacity`.

Fixture `fixtures/kit-338-windows.json`: datos **sintéticos de contrato**, generados con computeWindows de #338/deecba58 (101 puntos a 100 ms, una carga constante), no resultados de Málaga ni de una medición. La revisión de #338 conserva pendientes los problemas reproducidos de mezcla de niveles, drops sin respuestas/al final y validación del informe común.

## Adaptación al kit

adapter-contract.mjs recibe el plan de escenarios de #183 como dato y declaraciones inyectadas. No importa ni copia su generador:

```js
const descriptor = prepareIntegration(scenarioPlan, {
  references: kitReferences,
  execByOperation: kitExportedFunctionNames,
  thresholds: kitThresholds,
});
```

Es un esquema de conexión, no un programa ejecutable sin kit. execByOperation relaciona create/map con los nombres exportados reales del kit. La función solo cambia nombres y compone opciones; no llama a funciones o resuelve referencias.

| Referencia simbólica | Quién la suministra / función del adaptador futuro |
|---|---|
| authenticationRef | Nacho: obtención/renovación común del JWT; fuera del tiempo HTTP medido |
| baseUrlRef | Nacho: destino de ensayo, no URL/credencial embebida aquí |
| usersRef | Nacho: cuentas/roles por operación; mapa solo personal |
| sloRef y thresholds | Nacho/equipo: acuerdo versionado y reglas k6 inyectadas sin inventarlas |
| telemetryRef | Nacho: métricas/exportadores, nombres, unidades, relojes y salidas |
| datasetRef | José: snapshot/versionado y estado inicial |
| samplesRef | José: muestras de escritura; solo requerida para create |
| restorationRef | José: procedimiento y comprobante de restauración; B2 nunca lo ejecuta |

Las referencias son identificadores lógicos (letras, dígitos, puntos, barra, #, @, guion), no tokens/contraseñas/URLs. No guardar valores de secretos en manifiestos o informes.

Salida: options.scenarios, thresholds solo si existen, referencias, windows/adapterParameters, missingBindings y bindingsComplete. Un descriptor completo **no prueba disponibilidad ni habilita una medición**: executionEvidence siempre es false. Los hooks ausentes conservan los nombres provisionales y se señalan. El adaptador real aún debe resolver recursos, credenciales, muestras, checks, restauración y salida mediante el kit.

## Procedencia y normalización

El normalizador concreto de arriba lee las salidas publicadas de Nacho. Las utilidades anteriores no se convierten en recolectores ni cambian el formato del kit.

Separar create/map y fase, conservar petición iniciada/completada, errores HTTP/semánticos sin doble conteo y convenio temporal. Identificar cada entrada por tag/SHA, snapshot, hardware, kit, perfil, operación, fase y repetición. measurementId identifica versión de normalizador, criterio de fallo, estimador y asignación temporal; no comparar entradas con convenios diferentes.

Datos de cliente: k6, normalizados con procedencia del archivo original. Datos de servidor: exclusivamente observabilidad de Nacho. Una etiqueta source o un booleano no acredita por sí mismo el dato: hay que conservar artefacto y origen en el informe. Los tests solo usan fixtures sintéticas.

## Estadísticos: analysis.mjs

### summarizeWindow

Entrada:
- durationSeconds > 0, latenciesMs: una duración finita no negativa por petición completada en la ventana.
- failedRequests: número de esas peticiones que fallaron (HTTP o semántica), o null si falta.
- droppedIterations: conteo independiente, o null.
- scheduledIterations: llegadas programadas en esa ventana, o null si no se conoce/no corresponde a modelo abierto.
- startedIterations: contador independiente opcional; no se presupone igualdad con completadas en una ventana, por peticiones que cruzan sus bordes.

p50/p95/p99 oficiales: usar los del resumen de k6 para la misma operación/fase; no recalcularlos con summarizeWindow ni reconstruirlos a partir de otros percentiles. summarizeWindow conserva una utilidad provisional para fixtures y muestras crudas: ordenar una copia, posición (N−1)p, interpolación lineal tipo 7. No es un segundo estimador oficial del mismo ensayo. Las ventanas sin resumen propio requieren el contrato de muestras/estimador del kit de Nacho antes de su integración real. Vacío → null; una muestra cero medida sí es cero.

throughputRps = peticiones completadas / duración. errorRate = fallidas / completadas. dropRate = dropped / programadas, solo con denominador positivo. offeredRps = programadas / duración, o null. Son fracciones 0–1, no porcentajes; throughput cero con ventana vacía es válido, latencia/error cero no se inventan. Drops no se suman a fallos HTTP.

Los contadores deben venir de la misma selección temporal; no inferir scheduled como completed+dropped. Interrupciones, peticiones en vuelo, rounding y grace van por separado. No usar el rate global de todo k6 como denominador de una sola operación/fase.

### summarizeRepetitions

Entrada: valores individuales de un estadístico para una misma configuración/operación/fase. Devuelve valores, mediana, mínimo, máximo y rango con >=3 repeticiones completas; menos de tres o null se señalan y no generan resumen completo.

La mediana entre tres p95 NO es un p95 global. No promediar percentiles. Un global necesita muestras o histogramas compatibles; esta utilidad no los fusiona ni oculta repeticiones ausentes.

## Degradación y SLO: findCapacityPoints

Ventanas ordenadas, sin solapamiento:
`{operation, loadUnit, load, stable, startSeconds, endSeconds, metrics}`.
loadUnit es vus o iterations/s; no mezclar unidades/operaciones. stable debe ser booleano y solo true en mesetas. metrics incluye samples, p50Ms/p95Ms/p99Ms, throughputRps, errorRate, droppedIterations y dropRate (campos no medidos: null).

Política explícita:
- operation, minSamples y consecutiveWindows (K).
- baseline con suficientes muestras.
- degradation opcional: maxP95Ratio/maxP99Ratio, maxErrorRateIncrease o minThroughputRatio respecto a baseline.
- slo opcional: maxP95Ms, maxP99Ms, maxErrorRate, maxDropRate, minThroughputRps.

Sin política: notConfigured. Sin baseline válido para comparación relativa: missingBaseline. Máximos se incumplen con >, mínimos con <; igualdad cumple. Un criterio conocido incumplido basta para señalar breach; si ninguno incumple y falta otro, no se declara cumplimiento.

Punto observado: K ventanas completas contiguas que incumplen en el mismo nivel. Rampas, huecos, cambio de nivel, pocos datos o ventanas que cumplen reinician la secuencia. Se devuelven nivel y fin de confirmación; notObserved no significa capacidad ilimitada. incompleteData es true si no hay mesetas evaluables o hay secuencias válidas de menos de K ventanas, además de métricas ausentes; false exige evidencia suficiente y no demuestra capacidad ilimitada.

DD-007: si no se confirma un punto y la evidencia es incompleta, status=notVerifiable (no verificable); notObserved queda reservado a evidencia suficiente sin punto observado. Un punto confirmado con incompleteData advierte que no se acredita que sea el primero real. Las etiquetas oficiales del kit son create_incident/incident_map; create/map siguen siendo claves internas provisionales y no deben exportarse como nombres oficiales. La adaptación real debe mapearlas explícitamente.

## Recuperación: findRecovery

Ventanas ordenadas con startSeconds/endSeconds, phase=recovery, baselineLoad=true, operations.create/map y asyncState. Solo se evalúan ventanas completas posteriores al fin de bajada. No usar la espera grace como nueva observación.

Política obligatoria para evaluar: baseline por ambas operaciones, minSamples, K, latencyMetric (p50Ms/p95Ms/p99Ms según acuerdo), maxLatencyRatio, maxErrorRateIncrease, throughputRelativeTolerance, peakEndSeconds, rampDownEndSeconds y observationEndSeconds. Sin política no se evalúa.

Ambas operaciones deben tener suficientes muestras y cumplir simultáneamente latencia máxima relativa, error máximo basal + tolerancia y throughput dentro de la banda relativa basal. Baseline de latencia/throughput cero o ausente no permite confirmar por ratios. No se fija ningún valor de tolerancia real en el código.

HTTP e interna se calculan por separado. asyncState=baseline solo puede normalizarse desde métricas reales de tareas/eventos (niveles/edad acordados); elevated indica retraso y null falta de evidencia. CPU baja o un 201 no bastan para marcar baseline asíncrona.

Se informa comienzo de la secuencia y fin de ventana K de confirmación. Los tiempos principales se calculan desde fin de pico y fin de bajada **hasta confirmación**, no se retrotraen al comienzo de la ventana. Se trata de la primera secuencia observada; no garantiza ausencia de recaídas posteriores.

Sin confirmación y con datos HTTP incompletos, http y full devuelven notVerifiable; incluye ausencia de fase de recuperación o comienzo de observación tardío. notObserved significa que se observó el horizonte completo con evidencia suficiente sin recuperación confirmada. Sin evidencia asíncrona: full=notVerifiable. El horizonte censoredAtSeconds se conserva en ambos casos. No hay recuperación cero por datos ausentes ni extrapolación. El modelo interno no sustituye el formato real de ventanas de 10 s ni las métricas sli_outbox_pending/sli_outbox_oldest_age_seconds del kit.

## Control/mixto: compareControl

Entrada: variante create-control/mixed, metrics y context. Igualdad obligatoria de:
appSha, snapshotId, hardwareId, kitVersion, writeProfileId, mapQueryId, timelineId, measurementId, operation, phase y repetition.

Cada referencia debe acreditar sus parámetros efectivos, no solo tener un nombre. snapshotId es el estado restaurado común; los comprobantes individuales se conservan aparte. writeProfileId/calendario iguales garantizan comparación de altas; el perfil del mapa varía deliberadamente en el pico.

Metadatos distintos/vacíos → notComparable. Para cada métrica, delta absoluto=mixed−control; relativo=(mixed−control)/control. Control cero o datos ausentes → relativo null, nunca infinito. errorRate usa diferencia de fracciones; multiplicar por 100 solo para presentar puntos porcentuales. Comparar cada pareja de repetición antes de describir variabilidad.

## Observabilidad: telemetry.mjs

alignObservability(windows,samples):
- windows: startMs/endMs, UTC epoch milisegundos enteros, intervalos [inicio,fin), sin solapamiento.
- samples: seriesId, metric, unit, kind (gauge/counter), source=observability, atMs, value.
- Una instancia/combinación de etiquetas constituye su propia seriesId. Nombres/unidades los declara Nacho: no asumir que CPU sea cores o % ni sumar instancias automáticamente.
- Conservar puntos y cobertura, min/máximo para gauges; no interpolar huecos ni promediar muestras irregulares como media temporal.
- Counter delta y tasa solo con >=2 puntos y sin reset, usando su intervalo realmente cubierto. No se extrapola a toda la ventana. Reset en un borde se conserva en la ventana receptora; sin evidencia previa no puede descartarse un reset no observado.
- Series sin muestras en una ventana: samples=0 y valores null. Una serie nunca aportada no se inventa: se marca no medida en el informe.
- Unidades incompatibles, datos no finitos o timestamp repetido en una serie se rechazan.

El kit debe aportar relojes UTC sincronizados y desfase conocido antes de correlacionar. Alinear no corrige desfase ni demuestra causalidad. Usar paneles comunes para relacionar temporalmente latencia/drops con CPU/memoria/GC, Hikari/conexiones/esperas, PostgreSQL, colas/ejecutores y atraso de contexto/duplicados. Si una métrica no existe, registrar la hipótesis como pendiente y sus alternativas, no como cuello de botella.

## Uso y verificación

```bash
node --test 'scripts/performance/block2/**/*.test.mjs' 'scripts/demo-data/**/*.test.mjs'
```

No hay comando de carga o recogida propios. La CLI solo analiza artefactos existentes. La plantilla del informe sigue sin resultados oficiales; no se ejecuta la campaña antes de la etiqueta congelada.
