package com.urbanpulse.backend.shared.geo;

/** Prefiltro inclusivo: siempre hay que aplicar Haversine después. */
public record GeoBoundingBox(double minLatitude, double maxLatitude,
                             double minLongitude, double maxLongitude) {

    public GeoBoundingBox {
        new GeoPoint(minLatitude, minLongitude);
        new GeoPoint(maxLatitude, maxLongitude);
        if (minLatitude > maxLatitude || minLongitude > maxLongitude) {
            throw new IllegalArgumentException("Los límites deben estar ordenados");
        }
    }

    public static GeoBoundingBox around(GeoPoint center, double radiusMeters) {
        if (center == null || !Double.isFinite(radiusMeters) || radiusMeters < 0) {
            throw new IllegalArgumentException("El centro y un radio finito no negativo son obligatorios");
        }
        if (radiusMeters == 0) {
            return new GeoBoundingBox(center.latitude(), center.latitude(), center.longitude(), center.longitude());
        }
        double angle = Math.min(Math.PI, radiusMeters / GeoDistance.EARTH_RADIUS_METERS);
        double latitude = Math.toRadians(center.latitude());
        double minLatitude = Math.max(-90, Math.toDegrees(latitude - angle));
        double maxLatitude = Math.min(90, Math.toDegrees(latitude + angle));
        double minLongitude = -180;
        double maxLongitude = 180;
        if (minLatitude > -90 && maxLatitude < 90) {
            double delta = Math.toDegrees(Math.asin(Math.min(1, Math.sin(angle) / Math.cos(latitude))));
            double west = center.longitude() - delta;
            double east = center.longitude() + delta;
            // Una caja SQL simple no puede envolver longitudes: ampliar evita falsos negativos.
            if (west >= -180 && east <= 180) {
                minLongitude = Math.max(-180, Math.nextDown(west));
                maxLongitude = Math.min(180, Math.nextUp(east));
            }
        }
        return new GeoBoundingBox(Math.max(-90, Math.nextDown(minLatitude)),
                Math.min(90, Math.nextUp(maxLatitude)), minLongitude, maxLongitude);
    }

    public boolean contains(GeoPoint point) {
        if (point == null) {
            throw new IllegalArgumentException("El punto es obligatorio");
        }
        return point.latitude() >= minLatitude && point.latitude() <= maxLatitude
                && point.longitude() >= minLongitude && point.longitude() <= maxLongitude;
    }
}
