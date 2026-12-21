-- Registro de eventos del servicio de auditoria (spec lifecycle/020). Solo se anade.
create table audit_events (
    id            bigint generated always as identity primary key,
    event_id      uuid         not null,
    type          varchar(64)  not null,
    version       int          not null,
    occurred_at   timestamptz  not null,
    received_at   timestamptz  not null,
    incident_uuid uuid,
    resource_type varchar(64),
    resource_id   bigint,
    actor_id      bigint,
    actor_role    varchar(32),
    actor_name    varchar(200),
    from_status   varchar(32),
    to_status     varchar(32),
    detail_hash   varchar(64),
    payload       jsonb        not null,
    constraint uq_audit_events_event_id unique (event_id),
    -- Los dos estados o ninguno
    constraint ck_audit_events_status_pair check ((from_status is null) = (to_status is null))
);

create function audit_events_reject_change() returns trigger
    language plpgsql
as $$
begin
    raise exception 'audit_events es un registro de solo anadir: no se puede hacer % (audit_events_append_only)', tg_op;
end;
$$;

create trigger audit_events_append_only
    before update or delete
    on audit_events
    for each row
execute function audit_events_reject_change();

-- Textos libres: se pueden borrar sin tocar el registro
create table audit_event_texts (
    event_id uuid primary key references audit_events (event_id),
    detail   varchar(2000) not null,
    salt     bytea         not null,
    constraint ck_audit_event_texts_salt check (octet_length(salt) = 16)
);
