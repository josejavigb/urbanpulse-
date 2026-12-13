# Experimento 4 · Volumen de datos

**Responsables:** José (carga por SQL y mediciones) y Fernando (índices) · **Issues:** #195 y #229 · **Estado:** sin ejecutar

Carga de datos: spec [`incidents/010`](../specs/incidents/010-carga-de-datos-por-sql/spec.md) · Plantilla: [plantilla común](plantilla-experimento.md)

## 1. Pregunta

¿Cómo cambian las operaciones al pasar de 1.000 a 1.000.000 de incidencias, y qué aportan los índices? (El profesor lo quiere sobre todo de volumen, validación del 1 de diciembre.)

## 2. Diseño

Pendiente. Como mínimo:

- los tamaños de la base y su huella de `dataset_info`;
- las operaciones medidas;
- las condiciones de índices, antes y después;
- el plan de cada consulta con `EXPLAIN (ANALYZE, BUFFERS)`.

## 3. Cómo reproducirlo

Pendiente.

## 4. Resultados

Pendiente: una tabla de `report.mjs` por tamaño y condición de índices, en `resultados/`, y los planes de consulta.

## 5. Variabilidad y `dropped_iterations`

Pendiente.

## 6. Observabilidad

Pendiente. Tablero *Base de datos del monolito*: "Recorridos secuenciales por tabla", "Recorridos por índice por tabla" y "Aciertos de la caché de PostgreSQL".

## 7. Conclusiones

Pendiente.
