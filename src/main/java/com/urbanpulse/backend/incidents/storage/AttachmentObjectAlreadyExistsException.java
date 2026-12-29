package com.urbanpulse.backend.incidents.storage;

/**
 * store encontro ya un objeto con esa clave y no lo ha tocado (creacion condicional, spec incidents/016, T2).
 * Es definitivo: esta llamada no ha escrito nada. Quien llama decide comprobando el objeto con inspect.
 */
public class AttachmentObjectAlreadyExistsException extends IllegalStateException {

    /** Sin la clave fisica: un 500 escribe la excepcion en el log (spec incidents/019, criterio 14). */
    public AttachmentObjectAlreadyExistsException() {
        super("Ya existe un objeto con esa clave");
    }
}
