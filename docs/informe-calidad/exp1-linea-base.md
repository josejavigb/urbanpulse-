# Experimento 1 · Línea base

**Responsable:** Nacho · **Issue:** #237 · **Estado:** sin ejecutar

Spec: [`shared/002`](../specs/shared/002-kit-k6-y-linea-base/spec.md) · Script: `scripts/performance/exp1-baseline/`

## 1. Pregunta

¿Cuánto tarda cada operación sin carga y cumple su SLO del DD-007 (7.2)? Y, para RQ-06, ¿cuesta algo medir con histogramas?

## 2. Diseño

- **Modelo:** cerrado (`constant-vus`), 10 VUs con *pacing* de 1 s (unas 10 peticiones por segundo). Cada operación en su propia ejecución de k6, primero las lecturas y al final las escrituras. `validate_incident` usa un *pacing* de 5 s (spec `shared/002`, decisiones 11 y 12).
- **Datos:** la base de referencia de 10.000 incidencias.
- **Operaciones:** `incident_detail`, `my_incidents`, `staff_inbox`, `incident_map`, `notifications`, `create_incident`, `validate_incident` y `login`.
- **Condiciones:**
  - `base`: perfiles `dev,perf`, con histogramas y sin `show-sql`. Mide las ocho operaciones.
  - `sin-histogramas`: solo `staff_inbox` y `create_incident` (RQ-06).
- **Fases:** calentamiento de 30 s y medida de 2 min por operación, con reposo antes de cada una. Una repetición dura unos 22 minutos.
- **Repeticiones:** tres por condición.

## 3. Cómo reproducirlo

```bash
scripts/performance/run.sh exp1-baseline 3
node scripts/performance/kit/report.mjs scripts/performance/results/exp1-baseline/base \
  --compare scripts/performance/results/exp1-baseline/sin-histogramas
```

## 4. Resultados

Pendiente: `resultados/exp1-base.md` y `resultados/exp1-sin-histogramas.md`.

## 5. Variabilidad y `dropped_iterations`

`dropped_iterations` es 0 en todas las repeticiones porque el modelo es cerrado. Pendiente: el rango de cada operación.

## 6. Observabilidad

Pendiente. Tablero *Monolito*: "p95: cliente (k6) frente a servidor", "Pool de conexiones" y "CPU del proceso y pausas del GC".

## 7. Conclusiones

Pendiente: qué SLO se cumplen, si alguno se corrige en el DD-007 y si los histogramas cambian el p95 más que el rango entre repeticiones (RQ-06).
