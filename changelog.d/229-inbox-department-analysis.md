### Fixed

- La bandeja por departamento cumple el SLO de lectura con 1.000.000 de incidencias (spec `search/019`, ADR-0035, #229): pregunta a `lifecycle` por cada lote leído en vez de cargar todos los ids del departamento. El p50 baja de 1.704,9 a 24,3 ms y el p95, de 2.371,8 a 74,0. El análisis está en el experimento 4, y la deuda D-L8 queda abierta solo para el panel.
