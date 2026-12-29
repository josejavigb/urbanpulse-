# Plan · 009 · Preparación de capacidad y pico

## Corrección autorizada del adaptador · 28/12/2026 · Refs #238

1. Tests rojos del defecto: maxVUs>10 de mapa debe mantener VUs y limitar
   cuentas a10; setup real debe autenticar diez operadores. Cambiar solo
   kit-execution.mjs, capacity.js y capacity-config.mjs, conservando altas y
   helper de auth/runner. Regresiones Node y VM del módulo k6, sin HTTP real.
2. Incrementar KIT_VERSION a1.1.0 y registrar cuentas/compartición y presupuesto
   VU en parámetros del manifiesto/meta. No alterar otros experimentos ni kit/SLO.
3. Publicar once perfiles, guía Windows/protocolo e informe sin resultados.
   Mapa fijo/creciente40/80/160/320; presupuesto50/100VUs y mapa cerrado
   10/25/50/100 para revisión de Nacho. Altas permanecen iguales.
4. Verificar identidad Git de src/frontend/pom/Compose/Dockerfile/observabilidad
   y scripts/volume-data. Verificador offline de meta/Compose exige evidencia
   completa, compara cuotas/entorno/volúmenes y no imprime secretos.
5. Suite Node de scripts/performance, enlaces/Bash/diff y revisión humana.
   Solo scripts/docs; sin CHANGELOG raíz por restricción expresa de Juanjo.
   No se repite Maven de aplicación sin cambios ni se instala k6. Preparar una
   sola cualificación adicional de mapa320 después de revisión/tag del equipo.
6. PR hotfix contra main con revisión de Nacho. No merge ni etiquetado. v0.2.1
   debe no existir al proponerla; si aparece antes, coordinar versión sin moverla.

El usuario ha aprobado esta corrección y sus límites; no se crea otra tarea
provisional. El plan histórico de preparación permanece debajo como trazabilidad.

Spec: [spec.md](spec.md) · Issue #182.
Hito de preparación autorizado por Juanjo; diseño provisional hasta conectar el kit. Sin mediciones finales.

## Pasos

### 1. Documentar escenarios y protocolo

- Ficheros: spec.md, plan.md y protocolo.md; CHANGELOG propio.
- Distinguir preparación de medición, tres modelos Exp2, control/mixto Exp3, recuperación y dependencias.
- Verificar enlaces y git diff --check. Criterios 9–10 mediante revisión documental.
- [x] Hecho

### 2. Preparar generación pura de escenarios

- Ficheros: scripts/performance/block2/scenarios.mjs, scenarios.test.mjs, examples.json.
- Tests antes del módulo: executor correcto, una operación por perfil Exp2, concurrencia/ventanas de Exp3, control comparable y validación de parámetros/VUs.
- Verificar: node --test scripts/performance/block2/scenarios.test.mjs.
- [x] Hecho

### 3. Preparar payloads desde muestras externas

- Ficheros: payloads.mjs y payloads.test.mjs, en la misma carpeta.
- Tests: IDs/índices globales, no reutilización al agotar, categorías/coordenadas e IDs únicos, trazabilidad y ausencia de mutación.
- No generar catálogo/dataset ni geometrías; no HTTP, SQL, credenciales o limpieza.
- Verificar: node --test scripts/performance/block2/payloads.test.mjs.
- [x] Hecho

### 4. Previsualización e instrucciones del adaptador

- Ficheros: preview.mjs, preview.test.mjs y README.md.
- Tests: cada perfil genera JSON provisional, CLI inválida falla, sin ningún ejecutor de red.
- Verificar: node --test 'scripts/performance/block2/**/*.test.mjs'.
- [x] Hecho

### 5. Integrar validaciones y publicar preparación

- Fichero compartido: .github/workflows/ci.yml, solo nuevo paso Node para estos tests; ningún workflow duplicado.
- Ejecutar todos los tests nuevos y la regresión del generador existente; previsualizar los cinco perfiles y revisar diff/estado.
- No cambia Java ni contrato: OpenAPI no se regenera; el CI general verifica backend/frontend sin modificar sus fuentes.
- Commits pequeños: docs(search): design capacity and spike experiments; test(search): add provisional capacity and spike preparation.
- Push/PR contra develop, con Refs #181 y Closes #182 solo para esta preparación. Mediciones posteriores tendrán su propia evidencia/seguimiento.
- [x] Hecho

## Verificación final

- [x] CA1–5 → scenarios.test.mjs: modelos, parámetros, control, ventanas y presupuestos.
- [x] CA6–7 → payloads.test.mjs: muestras, unicidad, agotamiento y validación estructural.
- [x] CA8 → preview.test.mjs: cinco perfiles, JSON y errores.
- [x] CA9 → protocolo: métricas, restauración, tres repeticiones, SLO y recuperación configurables.
- [x] CA10 → diff del CI: paso propio añadido, sin workflow duplicado. El resultado remoto se registra en la PR antes de considerar integración.
- [x] Tests nuevos y regresión del generador en verde; sin afirmaciones de capacidad.
- [x] Diff limpio, solo archivos declarados; sin cambios backend/frontend/infraestructura de medida.

## ¿Qué haría fallar esto?

- Promediar p95 entre ventanas/repeticiones → protocolo exige cuantiles calculados por el kit y muestra por repetición.
- Menos VUs disponibles que llegadas previstas → reportar dropped y recursos del generador, no declarar capacidad del servidor automáticamente.
- Payloads únicos pero concentrados espacialmente → aceptación espacial por José, no confiar en títulos distintos.
- Restaurar solo incidents mientras quedan eventos → restauración completa y consumidores detenidos según procedimiento de José.
- Confundir HTTP recuperado con backlog drenado → condiciones de recuperación de ambos, con censura si acaba la observación.

## Riesgos y notas

Kit/SLO/dataset aún pendientes; nombres exec y salidas son provisionales. Node solo previsualiza, no ejecuta carga. Nuevas dependencias o decisiones que no puedan parametrizarse requieren coordinación, sin invadir B1/B3.

## Evidencia del hito de preparación

- Base: develop 50b3950; rama feature/capacity-spike-preparation, independiente de #181.
- Primero se añadieron tests: fallaron por ausencia de módulos/CLI. Después se implementaron los módulos y quedaron verdes.
- Tests propios: **28 pasados, 0 fallos, 0 omitidos**.
- Tests propios + regresión del generador de demo: **67 pasados, 0 fallos, 0 omitidos**.
- Los cinco perfiles se previsualizan en tests mediante un proceso Node, sin backend, login, datos reales ni HTTP.
- Revisión de enlaces, alcance y espacios: correcta. Sin cambios src/, frontend/, OpenAPI, dependencias o configuración de observabilidad.
- Se añade únicamente un paso node:test al workflow existente, con el Node 22 ya configurado.
- No se ejecuta Maven local por este cambio de documentos/JS sin fuentes Java ni contrato; el CI general de la PR ejecutará su verificación habitual completa.
- No hay mediciones, resultados de rendimiento, SLO inventados ni hipótesis presentadas como hechos.
- Spec en borrador para la futura adaptación al kit. Este plan solo cierra la preparación autorizada; ejecución final y adaptador siguen fuera del hito hasta disponer de las dependencias.
