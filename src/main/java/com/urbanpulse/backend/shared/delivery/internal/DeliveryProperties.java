package com.urbanpulse.backend.shared.delivery.internal;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración del canal de entrega (spec shared/004, criterios 8 a 10; ADR-0025). Los valores por defecto están en
 * application.yml, cada uno con su variable de entorno.
 *
 * @param destinations   URL y clave de servicio de cada destino; sin ellas, la aplicación arranca y la entrega a ese
 *                       destino lanza
 * @param connectTimeout tiempo para conectar en cada intento
 * @param readTimeout    tiempo para recibir la respuesta en cada intento
 * @param totalTimeout   plazo de la llamada entera, con sus reintentos y esperas
 * @param retry          reintentos ante un fallo transitorio
 * @param circuitBreaker umbrales del Circuit Breaker de cada destino
 * @param maxResponseBytes tamaño máximo de la respuesta que lee deliverAndRead (spec shared/006); por encima, la
 *                       respuesta es ilegible
 */
@ConfigurationProperties("urbanpulse.delivery")
record DeliveryProperties(Map<String, Destination> destinations, Duration connectTimeout, Duration readTimeout,
                          Duration totalTimeout, Retry retry, CircuitBreaker circuitBreaker, int maxResponseBytes) {

    DeliveryProperties {
        destinations = destinations == null ? Map.of() : Map.copyOf(destinations);
        if (maxResponseBytes <= 0) {
            throw new IllegalArgumentException("urbanpulse.delivery.max-response-bytes tiene que ser mayor que 0");
        }
    }

    record Destination(String url, String serviceKey) {

        // Nunca muestra la clave: el record se puede acabar imprimiendo en un log
        @Override
        public String toString() {
            return "Destination[url=" + url + ", serviceKey=" + (serviceKey == null || serviceKey.isBlank()
                    ? "<vacía>" : "<oculta>") + "]";
        }
    }

    record Retry(int maxAttempts, Duration initialWait, double multiplier, double jitter) {
    }

    record CircuitBreaker(int slidingWindowSize, int minimumNumberOfCalls, float failureRateThreshold,
                          Duration waitInOpenState, int permittedCallsInHalfOpenState) {
    }

    /** La variable de entorno de la URL de un destino, para los mensajes: audit → URBANPULSE_DELIVERY_AUDIT_URL. */
    static String urlVariable(String destination) {
        return "URBANPULSE_DELIVERY_" + upper(destination) + "_URL";
    }

    /** La variable de entorno de la clave de un destino: external-data → EXTERNAL_DATA_SERVICE_KEY. */
    static String keyVariable(String destination) {
        return upper(destination) + "_SERVICE_KEY";
    }

    private static String upper(String destination) {
        return destination.toUpperCase(Locale.ROOT).replace('-', '_');
    }
}
