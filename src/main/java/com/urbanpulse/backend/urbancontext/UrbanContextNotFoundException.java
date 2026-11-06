package com.urbanpulse.backend.urbancontext;
import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;
public class UrbanContextNotFoundException extends DomainException {
    public UrbanContextNotFoundException() { super(HttpStatus.NOT_FOUND, "URBAN_CONTEXT_NOT_FOUND", "Contexto urbano no disponible todavía"); }
}
