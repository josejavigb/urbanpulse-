package com.urbanpulse.backend.shared.geo;

import java.util.HashSet;
import java.util.List;

/** Polígono local WGS84: primer anillo exterior y huecos interiores, sin cruzar el antimeridiano. */
public record GeoPolygon(List<GeoPoint> shell, List<List<GeoPoint>> holes) {

    private static final double EDGE_TOLERANCE_DEGREES = 1e-10;

    public GeoPolygon {
        shell = validRing(shell);
        if (holes == null) {
            throw new IllegalArgumentException("La lista de huecos es obligatoria");
        }
        holes = holes.stream().map(GeoPolygon::validRing).toList();
    }

    public boolean contains(GeoPoint point) {
        if (point == null) {
            throw new IllegalArgumentException("El punto es obligatorio");
        }
        int exterior = classify(shell, point);
        if (exterior == 0) {
            return false;
        }
        for (List<GeoPoint> hole : holes) {
            int interior = classify(hole, point);
            if (interior == 1) {
                return false;
            }
            if (interior == 2) {
                return true;
            }
        }
        return true;
    }

    private static List<GeoPoint> validRing(List<GeoPoint> ring) {
        if (ring == null || ring.stream().anyMatch(p -> p == null) || new HashSet<>(ring).size() < 3) {
            throw new IllegalArgumentException("Un anillo necesita tres puntos distintos");
        }
        double area = 0;
        for (int i = 0; i < ring.size(); i++) {
            GeoPoint a = ring.get(i);
            GeoPoint b = ring.get((i + 1) % ring.size());
            if (Math.abs(a.longitude() - b.longitude()) > 180) {
                throw new IllegalArgumentException("El polígono local no puede cruzar el antimeridiano");
            }
            area += (a.longitude() - ring.get(0).longitude()) * (b.latitude() - ring.get(0).latitude())
                    - (b.longitude() - ring.get(0).longitude()) * (a.latitude() - ring.get(0).latitude());
        }
        if (area == 0) {
            throw new IllegalArgumentException("El anillo debe tener área");
        }
        return List.copyOf(ring);
    }

    // 0 fuera, 1 dentro, 2 borde. Ray casting con longitud como eje X.
    private static int classify(List<GeoPoint> ring, GeoPoint point) {
        boolean inside = false;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
            GeoPoint a = ring.get(j);
            GeoPoint b = ring.get(i);
            double dx = b.longitude() - a.longitude();
            double dy = b.latitude() - a.latitude();
            double cross = (point.longitude() - a.longitude()) * dy - (point.latitude() - a.latitude()) * dx;
            if (Math.abs(cross) <= EDGE_TOLERANCE_DEGREES * Math.hypot(dx, dy)
                    && point.longitude() >= Math.min(a.longitude(), b.longitude()) - EDGE_TOLERANCE_DEGREES
                    && point.longitude() <= Math.max(a.longitude(), b.longitude()) + EDGE_TOLERANCE_DEGREES
                    && point.latitude() >= Math.min(a.latitude(), b.latitude()) - EDGE_TOLERANCE_DEGREES
                    && point.latitude() <= Math.max(a.latitude(), b.latitude()) + EDGE_TOLERANCE_DEGREES) {
                return 2;
            }
            if ((a.latitude() > point.latitude()) != (b.latitude() > point.latitude())
                    && point.longitude() < a.longitude() + dx * (point.latitude() - a.latitude()) / dy) {
                inside = !inside;
            }
        }
        return inside ? 1 : 0;
    }
}
