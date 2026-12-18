-- Eventos que un servicio receptor rechazo de forma definitiva (ADR-0023, spec shared/004): 400, 409, 422... Uno por
-- evento y destino; el sobre se guarda tal cual para poder reenviarlo, y nunca sale por la API. Se borran al reenviarse
-- con exito o a los 30 dias.
create table failed_events (
    event_id    uuid        not null,
    destination varchar(32) not null,
    type        varchar(64) not null,
    version     integer     not null,
    status_code integer     not null,
    envelope    jsonb       not null,
    failed_at   timestamptz not null,
    primary key (event_id, destination)
);

-- En el mismo orden que la lista paginada (failed_at, event_id y destination descendentes)
create index failed_events_failed_at_idx on failed_events (failed_at desc, event_id desc, destination desc);
