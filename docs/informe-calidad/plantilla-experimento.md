# Experimento N · Nombre

<!-- Copia esta plantilla en expN-<nombre>.md. Las reglas comunes (percentiles, variabilidad, dropped_iterations, capturas) están en README.md: no las repitas, cúmplelas. Un dato que falte es "no verificable", nunca 0. -->

**Responsable:** — · **Issue:** — · **Estado:** sin ejecutar

## 1. Pregunta

Qué quiere responder el experimento, en una frase, y qué SLO del DD-007 (7.2) decide si se cumple.

## 2. Diseño

- **Modelo:** cerrado (usuarios virtuales fijos) o abierto (tasa de llegada). Por qué.
- **Operaciones:** las etiquetas `operation` que se miden.
- **Condiciones:** qué cambia entre ellas (carga, tamaño de los datos, índices…), con sus valores.
- **Fases:** calentamiento, medida y, si los hay, pico y recuperación, con su duración.
- **Repeticiones:** —
- **Máquina:** CPU (núcleos e hilos), RAM, disco, sistema operativo y la memoria y CPU que tiene Docker o WSL2. Todas las repeticiones, en ella.

## 3. Cómo reproducirlo

Los comandos exactos, desde la raíz del repositorio, con la etiqueta y la base de referencia:

```bash
scripts/performance/run.sh <experimento> 3
node scripts/performance/kit/report.mjs scripts/performance/results/<experimento>/<condición>
```

Lo que se sale del procedimiento común: —

## 4. Resultados

La tabla de cada condición, generada con `report.mjs` y guardada en [`resultados/`](resultados/). Enlázala aquí o pégala tal cual.

## 5. Variabilidad y `dropped_iterations`

- Rango entre repeticiones de cada operación y si se solapa entre condiciones (si se solapa, la diferencia no es concluyente).
- `dropped_iterations` por repetición y qué significa en este experimento (0 en un modelo cerrado).
- Repeticiones descartadas y por qué.

## 6. Observabilidad

Las capturas de Grafana que explican el resultado, con su pie (ver README). Como mínimo, la latencia del servidor frente a la de k6 y lo que limite: pool de conexiones, CPU, GC, bloqueos o recorridos de tablas.

## 7. Conclusiones

- Qué responde a la pregunta, con el dato que lo muestra.
- Si se cumple cada SLO.
- Hipótesis que los datos no demuestran, y qué medición faltaría.
- Límites de validez.
