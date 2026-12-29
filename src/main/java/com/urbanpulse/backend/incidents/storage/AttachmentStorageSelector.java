package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Elige el almacen de adjuntos por ubicacion (spec incidents/013): la escritura usa el activo
 * (urbanpulse.storage.active-location) y la lectura y el borrado, el de la fila del adjunto.
 */
@Component
public class AttachmentStorageSelector {

    private final Map<StorageLocation, AttachmentStorage> byLocation;
    private final StorageLocation activeLocation;

    /** @throws IllegalStateException si dos adaptadores sirven la misma ubicacion o el activo no tiene adaptador */
    public AttachmentStorageSelector(List<AttachmentStorage> storages,
                                     @Value("${urbanpulse.storage.active-location:LOCAL}") StorageLocation activeLocation) {
        this.byLocation = storages.stream().collect(Collectors.toMap(AttachmentStorage::location, Function.identity()));
        if (!byLocation.containsKey(activeLocation)) {
            throw new IllegalStateException("No hay adaptador de almacenamiento para la ubicacion activa "
                    + activeLocation + (activeLocation == StorageLocation.OBJECT
                    ? ": falta el deposito en URBANPULSE_STORAGE_S3_BUCKET" : ""));
        }
        this.activeLocation = activeLocation;
    }

    /** Almacen donde se escriben los adjuntos nuevos. */
    public AttachmentStorage active() {
        return byLocation.get(activeLocation);
    }

    /** Ubicacion del almacen activo: la que se guarda en la reserva de un adjunto nuevo. */
    public StorageLocation activeLocation() {
        return activeLocation;
    }

    /** Todos los almacenes configurados, uno por ubicacion: la conciliacion los recorre (spec incidents/016). */
    public List<AttachmentStorage> all() {
        return List.copyOf(byLocation.values());
    }

    /**
     * Almacen de una ubicacion guardada en un adjunto.
     *
     * @throws AttachmentStorageUnavailableException si la aplicacion no tiene adaptador para esa ubicacion
     */
    public AttachmentStorage forLocation(StorageLocation location) {
        AttachmentStorage storage = byLocation.get(location);
        if (storage == null) {
            throw new AttachmentStorageUnavailableException();
        }
        return storage;
    }
}
