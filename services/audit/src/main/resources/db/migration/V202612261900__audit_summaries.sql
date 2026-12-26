-- Tablas resumen para las consultas de auditoria (spec lifecycle/024). Se pueden reconstruir desde audit_events.
create table activity_by_day (
    day          date        not null,
    type         varchar(64) not null,
    action_count bigint      not null,
    primary key (day, type)
);

create table staff_activity_by_day (
    day          date   not null,
    actor_id     bigint not null,
    action_count bigint not null,
    primary key (day, actor_id)
);

-- event_id es el evento que abre el periodo
create table incident_state_periods (
    event_id      uuid primary key,
    incident_uuid uuid        not null,
    status        varchar(32) not null,
    entered_at    timestamptz not null,
    left_at       timestamptz not null
);
