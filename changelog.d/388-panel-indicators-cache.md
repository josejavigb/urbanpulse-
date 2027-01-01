### Changed

- Los indicadores del panel se guardan 30 s en memoria (spec `search/015`, issue #388, ADR-0033): repetir la misma consulta no llega a la base de datos, y varias peticiones iguales a la vez la calculan una sola vez. Solo para el operador y el administrador sin filtro de departamento; el técnico se calcula siempre. Las cifras de una misma respuesta salen ahora del mismo momento, así que los grupos siempre suman lo que dicen los totales. Con `SPRING_CACHE_TYPE=none` se apaga.
