-- Rellenos de search que han terminado (spec search/012, criterio 19). Una fila por relleno, escrita solo al acabar:
-- si el proceso cae a mitad, o si el proyector ya ha escrito filas antes del arranque, no hay marca y el relleno se
-- repite entero, que no duplica nada.
create table search_backfill_markers (
    name         varchar(64) not null primary key,
    completed_at timestamptz not null
);
