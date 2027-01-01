# Protocolo provisional · Experimentos 2 y 3

**Exp2, acuerdo definitivo29/12:** [matriz y comandos Windows](campaign-v021/README.md).
Nacho aprueba #414: mapa50/100VUs con10cuentas, cerrado10/25/50/100 y abierto
40/80/160/320. Altas10/25/50VUs, fijo10/20/40 y creciente10/20/40. Once
configuraciones ×3repeticiones; kit1.1.0, aplicación/datasetv2/HS256 iguales
a v0.2.0. No medir hasta tagv0.2.1, igualdad efectiva del PC y cualificación320.
Los ejemplos restantes son diseño histórico, no cambian esta matriz.

Preparación de #182, no resultados. Ningún valor de carga de los ejemplos es definitivo.

> **Nota (2026-12-10):** con el reparto vigente (`docs/reparto.md`, Q2), el kit común de k6 es de Nacho (spec [`shared/002`](../../../../docs/specs/shared/002-kit-k6-y-linea-base/spec.md), #338): donde aquí dice Fernando para el kit, sus cuentas, sus métricas o sus SLO, léase Nacho. La capacidad sigue siendo de Juanjo y el pico, de Javi. Lo autorizó Juanjo en la revisión de #338.

## Diseño exacto

| Experimento | Ejecuciones independientes | Modelo y variable |
|---|---|---|
| 2A | create y map, por separado | ramping-vus: VUs crecientes con rampas y mesetas |
| 2B | create y map, por separado; una tasa por configuración | constant-arrival-rate: llegadas/s fijas durante meseta |
| 2C | create y map, por separado | ramping-arrival-rate: llegadas/s crecientes con rampas y mesetas |
| 3 control | altas con pico; mapa a tasa base | Dos escenarios concurrentes de llegada; cinco fases sincronizadas |
| 3 mixto | mismas altas; mapa también con pico | Dos escenarios concurrentes, mismo calendario y recursos que el control |

Una iteración futura = una operación de negocio, no login + varias peticiones. El kit acordará checks HTTP/semánticos, tags operation/scenario/phase/repetition y timeouts. Exp2 cerrado requiere pacing/think-time explícito del kit: cero y no cero no son comparables. No se comparan directamente VUs con RPS; el modelo cerrado reduce su tasa efectiva cuando sube la latencia.

Exp3 fases: baselineSeconds a tasas base; rampUpSeconds hasta tasas de pico; spikeSeconds constantes; rampDownSeconds hasta base; recoverySeconds a base. El grace final espera iteraciones ya iniciadas: no cuenta como ventana adicional de recuperación. Control conserva todas las tasas de altas; solo cambia la tasa del mapa durante el pico. Misma restauración y al menos tres repeticiones de cada variante; alternar orden control/mixto entre repeticiones.

Las cajas, filtros y limit del mapa se mantienen iguales en control/mixto y quedan en el manifiesto; seleccionar un conjunto fijo de áreas representativas desde muestras validadas, no generar cajas fuera de Málaga. Registrar fracción truncated y tamaño de respuesta: 200 con items vacíos o filtros distintos no equivale a la misma carga.

## Parámetros y precondiciones

| Entrada | Responsable |
|---|---|
| Tasas/etapas/duraciones, think-time, gracefulStop, repeticiones | Juanjo, con ensayo al llegar el kit; no valores finales ahora |
| preAllocatedVUs/maxVUs por operación y límites del generador | Juanjo con Fernando; dimensionar por tasa × duración de iteración observada más margen declarado |
| Base URL, JWT por rol, renovación, timeout y checks | Kit común de Fernando; no secretos en manifests/resultados |
| SLO por operación, percentiles, tasa de errores permitida | Fernando/equipo; no se inventan umbrales |
| Ventana estable, tolerancia frente a baseline, número de ventanas consecutivas, mínimos de muestras y plazo de observación | Parámetros de análisis acordados antes de medir |
| CPU/memoria/límites de contenedores, JVM, pool y ejecutores efectivos, ubicación del generador | Fernando |
| Snapshot, hash/ID, categorías activas, muestras urbanas, restauración y verificaciones | José |
| Tag congelado, SHA, misma máquina y estado inicial | Equipo |

Sin SLO puede describirse la curva observada, pero no afirmar cumplimiento/incumplimiento. Sin tolerancias/baseline no se declara recuperación ni punto de degradación cuantificado. Valores no disponibles se registran como no medidos, nunca como cero.

## Restauración y datos

1. Usar entorno aislado y procedimiento versionado de José; nunca producción.
2. Antes de cada repetición, parar carga y evitar consumidores activos durante restauración según su procedimiento. Restaurar la base coherente completa (incidencias, eventos durables, duplicados, contextos, auditoría, notificaciones y relaciones), no solo DELETE de incidents. No escribir SQL/infraestructura de restauración desde B2.
3. Restaurar también almacenamiento asociado si el dataset lo usa, y verificar recuentos/hash y catálogo. Dejar importaciones municipales, tareas programadas y SMTP en el mismo estado documentado en todas las repeticiones; no desactivar consumidores para mejorar resultados.
4. Arrancar y esperar estado estable/backlog basal; el reenvío de publicaciones pendientes al arrancar puede contaminar la línea base. Registrar cuánto falta si no se estabiliza.
5. Autenticar fuera de la medición; verificar vigencia para duración completa. Calentar, fijar instante UTC y lanzar el perfil mediante el futuro kit.
6. Terminar observación de recuperación/drenaje antes de restaurar otra vez. Etiquetar cada repetición por runId único, dataset y configuración.

Las muestras externas contienen id, categoryId, latitude y longitude. Consumo sin reemplazo mediante índice global único del escenario (incluidas instancias distribuidas); no usar contador por VU ni módulo del tamaño del pool. Si el pool se agota, abortar e invalidar el ensayo, no dar por completada una iteración sin HTTP.

La comprobación JS es solo estructural. José debe acreditar municipio y distribución, categorías representativas y proximidad a datos existentes/nuevos de la misma categoría dentro de la ventana de duplicados. Títulos únicos no evitan duplicados por distancia/categoría. No se exige una Málaga artificialmente libre de duplicados: se evita concentrarlos por error y se registra su proporción. Usar shared.geo existente para validación espacial, sin duplicar Haversine en JS.

## Métricas y análisis

Por repetición, operación y ventana: peticiones iniciadas/completadas, éxitos/fallos HTTP y semánticos (codes), p50/p95/p99 y duración de iteración, duración total HTTP y sus componentes, throughput observado y ofrecido, VUs activos/máximos, dropped_iterations e iteraciones interrumpidas. No agrupar login con alta/mapa ni mezclar latencias de ambas operaciones.

Para llegada fija: programadas = rate × duración en timeUnit. Para rampas: integrar la función de tasa por tramos (área trapezoidal) y usar además los contadores reales del kit; redondeos y gracefulStop pueden afectar la contabilidad. No sumar dropped a errores HTTP: son iteraciones no iniciadas, sin respuesta del servidor. Reportar denominador, modelo, escenario y la carga que efectivamente llegó. En closed-loop, un menor RPS no equivale automáticamente a dropped_iterations.

Dimensionar VUs por duración de iteración, no solo p95 HTTP; registrar CPU/memoria/red y agotamiento de VUs del generador. Si este limita, el ensayo no permite atribuir saturación al backend. No ajustar maxVUs silenciosamente entre repeticiones.

Capacidad: comparar mesetas estables con baseline de la misma operación/dataset; mostrar el primer nivel donde aparece degradación sostenida según tolerancia/ventanas acordadas, y por separado el primer incumplimiento de SLO. No concluir por un solo outlier o durante una rampa. Si nunca se incumple, solo se ha probado hasta ese nivel, no capacidad infinita.

Pico: medir altas con la misma carga ofrecida en control y mixto; reportar diferencia de sus p50/p95/p99, errores, throughput y drops por fase. Separar duración del HTTP de retraso de procesamiento de eventos; 201 no demuestra que terminó el contexto.

Recuperación HTTP: desde el final de la meseta de pico, incluyendo bajada, hasta la primera secuencia de K ventanas completas con carga base, muestras suficientes, percentil/errores/throughput dentro de las tolerancias acordadas frente a su propia baseline. Informar también desde final de bajada para evitar ambigüedad. Deben recuperarse altas y mapa; un valor faltante invalida la ventana. Si no se observa antes del plazo: «no recuperado durante X s», no cero ni extrapolación.

Recuperación interna: además del HTTP, backlog/edad de publicaciones pendientes y consumidores de contexto/duplicados/avisos deben volver al nivel basal con métricas de Fernando. Si no están disponibles solo puede declararse recuperación HTTP; recuperación completa queda «no verificable». No confundir notificaciones con un efecto garantizado de todas las altas.

Hipótesis por correlación temporal con métricas disponibles:
- PostgreSQL: CPU, I/O, consultas lentas, espera/bloqueos y planes; sin introducir índices.
- Hikari: conexiones activas/inactivas/pendientes y tiempo de adquisición; observar configuración efectiva, no asumir el tamaño.
- Ejecutores: hilos activos, cola/edad, rechazos y CPU/GC.
- Consumidores: ritmo, retraso y eventos incompletos; el registro durable y HTTP comparten recursos.
Una correlación es hipótesis, no causalidad ni cuello de botella demostrado. Sin métrica no se sustituye por una suposición.

## Resultados y variabilidad

Conservar manifest sin secretos: tag/SHA, fecha UTC, máquina/recursos, versión kit/k6/Java/PostgreSQL, perfil/hash/configuración, snapshot/hash/restauración, importaciones/SMTP/tareas, roles, pool de muestras/versionado, IDs de repetición y rangos temporales. Guardar resultados mediante el formato/path que defina Fernando, no un exportador propio.

Tabla por operación/fase/repetición: carga ofrecida, efectiva, p50/p95/p99, errores, drops y recuperación HTTP/interna. Al menos tres repeticiones por configuración, mostrando valores individuales y mediana/rango entre repeticiones; no promediar percentiles ni sumarlos entre ventanas. Un percentil global exige muestras/histograma compatible del kit.

| Perfil/configuración | Repetición | Operación/fase | Ofrecidas/s | Completadas/s | p50/p95/p99 | Errores | Drops | Recuperación HTTP/interna | Limitaciones |
|---|---|---|---|---|---|---|---|---|---|
| Sin ejecutar | — | — | — | — | — | — | — | — | Kit, métricas, dataset y congelación pendientes |
