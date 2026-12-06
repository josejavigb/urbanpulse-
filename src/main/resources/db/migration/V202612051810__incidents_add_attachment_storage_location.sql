-- Ubicacion de cada adjunto (P2, spec incidents/013): el almacen donde esta el fichero. Los adjuntos existentes estan
-- en el disco local, y LOCAL es el valor por defecto, asi que ninguna fila ni insert existente cambia.

alter table attachments add column storage_location varchar(16) not null default 'LOCAL';

alter table attachments add constraint attachments_storage_location_check
    check (storage_location in ('LOCAL', 'OBJECT'));
