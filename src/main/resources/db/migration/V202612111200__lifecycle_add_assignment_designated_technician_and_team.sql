-- Técnico o equipo que elige el operador al asignar (spec lifecycle/015, RF11). Nulos si la asignación es a todo el
-- departamento. Ids de identity, sin clave ajena (ADR-0003). Técnico o equipo, nunca los dos.
alter table assignments add column designated_technician_id bigint;
alter table assignments add column designated_team_id bigint;
alter table assignments add constraint assignments_designated_one_check
    check (designated_technician_id is null or designated_team_id is null);
