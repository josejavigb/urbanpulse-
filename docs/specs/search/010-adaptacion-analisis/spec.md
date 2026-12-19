---
estado: implementada
modulo: search
rf: [RF03, RF08]
autor: Juanjo
fecha: 2026-11-15
---

# 010 · Adaptación y análisis offline de capacidad y pico

Issue [#184](https://github.com/josejavigb/urbanpulse-/issues/184). Preparación anterior: [#183](https://github.com/josejavigb/urbanpulse-/pull/183).

> **Estado (2026-12-19):** implementada como hito de adaptación y análisis (#185 y #340 integradas). La campaña oficial (#238) y sus resultados siguen abiertos.

## Objetivo y autorización

Actualización autorizada 2026-12-11 (#238/#340): enlazar los perfiles existentes al kit real corregido #338, sin reemplazar auth/runner/restauración. Consumir scenario/complete y summaries por nivel declarado en meta. Separar calentamiento, rampas no estables y mesetas, con gracefulStop entre escenarios para no mezclar respuestas tardías. Reusar exactamente SLO/checks oficiales. Conservar descartes por escenario, incluso sin respuestas. El campo profile y los niveles/duraciones quedan en meta; tres repeticiones comparables siguen siendo obligatorias. El calentamiento técnico por defecto es 30 s/1 VU (configurable en duración), no un SLO ni una tasa oficial.

El script ejecutable solo pertenece a capacidad (Juanjo); no implementa el pico de Javi. Las altas requieren pool externo validado por José, particiones disjuntas, huella y aborto al agotarse. Mapas usan operador; altas ciudadano, compatibles con #333. La prueba corta valida integración, nunca capacidad oficial antes de #234. #338 no integrada aún: se verifica contra su SHA en árbol separado y se mantiene la dependencia explícita para ejecutar desde develop.

Preparar contratos puros para el kit y utilidades de análisis/informe de B2, sin implementar recogida de datos o ejecución. El diseño sigue provisional hasta acordar las interfaces externas.

## Alcance

Incluye composición de opciones mediante referencias/hooks inyectados, estadísticos offline, detección parametrizada de degradación/SLO/recuperación, comparación control/mixto, alineación de observabilidad y plantilla de informe.

Fuera: HTTP, auth, runner, k6 instalado, exporters, métricas nuevas, dataset/restauración, backend/frontend, contrato RF08, índices y mediciones finales. No se copian módulos de #183; la nueva rama sale de develop y acepta su salida como dato.

## Criterios de aceptación

1. Dado un plan provisional y enlaces de integración, cuando se prepara el descriptor, entonces preserva los escenarios, admite hooks/thresholds inyectados y declara enlaces ausentes sin ejecutar proveedores ni crear SLO.
2. Los percentiles oficiales de cada operación/fase proceden de k6 sin recalcularlos. La utilidad provisional para muestras crudas/fixtures usa interpolación lineal tipo 7, throughput por duración y errores por completadas; vacío produce nulos. No se usa como estimador alternativo del mismo resultado oficial; las ventanas requieren acordar el estimador del kit antes de la integración real.
3. Dados dropped_iterations y llegadas programadas, cuando se resumen, entonces conserva el conteo separado de errores HTTP; sin denominador la proporción es nula.
4. Dadas al menos tres repeticiones, cuando se describe variabilidad, entonces conserva valores individuales y mediana/mínimo/máximo del estadístico; no calcula percentiles globales a partir de percentiles. Datos ausentes o menos de tres se señalan.
5. Dadas ventanas de capacidad, cuando se buscan puntos, entonces solo se confirma tras K mesetas contiguas del mismo nivel con muestras suficientes. Rampas, huecos o datos ausentes rompen la secuencia; sin política no se declara degradación/SLO.
6. Dadas ventanas de recuperación, cuando se evalúan, entonces altas y mapa deben cumplir simultáneamente tolerancias configuradas respecto a baseline bajo carga base; se informa tiempo de confirmación respecto a fin de pico y fin de bajada.
7. Dado un pico sin recuperación observada antes del final, cuando se informa, entonces queda censurado, sin tiempo cero ni extrapolación. Sin observabilidad basal de tareas asíncronas no se confirma recuperación completa.
8. Dados control/mixto con contexto distinto o incompleto, cuando se comparan, entonces se rechaza la comparación; con contexto equivalente se dan deltas absolutos/relativos por operación/fase, sin dividir por cero ni atribuir causalidad.
9. Dadas series de servidor, cuando se alinean, entonces se conservan fuente, unidades y tiempos UTC por ventana; huecos no son cero, no se mezclan series y resets de contadores invalidan la tasa de ese intervalo.
10. Dado el informe, cuando se completa en el futuro, entonces separa datos k6/observabilidad, configuración/restauración/repetición, variabilidad, gráficas, observaciones, hipótesis alternativas y conclusión limitada por la evidencia.
11. Dado el CI, cuando ejecuta el paso genérico de B2, entonces corre estos tests sin añadir workflow o infraestructura de carga.
12. Si no se confirma un punto/recuperación y faltan ventanas, muestras o telemetría, devuelve notVerifiable; notObserved se reserva para evidencia suficiente sin resultado observado. No se confunde ausencia de medición con cumplimiento.

## Contrato (sin nueva API)

### Integración con el kit publicado · 2026-12-09 · Refs #238/#338

Juanjo autoriza esta continuación del normalizador previsto. La entrada concreta es `meta.json` schema 1, submétricas oficiales `operation/phase:measure` de `summary.json` y JSON de `kit/windows.mjs` de #338. Nombres oficiales `create_incident`/`incident_map`, traducidos a create/map solo para el análisis interno. Se mantienen los percentiles originales; no se recalculan a partir de percentiles ni de ventanas.

El manifiesto debe acreditar ejecución terminada, SHA limpio, dataset verificado, versiones, máquina y cuentas. Las repeticiones son únicas y equivalentes en código, datos, configuración, SLO y recursos. No confundir tres archivos con tres repeticiones. Error/checks ausentes son desconocidos, no cero; los fallos funcionales se conservan separados de 5xx/red y se respetan los veredictos de thresholds del kit, sin inventar SLO.

Para capacidad a partir del resumen de toda una ejecución se requiere un solo nivel declarado en `meta.parameters.capacity = { load, loadUnit, singleLevel: true }`. Si la ejecución tiene varios niveles, no se atribuye su percentil global a ninguna meseta: se necesitan las ventanas correctas del kit. No se añade ese campo al kit ajeno; es el contrato del experimento que se entregará en sus parámetros, aún sin tasas finales.

Se puede normalizar y comparar evidencia local, pero ninguna salida del adaptador acredita por sí sola una medición oficial. Las ventanas incompletas/no verificables no permiten afirmar cumplimiento. No se ejecuta la campaña hasta v0.2.0 y la revisión del kit. Las pérdidas de niveles/drops detectadas en #338 requieren corrección en el exportador; no se sustituyen con otro recolector.

Entrada de adaptación: plan de #183 como JSON y referencias simbólicas del kit para auth, destino, usuarios, SLO, telemetría/exportadores, dataset, muestras y restauración. Un descriptor completo solo significa enlaces declarados, no recursos disponibles ni permiso para medir. Las referencias no contienen tokens o contraseñas.

Entrada de análisis: formato interno normalizado, descrito en [ANALYSIS.md](../../../../scripts/performance/block2/ANALYSIS.md). Nacho conserva su formato de exportación; un pequeño normalizador futuro convertirá sus resultados a esta entrada. No se configura su kit desde aquí. Según el reparto actualizado, capacidad corresponde a Juanjo y pico a Javi; las utilidades compartidas se preparan para su reutilización, sin asumir la ejecución de pico.

El SLO absoluto y la degradación relativa son políticas distintas. Ningún valor final por defecto. Datos sintéticos únicamente dentro de tests, rotulados como fixtures; no constituyen resultados de ensayo.

## Eventos y datos

Sin eventos, tablas, migraciones o restauraciones. Solo funciones sobre datos aportados. Los 201 no prueban fin de contexto/duplicados; recuperación interna necesita métricas de Nacho con baseline acordada.

## Impacto

Nuevos módulos propios y documentación B2. CI: mismo paso genérico de #183, idéntico al integrarlo para evitar duplicación. CHANGELOG propio. Sin modificar módulos de otros responsables.

## Supuestos y dependencias

- [CONFIRMADO] develop 50b3950; #183 abierta sin revisiones; no kit/dataset publicados.
- [CONFIRMADO] Hito autorizado: contratos y análisis offline, no ejecución.
- [PENDIENTE externo] Nacho (DD-007): kit, nombres/unidades/exportación, fuentes de tiempo, auth y SLO; José: dataset/muestras/restauración acreditada. PR en borrador hasta contratos ejecutables reales.
- [PENDIENTE externo] Tag congelado, hardware y tres repeticiones para informe final.
- Estas dependencias no impiden verificar funciones puras, pero bloquean la interpretación de resultados reales y el adaptador ejecutable.
