package com.urbanpulse.backend.shared.geo;

/** Distancias sobre la esfera terrestre mediante Haversine (ADR-0006). */
public final class GeoDistance {

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    private GeoDistance() {
    }

    public static double distanceMeters(GeoPoint a, GeoPoint b) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("Los dos puntos son obligatorios");
        }

        double latitudeA = Math.toRadians(a.latitude());
        double latitudeB = Math.toRadians(b.latitude());
        double halfLatitudeDifference = (latitudeB - latitudeA) / 2;
        double halfLongitudeDifference = Math.toRadians(b.longitude() - a.longitude()) / 2;
        double latitudeSin = Math.sin(halfLatitudeDifference);
        double longitudeSin = Math.sin(halfLongitudeDifference);
        double haversine = latitudeSin * latitudeSin
                + Math.cos(latitudeA) * Math.cos(latitudeB) * longitudeSin * longitudeSin;

        // El redondeo puede sacar el valor del intervalo, especialmente en antípodas.
        haversine = Math.max(0, Math.min(1, haversine));
        return 2 * EARTH_RADIUS_METERS
                * Math.atan2(Math.sqrt(haversine), Math.sqrt(1 - haversine));
    }
}
