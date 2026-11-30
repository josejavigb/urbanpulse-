# Plan · 010 · Adaptación y análisis offline

Spec: [spec.md](spec.md). Issue #184. Hito autorizado por Juanjo; sin aprobar interfaces de Nacho/José. Capacidad de Juanjo, pico de Javi; kit/SLO de Nacho y datos/restauración de José, según el reparto actualizado. Percentiles oficiales del resumen k6; cálculo tipo 7 solo provisional para fixtures/muestras crudas, pendiente de integración con su estimador.

## Pasos

Revisión 2026-11-30 (DD-007): regresión primero roja para notVerifiable frente a notObserved, incluyendo ausencia de fase de recuperación, huecos y cobertura temporal incompleta. Se conserva el control con horizonte completo sin recuperación. Verificación: suite Node de B2 y demo, 93 pruebas sin fallos. Sin parser de salidas desconocidas ni datos reales. Siguen pendientes del kit #237 el adaptador real, ventanas oficiales, capacidad en tres repeticiones y vuelta a SLO; no se declara completada esa integración ni se saca la PR de borrador.

Revisión 2026-11-28 (#185): reproducidos en rojo los casos de solo rampas y menos de K ventanas; corrección de evidencia incompleta y regresiones en verde. Rama actualizada desde develop. Se mantiene en borrador hasta kit ejecutable real; sin modificar backend/frontend ni ejecutar mediciones. Las utilidades tipo 7 no sustituyen percentiles oficiales de k6.

### 1. Contratos y plantilla
- Ficheros: spec.md, plan.md, informe-template.md y scripts/performance/block2/ANALYSIS.md.
- Explicar formato interno, referencias inyectadas, denominadores, censura, fuentes y gráficas.
- Test/revisión: CA10, enlaces y ausencia de resultados inventados.
- [x] Hecho

### 2. Adaptación pura
- Ficheros: adapter-contract.mjs y adapter-contract.test.mjs.
- Tests primero: composición sin mutación, referencias/hooks ausentes, SLO omitidos, rechazo de enlaces desconocidos.
- Verificar: node --test scripts/performance/block2/adapter-contract.test.mjs.
- [x] Hecho

### 3. Estadísticos y decisiones de análisis
- Ficheros: analysis.mjs y analysis.test.mjs.
- Tests: cuantiles conocidos, vacío/cero inválido, denominadores, tres repeticiones, políticas ausentes, muestras insuficientes, mesetas sostenidas, huecos, recuperación HTTP/interna, censura, comparación incompatible.
- Verificar: node --test scripts/performance/block2/analysis.test.mjs.
- [x] Hecho

### 4. Alineación de observabilidad
- Ficheros: telemetry.mjs y telemetry.test.mjs.
- Tests: ventanas semiabiertas, unidades/series distintas, timestamp duplicado, huecos y contador reiniciado; sin coleccionista/exportador.
- Verificar: node --test scripts/performance/block2/telemetry.test.mjs.
- [x] Hecho

### 5. Integración de tests y publicación
- Ficheros: CI existente (paso idéntico a #183), CHANGELOG.
- Verificar: node --test 'scripts/performance/block2/**/*.test.mjs' 'scripts/demo-data/**/*.test.mjs'.
- Comprobar combinación con #183 sin aplicar merge; ejecutar tests combinados en árbol temporal si procede, sin modificar sus commits.
- Sin cambio Java/OpenAPI: no regenerar contrato ni repetir Maven local; CI verifica backend/frontend.
- Commits docs(search): define experiment analysis and kit integration; test(search): add offline experiment analysis utilities.
- PR independiente contra develop; no merge.
- [x] Hecho

## Verificación final

- [x] CA1 → adapter-contract.test.mjs.
- [x] CA2–8 → analysis.test.mjs.
- [x] CA9 → telemetry.test.mjs.
- [x] CA10 → plantilla, ANALYSIS y revisión documental.
- [x] CA11 → paso genérico preparado; el resultado remoto queda registrado en la PR antes de integración.
- [x] Nuevos tests y regresión verdes, diff/enlaces/alcance correctos.
- [x] Sin datos reales, nuevas dependencias o cambios de otros bloques.

## ¿Qué haría fallar esto?

Promediar percentiles, error cero por ausencia de peticiones, recuperación por una sola operación, ventanas con huecos, fuentes/unidades mezcladas y comparación de datasets distintos: tests explícitos. Las funciones no prueban restauración real ni causación; metadatos y métricas deben acreditarse externamente.

## Evidencia de preparación

- Rama feature/capacity-analysis-adapter desde develop 50b3950; no incorpora commits de #183.
- Tests añadidos antes de módulos: rojo por módulos ausentes, después verdes. Casos adicionales de datos ausentes/reset se reprodujeron en rojo y se corrigieron.
- **23 pruebas nuevas, 0 fallos, 0 omitidas**; con regresión del generador de demo: **62 pruebas, 0 fallos, 0 omitidas**.
- En árbol temporal fuera del repositorio se combinaron únicamente los scripts de #183 y esta entrega: **90 pruebas, 0 fallos, 0 omitidas**. Sin aplicar merge ni modificar la otra rama.
- Los cinco perfiles reales de preparación de #183 enlazan con prepareIntegration usando referencias/hooks/thresholds de fixtures, sin llamadas a proveedores o HTTP.
- Ejemplos numéricos exclusivamente sintéticos en tests; plantilla sin resultados ni SLO.
- No se ejecuta Maven local por documentación/JS sin cambios Java; CI ejecutará verificación general.
- Sin dependencias, backend/frontend, OpenAPI, índices, autenticación, exporter o restauración nuevos.
- Decisiones técnicas: cuantiles tipo 7 solo para muestras crudas; k6 conserva su estimador al normalizar resúmenes. Recuperación usa fin de ventana K para confirmar; se conserva también comienzo de secuencia. Contadores con reset no generan tasas del intervalo; metadatos incompletos impiden comparación.
