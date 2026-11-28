# Informe · Exp2 / Exp3 · plantilla sin resultados

Estado: SIN EJECUTAR. No sustituir los campos ausentes por cero. Archivo para incorporar al informe común de Nacho, no un informe global paralelo. Capacidad: Juanjo; pico: Javi; dataset y restauración: José. Los percentiles oficiales proceden de k6, con estimador y selección temporal identificados.

## 1. Configuración y procedencia

- Experimento/modelo/variante/operación: —
- Tag congelado y SHA / kit y k6 / fechas UTC: —
- Máquina, límites de recursos, generador, Java/PostgreSQL: —
- Perfil/hash, tasas ofrecidas, VUs, pacing, timeouts y grace: —
- Ventanas de calentamiento, medida, pico y recuperación: —
- SLO por operación y fuente del acuerdo: — (no evaluable si faltan)
- Políticas de degradación/recuperación: percentil, tolerancias, K ventanas, muestras mínimas y horizonte: —
- Convención de asignación temporal (inicio/completado), relojes y desfase: —
- Versiones del normalizador, método de cuantiles y datos originales: —
- Referencias de autenticación/usuarios, sin credenciales: —

## 2. Estado inicial y repetición

- Snapshot/hash, volumen y reparto representativo: —
- Restauración: procedimiento/versionado, comprobante/UTC y verificación de recuentos: —
- Muestras de Málaga: fuente/hash, aceptación espacial, categorías y orden/semilla: —
- Importación, SMTP, tareas, SQL logging y consumidores: —
- Backlog y estabilidad basal, errores previos y calentamiento: —
- Repetición: — (mínimo tres por configuración; control/mixto emparejados)
- Desviaciones de configuración, agotamiento de datos o límite del generador: —

## 3. Datos de k6

| Perfil | Repetición | Operación/fase/nivel | N | Ofrecidas/s | Completadas/s | p50/p95/p99 ms | Errores/N | Drops/programadas | Interrumpidas | Truncated mapa |
|---|---|---|---|---|---|---|---|---|---|---|
| Sin ejecutar | — | — | — | — | — | — | — | — | — | — |

Peticiones completadas incluyen fallos medidos; una iteración no iniciada no es un error HTTP. Distinguir status HTTP y fallos semánticos sin contar dos veces una petición. Sin denominador, proporción no disponible. Login/setup fuera de la operación. No comparar latencias mezcladas de altas/mapa.

## 4. Variabilidad

| Configuración/operación/fase | Estadístico | Repetición 1 | Repetición 2 | Repetición 3 | Mediana entre repeticiones | Mínimo–máximo | Limitaciones |
|---|---|---|---|---|---|---|---|
| — | — | — | — | — | — | — | — |

La mediana de tres p95 describe esos tres estadísticos, no el p95 global de todas las peticiones. No promediar percentiles ni mezclar histogramas incompatibles. Con una repetición ausente o menos de tres, resultado incompleto.

## 5. Capacidad, pico y recuperación

- Primer nivel observado con degradación sostenida: —; regla, K, muestras y ventanas de confirmación: —
- Primer nivel observado de incumplimiento SLO: —; separado de degradación; si no hay SLO: NO EVALUABLE.
- Límites alcanzados sin incumplimiento: — (no capacidad infinita).
- Diferencia control/mixto por repetición y operación: —; validar SHA/dataset/máquina/kit/perfil de altas/cajas del mapa/calendario.
- Fin de meseta de pico / fin de bajada: —
- Recuperación HTTP: —; comienzo de la secuencia y fin de ventana de confirmación, tiempo desde ambos hitos.
- Recuperación completa (HTTP + consumidores): —; métricas que lo acreditan.
- Si no se observa: NO OBSERVADA DURANTE — s; si faltan métricas: NO VERIFICABLE, no cero.

## 6. Datos de observabilidad (Nacho)

| Serie real / instancia / unidad / tipo | Fuente/exportador | Baseline | Durante pico/nivel | Recuperación | Cobertura UTC / huecos / resets |
|---|---|---|---|---|---|
| CPU / memoria / GC | — | — | — | — | — |
| Hikari activas/pendientes/adquisición | — | — | — | — | — |
| PostgreSQL conexiones/esperas/I/O/consultas | — | — | — | — | — |
| Ejecutores/colas/rechazos | — | — | — | — | — |
| Eventos pendientes/edad; contexto y duplicados | — | — | — | — | — |

Son conceptos por mapear a nombres y unidades reales, no métricas que ya existan. No sumar instancias, unidades o contadores de distinto significado. Un reset deja la tasa del intervalo sin evaluar; no interpolar huecos.

## 7. Gráficas necesarias

1. Carga ofrecida/completada y drops a lo largo del tiempo, por operación.
2. p50/p95/p99 y errores por operación; sombrear calentamiento/rampas/mesetas y pico.
3. Exp2: nivel de carga frente a latencia/throughput/errores; superponer SLO solo si está acordado.
4. Exp3: control/mixto alineados por fases, con misma carga de altas; recuperación confirmada o censurada.
5. Paneles de servidor en el mismo eje UTC: CPU/memoria, Hikari, PostgreSQL y tareas asíncronas; separar unidades.
6. Dispersión/rango de al menos tres repeticiones, sin ocultar ejecuciones fallidas.

Adjuntar artefactos originales y gráficas exportadas desde las herramientas comunes; esta plantilla no instala biblioteca gráfica ni exportador.

## 8. Observaciones, hipótesis y conclusión

- Observación medida y fuente concreta: —
- Hipótesis compatible (no cuello demostrado): —
- Evidencia temporal y posibles retardos/relojes: —
- Explicaciones alternativas, incluido generador limitado o dataset no representativo: —
- Métrica/experimento que falta para contrastarla: —
- Conclusión que permiten los datos y límites de validez: —

Sin métricas reales, esta sección permanece sin conclusiones.
