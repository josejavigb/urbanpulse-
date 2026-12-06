-- Reserva de la subida de un adjunto (P2, spec incidents/016, ADR-0027): el estado de la fila, la clave de idempotencia
-- y los datos del intento. Las filas existentes quedan AVAILABLE y sin reserva (el valor por defecto), asi que ninguna
-- fila ni insert existente cambia. Las columnas de la reserva admiten nulo: solo las usan las subidas con clave.

alter table attachments add column status varchar(16) not null default 'AVAILABLE';
alter table attachments add column idempotency_key uuid;
alter table attachments add column received_sha256 char(64);
alter table attachments add column attempted_at timestamp(6) with time zone;
alter table attachments add column expires_at timestamp(6) with time zone;

alter table attachments add constraint attachments_status_check
    check (status in ('PENDING', 'AVAILABLE', 'FAILED', 'EXPIRED'));

-- Una fila con clave lleva siempre la huella recibida y los dos instantes de la reserva
alter table attachments add constraint attachments_reservation_check
    check (idempotency_key is null
        or (received_sha256 is not null and attempted_at is not null and expires_at is not null));

-- Se admite video/quicktime (MOV, spec 016, criterio 9)
alter table attachments drop constraint attachments_content_type_check;
alter table attachments add constraint attachments_content_type_check
    check (content_type in ('image/jpeg', 'image/png', 'video/mp4', 'video/quicktime'));

-- Una clave por autor e incidencia; las subidas sin cabecera no tienen clave y no entran en el indice
create unique index attachments_idempotency_key_idx
    on attachments (uploader_id, incident_id, idempotency_key) where idempotency_key is not null;

-- La conciliacion busca las reservas PENDING mas antiguas
create index attachments_pending_attempted_idx on attachments (attempted_at) where status = 'PENDING';

-- La cuota diaria suma los bytes de un autor desde un instante
create index attachments_uploader_created_idx on attachments (uploader_id, created_at);
