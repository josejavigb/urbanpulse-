-- Recibo y respuesta se confirman juntos. Sin purga: una reentrega conserva la foto original.
create table resolution_receipts (
    event_id uuid primary key,
    content_hash varchar(64) not null,
    response_json text,
    received_at timestamptz not null default now()
);
