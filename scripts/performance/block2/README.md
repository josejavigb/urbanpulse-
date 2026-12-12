# Bloque 2 · Preparación provisional de capacidad y pico

La continuación real de capacidad (#238/#340) ya conecta con el kit #338 corregido: `capacity-config.mjs` genera operations.json para el runner común, `capacity.js` consume sus operaciones/autenticación/SLO, y `kit-samples-cli.mjs`/`kit-results-cli.mjs` analizan por escenario/nivel sin perder descartes. Instrucciones y límites en [ANALYSIS.md](ANALYSIS.md#integración-ejecutable-con-el-kit-corregido-238338340-2026-12-11). Kit de Nacho, capacidad de Juanjo y pico de Javi; no se implementa aquí un ejecutor del pico.

Spec/plan y protocolo: [search/009](../../../docs/specs/search/009-capacidad-picos/spec.md).
Issue #182. RF08 sigue separado en PR #181.

> **Nota (2026-12-10):** con el reparto vigente (`docs/reparto.md`, Q2), el kit común de k6 es de Nacho (spec [`shared/002`](../../../docs/specs/shared/002-kit-k6-y-linea-base/spec.md), #338): donde aquí dice Fernando para el kit, sus cuentas, sus métricas o sus SLO, léase Nacho. La capacidad sigue siendo de Juanjo y el pico, de Javi. Lo autorizó Juanjo en la revisión de #338.

## Qué se puede ejecutar ahora

Solo previsualización offline y pruebas de lógica. No se instala k6, no hay HTTP, login, restauración ni mediciones.

```bash
node scripts/performance/block2/preview.mjs --config scripts/performance/block2/examples.json --profile capacityVus
node scripts/performance/block2/preview.mjs --config scripts/performance/block2/examples.json --profile capacityConstant
node scripts/performance/block2/preview.mjs --config scripts/performance/block2/examples.json --profile capacityRamping
node scripts/performance/block2/preview.mjs --config scripts/performance/block2/examples.json --profile spikeMixed
node scripts/performance/block2/preview.mjs --config scripts/performance/block2/examples.json --profile spikeCreateControl
node --test 'scripts/performance/block2/**/*.test.mjs'
```

examples.json contiene cifras sintéticas de prueba, no niveles finales. Los perfiles Exp2 usan map como ejemplo: cambiar operation a create produce la otra ejecución independiente. No ejecutar todos los perfiles simultáneamente.

## Módulos adaptables al kit de Fernando

- scenarios.mjs: buildScenarioPlan recibe parámetros explícitos y devuelve scenarios con sintaxis de opciones k6, ventanas relativas y provisional=true. No es un script k6 ejecutable: faltan los hooks del kit y su instrumentación.
- phaseAt asigna una fase sin consultar reloj ni red; el adaptador aportará tiempo transcurrido, UTC y tags comunes. Solicitudes iniciadas/completadas en fases distintas se contabilizan según la convención acordada y se guardan ambos tiempos.
- payloads.mjs: validateSamples comprueba estructura/duplicados una vez fuera de medición; createPayload usa índice global y una sola muestra O(1), sin copiar todo el dataset por petición.
- preview.mjs: valida y muestra JSON, código de salida 2 si hay error; no admite --run. No genera resultados ni umbrales.

createIncident/readMap son nombres provisionales de funciones exportadas por el futuro adaptador, no un contrato impuesto al kit. Fernando decide ubicación definitiva, auth, checks, timeouts, recursos, métricas y resultados. El kit aplica pacingSeconds en el modelo cerrado; no es una opción nativa k6. En llegada abierta no añadir think-time que cambie la semántica de una iteración.

Las muestras las entrega José: [{id,categoryId,latitude,longitude}, ...], con categorías activas, municipio acreditado y orden intercalado/semilla documentados para no concentrar las primeras escrituras en puntos vecinos. Las fixtures de tests son explícitamente sintéticas y no un dataset municipal validado.

No usar un contador por VU ni iteration % samples.length: usar índice global único del escenario en todas las instancias. Un runId por repetición y scenarioId evitan títulos repetidos entre ejecuciones; preservar ambos en el manifiesto. Si hay varias fuentes de escritura, usar particiones de muestras disjuntas. Pool agotado o reinicio de índices invalida la ejecución; el adaptador deberá abortarla, no capturar el error y omitir la petición.

La validación JS no garantiza separación en metros ni que el punto esté dentro del municipio: requiere aceptación de José con las geometrías y shared.geo existentes. No hay otro Haversine en JS.

## Antes de conectar o medir

1. Kit y ADR de observabilidad de Fernando, interfaz de funciones, autenticación y métricas.
2. RF08 integrado o versión de ensayo claramente identificada, sin cambiar su contrato.
3. Dataset/snapshot/muestras y restauración verificable de José; calibrar presupuesto de muestras para la máxima carga prevista. En closed-loop no se puede deducir el número de altas solo de VUs/duración.
4. Ensayo de dimensionamiento del generador, preAllocatedVUs/maxVUs, ventanas, SLO y tolerancias acordadas. No ajustar silenciosamente para ocultar drops.
5. Aplicación final congelada, misma máquina/base y >=3 repeticiones para resultados finales.

El [protocolo](../../../docs/specs/search/009-capacidad-picos/protocolo.md) define control/mixto, restauración, p50/p95/p99, dropped_iterations, recuperación HTTP/interna y plantilla de resultados. No hay aún evidencia de capacidad ni cuello de botella demostrado.
