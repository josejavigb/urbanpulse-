-- La otra incidencia de una unión o una separación (spec lifecycle/030). Nula en las filas que ya existen, que la llevan
-- en el detalle, y en las demás acciones. Añadir la columna no toca ninguna fila.
alter table audit_logs
    add column related_incident_uuid uuid;
