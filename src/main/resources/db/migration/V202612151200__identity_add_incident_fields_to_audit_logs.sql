-- La incidencia y los estados de una acción auditada (spec shared/005, DD-003): los rellena cada módulo con
-- AuditableAction.withIncident y withStatusChange. Nulos en las filas que ya existen y en las acciones que no son
-- sobre una incidencia. Añadir columnas no toca ninguna fila: el trigger de solo añadir (spec identity/008) no salta.
alter table audit_logs
    add column incident_uuid uuid,
    add column from_status varchar(32),
    add column to_status varchar(32);
