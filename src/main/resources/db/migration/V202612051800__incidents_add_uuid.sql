-- UUID estable de la incidencia, junto al id numérico (P2, spec incidents/015, ADR-0018).
-- Con un valor por defecto volátil, PostgreSQL da un UUID distinto a cada fila existente. El valor por defecto se queda
-- para que la carga SQL de scripts/volume-data, que no conoce la columna, siga funcionando.

alter table incidents
    add column uuid uuid not null default gen_random_uuid(),
    add constraint incidents_uuid_key unique (uuid);
