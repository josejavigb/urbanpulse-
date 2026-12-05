-- Instante de la reserva del envio del correo (P3, issue #260, deuda D-L20): se rellena al pasar a SENDING. Una tarea
-- pasa a FAILED los correos que llevan en SENDING mas que el umbral (urbanpulse.mail.sending-timeout), sin reenviarlos.
-- Los SENDING que ya existen toman created_at, para que la tarea tambien los resuelva.

alter table notifications add column email_claimed_at timestamp(6) with time zone;

update notifications set email_claimed_at = created_at where email_status = 'SENDING';

-- Solo las reservas en curso: es lo que busca la tarea, y son muy pocas filas
create index notifications_sending_claimed_idx on notifications (email_claimed_at) where email_status = 'SENDING';
