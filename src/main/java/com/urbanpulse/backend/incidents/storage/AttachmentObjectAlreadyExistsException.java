package com.urbanpulse.backend.incidents.storage;

/**
 * store encontro ya un objeto con esa clave y no lo ha tocado (creacion condicional, spec incidents/016, T2).
 * Es definitivo: esta llamada no ha escrito nada. Quien llama decide comprobando el objeto con inspect.
 */
public class AttachmentObjectAlreadyExistsException extends IllegalStateException {

    public AttachmentObjectAlreadyExistsException(String storageKey) {
        super("Ya existe un objeto con la clave " + storageKey);
    }
}
