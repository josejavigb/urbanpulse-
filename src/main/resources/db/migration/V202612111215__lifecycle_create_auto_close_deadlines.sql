-- Plazo de cierre automatico por categoria, fijado por el ADMIN (P3, spec lifecycle/017, RF12). Una fila por categoria
-- como mucho: quitar el plazo borra la fila y la categoria vuelve al general (urbanpulse.lifecycle.auto-close-days).
-- Sin claves ajenas: category_id es de identity y updated_by tambien; entre modulos se referencia por id (ADR-0003).
-- Sin mas indices que la clave primaria (decision 12).

create table auto_close_deadlines (
    category_id bigint                      not null,
    days        integer                     not null,
    updated_by  bigint                      not null,
    updated_at  timestamp(6) with time zone not null,
    constraint auto_close_deadlines_pkey primary key (category_id),
    constraint auto_close_deadlines_days_check check (days between 3 and 90)
);
