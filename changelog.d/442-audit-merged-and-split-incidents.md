### Added

- La auditoría entiende las uniones y las separaciones (spec `lifecycle/030`, issue #442). El servicio guarda el UUID de la otra incidencia (`relatedIncidentUuid`) y las encuentra al buscar por cualquiera de las dos. El periodo que corta una unión no cuenta en los tiempos por estado, y la incidencia separada empieza el suyo en `REPORTED`. Las uniones y separaciones anteriores se siguen leyendo como hasta ahora.
- Al unir y al separar, la aplicación envía y guarda el UUID de la otra incidencia como dato, en lugar de en el detalle, y `GET /api/v1/audit-logs` lo devuelve en `relatedIncidentUuid`. El panel de auditoría y `/audit-logs` dicen cuál es la otra incidencia y enlazan a su historia. La comparación de los dos registros la compara también (spec `lifecycle/030`, issue #442).
