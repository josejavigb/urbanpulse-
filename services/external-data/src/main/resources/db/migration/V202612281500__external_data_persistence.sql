-- Modelo propio de 013. No contiene referencias a las bases de otros servicios.
create table catalog_versions (
    id uuid primary key,
    source varchar(32) not null check (source in ('NEIGHBOURHOODS', 'DISTRICTS', 'BUS_STOPS')),
    content_hash varchar(64) not null check (content_hash ~ '^[0-9a-f]{64}$'),
    imported_at timestamptz not null,
    unique (source, content_hash),
    unique (source, id)
);

create table catalog_sources (
    source varchar(32) primary key check (source in ('NEIGHBOURHOODS', 'DISTRICTS', 'BUS_STOPS')),
    active_version_id uuid,
    verified_at timestamptz,
    foreign key (source, active_version_id) references catalog_versions(source, id)
);

create table catalog_entries (
    version_id uuid not null references catalog_versions(id) on delete cascade,
    external_id text not null check (length(trim(external_id)) > 0),
    name text not null check (length(trim(name)) > 0),
    geometry jsonb not null check ((jsonb_typeof(geometry) = 'object'
        and geometry->>'type' in ('Point', 'Polygon', 'MultiPolygon')
        and jsonb_typeof(geometry->'coordinates') = 'array') is true),
    primary key (version_id, external_id)
);

create table weather_observations (
    station_id varchar(32) not null check (length(trim(station_id)) > 0),
    observed_at timestamptz not null,
    station_name text not null check (length(trim(station_name)) > 0),
    latitude double precision not null check (latitude between -90 and 90),
    longitude double precision not null check (longitude between -180 and 180),
    altitude_meters double precision check (altitude_meters > '-Infinity'::float8 and altitude_meters < 'Infinity'::float8),
    temperature_celsius double precision check (temperature_celsius > '-Infinity'::float8 and temperature_celsius < 'Infinity'::float8),
    relative_humidity_percent double precision check (relative_humidity_percent between 0 and 100),
    precipitation_mm double precision check (precipitation_mm >= 0 and precipitation_mm < 'Infinity'::float8),
    precipitation_start_at timestamptz,
    ingested_at timestamptz not null,
    content_hash varchar(64) not null check (content_hash ~ '^[0-9a-f]{64}$'),
    metadata_hash varchar(64) not null check (metadata_hash ~ '^[0-9a-f]{64}$'),
    primary key (station_id, observed_at),
    check (((precipitation_mm is null and precipitation_start_at is null)
        or (precipitation_mm is not null and precipitation_start_at = observed_at - interval '1 hour')) is true)
);

create table refresh_states (
    source varchar(32) primary key check (source in ('NEIGHBOURHOODS', 'DISTRICTS', 'BUS_STOPS', 'AEMET')),
    lease_owner uuid,
    lease_until timestamptz,
    next_allowed_at timestamptz,
    check ((lease_owner is null) = (lease_until is null))
);

-- Reservas persistidas: permiten aplicar el presupuesto de la última hora tras un reinicio.
create table provider_call_reservations (
    id uuid primary key,
    source varchar(32) not null references refresh_states(source),
    reserved_at timestamptz not null
);
