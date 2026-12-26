-- Vaciar la tabla con TRUNCATE no dispara el trigger de cada fila: necesita el suyo (spec lifecycle/022)
create trigger audit_events_no_truncate
    before truncate
    on audit_events
    for each statement
execute function audit_events_reject_change();
