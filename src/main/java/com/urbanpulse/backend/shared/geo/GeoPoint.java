package com.urbanpulse.backend.shared.geo;

/** Coordenadas WGS84 en grados, sin normalización de los ejes. */
@io.swagger.v3.oas.annotations.media.Schema(requiredProperties = {"latitude", "longitude"})
public record GeoPoint(double latitude, double longitude) {

    public GeoPoint {
        if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90) {
            throw new IllegalArgumentException("La latitud debe ser finita y estar entre -90 y 90 grados");
        }
        if (!Double.isFinite(longitude) || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("La longitud debe ser finita y estar entre -180 y 180 grados");
        }
    }
}
