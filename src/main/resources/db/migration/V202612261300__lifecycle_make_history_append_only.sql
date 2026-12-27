-- Los historiales de estado y de prioridad solo se anaden: nadie reescribe quien hizo que, tampoco por SQL
-- (spec lifecycle/023, decision 9)
create function lifecycle_history_reject_change() returns trigger
    language plpgsql as
$$
begin
    raise exception '% es un historial de solo anadir: no se puede hacer % (history_append_only)', tg_table_name, tg_op;
end;
$$;

create trigger status_changes_append_only
    before update or delete
    on status_changes
    for each row
execute function lifecycle_history_reject_change();

create trigger priority_changes_append_only
    before update or delete
    on priority_changes
    for each row
execute function lifecycle_history_reject_change();

-- TRUNCATE no dispara el trigger de cada fila: necesita el suyo
create trigger status_changes_no_truncate
    before truncate
    on status_changes
    for each statement
execute function lifecycle_history_reject_change();

create trigger priority_changes_no_truncate
    before truncate
    on priority_changes
    for each statement
execute function lifecycle_history_reject_change();
