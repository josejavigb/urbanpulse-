-- La prioridad pasa de texto libre a los cuatro valores de IncidentPriority (spec lifecycle/004, RF10). Cambio en
-- incidents hecho por P3 y revisado por P2. Hoy ninguna incidencia tiene prioridad; por si acaso, cualquier valor
-- que no sea uno de los cuatro se pone a null antes de restringir la columna.

update incidents set priority = null where priority not in ('LOW', 'MEDIUM', 'HIGH', 'URGENT');

alter table incidents alter column priority type varchar(20);

alter table incidents add constraint incidents_priority_check check (priority in ('LOW', 'MEDIUM', 'HIGH', 'URGENT'));
