package com.urbanpulse.externaldata.resolution;

/** Solo códigos controlados: no mensajes o cuerpos de proveedores. */
public class ResolutionException extends RuntimeException {
    private final int status;
    public ResolutionException(int status, String code) { super(code); this.status = status; }
    public int status() { return status; }
}
