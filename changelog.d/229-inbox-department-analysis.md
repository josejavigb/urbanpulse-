### Added

- Análisis de la bandeja por departamento en el experimento 4 (#229): con índices cumple el SLO de lectura hasta 100.000 incidencias y no con 1.000.000. La causa probable es que cada petición carga todos los ids del departamento (deuda D-L8 de `lifecycle`, que sigue abierta).
