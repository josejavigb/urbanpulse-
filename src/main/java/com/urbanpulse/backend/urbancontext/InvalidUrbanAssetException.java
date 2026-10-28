package com.urbanpulse.backend.urbancontext;
import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;
public class InvalidUrbanAssetException extends DomainException {
    public InvalidUrbanAssetException() { super(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_URBAN_ASSET", "El activo no pertenece a los candidatos del contexto"); }
}
