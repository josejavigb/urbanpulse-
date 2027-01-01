### Added

- Caché del tiempo en cada estado (spec `lifecycle/025`, issue #388, ADR-0032): el servicio de auditoría guarda 60 s en memoria el resultado de `state-durations`, el único indicador lento, y lo calcula una sola vez aunque lleguen varias peticiones a la vez. La cifra puede ir hasta 60 s por detrás. Aciertos, fallos y expulsiones salen en Prometheus.

### Changed

- El servicio de auditoría espera 3 s como mucho por una conexión a su base de datos, en vez de 30 (spec `lifecycle/025`, issue #388): menos que los 5 s que la aplicación espera su respuesta.
