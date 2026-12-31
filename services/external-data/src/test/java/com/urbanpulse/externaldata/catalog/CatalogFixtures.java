package com.urbanpulse.externaldata.catalog;
import java.nio.charset.StandardCharsets;
final class CatalogFixtures {
    static byte[] points() {
        return """
                {"type":"FeatureCollection","features":[
                  {"type":"Feature","properties":{"codParada":"fixture-1","nombreParada":"Parada sintética"},
                   "geometry":{"type":"Point","coordinates":[-4.42,36.72]}}
                ]}
                """.getBytes(StandardCharsets.UTF_8);
    }
    static byte[] area() {
        return """
                {"type":"FeatureCollection","features":[
                  {"type":"Feature","properties":{"ID_DISMUNI":"fixture-1","NOMBRE":"Distrito sintético"},
                   "geometry":{"type":"Polygon","coordinates":[[[-4.43,36.71],[-4.41,36.71],[-4.41,36.73],[-4.43,36.73],[-4.43,36.71]]]}}
                ]}
                """.getBytes(StandardCharsets.UTF_8);
    }
}
