package com.urbanpulse.backend.urbancontext;

/** Fuentes fijas del Ayuntamiento de Málaga; nunca se aceptan URLs de una petición. */
public enum UrbanSource {
    NEIGHBORHOODS("https://datosabiertos.malaga.eu/recursos/urbanismoEInfraestructura/planimetria/callejero/da_cartografiaBarrio-4326.geojson", false),
    DISTRICTS("https://datosabiertos.malaga.eu/recursos/urbanismoEInfraestructura/planimetria/callejero/da_cartografiaDistritoMunicipal-4326.geojson", false),
    BUS_STOPS("https://datosabiertos.malaga.eu/recursos/transporte/EMT/EMTLineasYParadas/lineasyparadas.geojson", true);
    private final String url;
    private final boolean point;
    UrbanSource(String url, boolean point) { this.url = url; this.point = point; }
    public String url() { return url; }
    public boolean point() { return point; }
}
