-- Reserva del envio del correo (P3, spec lifecycle/008, D-L12): SENDING se confirma antes de enviar, para que un
-- reenvio del evento o un envio concurrente no manden el mismo correo dos veces.

alter table notifications drop constraint notifications_email_status_check;

alter table notifications add constraint notifications_email_status_check
    check (email_status in ('PENDING', 'SENDING', 'SENT', 'FAILED'));
