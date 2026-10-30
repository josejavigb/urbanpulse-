-- Estado de entrega del correo de cada notificacion (P3, spec lifecycle/005, decision 3): nulo si no se pidio correo,
-- y PENDING, SENT o FAILED si se pidio. Las notificaciones que ya existen quedan con null.

alter table notifications add column email_status varchar(10);

alter table notifications add constraint notifications_email_status_check
    check (email_status in ('PENDING', 'SENT', 'FAILED'));
