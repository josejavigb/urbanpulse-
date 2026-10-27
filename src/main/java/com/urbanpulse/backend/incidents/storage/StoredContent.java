package com.urbanpulse.backend.incidents.storage;

/** Resultado de guardar un fichero: bytes escritos y sha256 en hexadecimal minuscula. */
public record StoredContent(long sizeBytes, String sha256) {}
