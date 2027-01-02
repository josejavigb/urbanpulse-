### Added

- La auditoría entiende las uniones y las separaciones (spec `lifecycle/030`, issue #442). El servicio guarda el UUID de la otra incidencia (`relatedIncidentUuid`) y las encuentra al buscar por cualquiera de las dos. El periodo que corta una unión no cuenta en los tiempos por estado, y la incidencia separada empieza el suyo en `REPORTED`. Las uniones y separaciones anteriores se siguen leyendo como hasta ahora.
