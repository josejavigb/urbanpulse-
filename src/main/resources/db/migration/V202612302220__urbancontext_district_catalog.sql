create table urban_district_catalog (
    singleton boolean primary key default true check(singleton),
    version text not null,
    items_json text not null,
    checked_at timestamptz not null
);
