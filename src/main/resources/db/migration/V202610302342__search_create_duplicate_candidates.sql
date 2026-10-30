-- search: tabla para candidatos a incidencias duplicadas (spec search/005, search/006)
-- Un par (original_incident_id, duplicate_incident_id) representa una posible duplicacion.
-- score: [0.0, 1.0] — proximidad al original (1.0 = mismo punto, 0.5 = radio maximo de 100 m).
-- status: PENDING (pendiente de revision), CONFIRMED, REJECTED.
create table duplicate_candidates (
    id                    bigserial primary key,
    original_incident_id  bigint    not null,
    duplicate_incident_id bigint    not null,
    score                 float8    not null check (score >= 0 and score <= 1),
    status                varchar(20) not null default 'PENDING',
    created_at            timestamptz not null default now(),
    reviewed_at           timestamptz,
    reviewed_by           bigint,
    constraint uq_duplicate_pair unique (original_incident_id, duplicate_incident_id)
);
