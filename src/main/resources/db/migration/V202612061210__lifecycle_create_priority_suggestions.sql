-- Prioridad sugerida por categoria, fijada por el ADMIN (P3, spec lifecycle/012, RF10). Una fila por categoria como
-- mucho: quitar la sugerencia borra la fila. Sin claves ajenas: category_id es de identity y updated_by tambien;
-- entre modulos se referencia por id (ADR-0003). Sin mas indices que la clave primaria (decision 11).

create table priority_suggestions (
    category_id bigint                      not null,
    priority    varchar(20)                 not null,
    updated_by  bigint                      not null,
    updated_at  timestamp(6) with time zone not null,
    constraint priority_suggestions_pkey primary key (category_id),
    constraint priority_suggestions_priority_check check (priority in ('LOW', 'MEDIUM', 'HIGH', 'URGENT'))
);
