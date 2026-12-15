# Plan · 010 · Adaptación y análisis offline

Spec: [spec.md](spec.md). Issue #184. Hito autorizado por Juanjo; sin aprobar interfaces de Nacho/José. Capacidad de Juanjo, pico de Javi; kit/SLO de Nacho y datos/restauración de José, según el reparto actualizado. Percentiles oficiales del resumen k6; cálculo tipo 7 solo provisional para fixtures/muestras crudas, pendiente de integración con su estimador.

## Pasos

### Kit corregido y ejecución por niveles · 2026-12-11

Continuación autorizada por Juanjo tras #342 y correcciones #338/6b7d98e; no cambia RF08 ni SLO. Las cuatro regresiones del kit pasan (66 tests); revisión aprobada. El pendiente de pérdida de información descrito el 9 de diciembre queda resuelto.

1. Actualizar con develop y conservar ambas entradas del CHANGELOG. Regresión roja/verde en kit-results: scenario distingue series superpuestas y complete=false invalida una ventana.
2. `kit-execution.mjs`/test: vincular los tres modelos ya aprobados al kit, con calentamiento, rampas no estables y mesetas separadas y etiquetadas. Registrar escenario, carga/unidad/duración; el margen gracefulStop separa fases para no mezclar respuestas tardías. Tests de cuentas por VU y horizonte JWT.
3. `capacity-config.mjs`: generar operations.json para **run.sh común**, sin runner propio. `capacity.js`: importar auth, HTTP/checks, pacing, SLO y resumen del kit real. Muestras de escritura externas, únicas por partición de escenario, con huella y aborto si se agotan. No generar coordenadas finales ni compartir una cuenta silenciosamente si excede el presupuesto v2.
4. Leer percentiles/umbrales/counters del summary por escenario declarado en meta; CLI run/capacity acepta scenario. Nunca usar el resumen global para acreditar cada nivel. Rampas no prueban capacidad sostenida.
5. Regenerar plantilla v2 con utilidad de José, verificar/restaurar y ejecutar humo técnico corto contra API real con k6 del kit. No campaña, sin interpretar capacidad ni comparar tres repeticiones oficiales. Pruebas Node conjuntas y verify completo; publicar evidencia y actualizar #238/#340.

Archivos: solo block2, esta spec/plan, ANALYSIS/README, CHANGELOG y regla gitignore para configuración generada; no editar kit, volume-data, backend/frontend, permisos ni esquema. Revisión de ejecución por Nacho. Para mediciones oficiales faltan #234 y muestras representativas acordadas de escritura; no los sustituye el humo.

### Integración real de #238 con #338 · 2026-12-09

Autorizada expresamente por Juanjo en la sesión: revisar el kit publicado e integrar todo lo ejecutable sin medir antes de v0.2.0. Continúa el normalizador ya previsto, no crea otra infraestructura.

1. Tests antes del módulo: `scripts/performance/block2/kit-results.test.mjs` y `kit-results-cli.test.mjs`; nombres oficiales, percentiles del resumen, datos ausentes, procedencia, niveles/repeticiones comparables y CLI sin HTTP. Rojo por módulo ausente y por mezcla de campañas; después verde.
2. `kit-results.mjs`: consumir `meta.json`, `summary.json` y ventanas de #338; conservar nombres oficiales/procedencia y traducir create/map. Ventanas parciales/no verificables no acreditan SLO. Capacidad por resumen solo para un nivel explícito por ejecución y tres repeticiones comparables, sin extrapolar.
3. `kit-results-cli.mjs`: leer resultados existentes con los modos windows/run/capacity; no llamar a k6 ni restaurar. Fixture sintética producida con el exportador real de #338, con SHA registrado, en `fixtures/kit-338-windows.json`.
4. Documentar uso/límites en ANALYSIS y spec, y añadir entrada en CHANGELOG. Corregir atribución del kit autorizando a Nacho su nota en search/009 y README; no editar sus módulos.
5. Verificar Node completo y `./mvnw -B verify`; revisar diff/status; PR contra develop con Refs #238, sin cerrar la campaña ni hacer merge. No cambia frontend, backend, OpenAPI, dependencias, esquema, SLO ni tasas finales.

Pendiente externo confirmado en la revisión de #338: no mezclar niveles/stable en ventanas, conservar drops sin HTTP/al final y validar repeticiones/procedencia en el informe común. No se corrige código de Nacho desde esta rama. El adaptador no puede reconstruir datos que el exportador ya haya descartado.

Verificación de esta entrega: tests iniciales rojos por módulo ausente y por mezcla de campañas, después **16 tests nuevos y 113 con B2/demo**, todos aprobados. Comprobación conjunta con los 58 tests del kit #338/deecba58: **171 tests aprobados**, sin ejecutar k6 ni mediciones. `./mvnw -B verify`: **2141 tests backend, cero fallos/errores/omitidos; BUILD SUCCESS**, incluidos OpenAPI/modularidad. Build frontend del develop actual correcto para la comprobación real del recorrido técnico; no se cambió código frontend ni su configuración. Diff-check y revisión de alcance correctos. La integración de ejecución por niveles sigue pendiente de corregir las pérdidas de información de #338 y de la congelación para la campaña oficial.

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
