package com.urbanpulse.backend.lifecycle.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Cuerpo de PUT /auto-close-deadlines/{categoryId} (spec lifecycle/017, decisión 2): el plazo en días enteros, de 3 a
 * 90 y obligatorio. Un valor que no es un número entero (15.5, "15", "quince") se rechaza con 400 MALFORMED_REQUEST
 * (criterio 4): Jackson convertiría 15.5 en 15 sin avisar.
 */
public record SetAutoCloseDeadlineRequest(
        @NotNull @Min(3) @Max(90) @JsonDeserialize(using = WholeNumber.class) Integer days) {

    /** Solo acepta un número entero de JSON; el null no llega aquí y lo rechaza @NotNull con 422. */
    static class WholeNumber extends ValueDeserializer<Integer> {

        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return (Integer) context.handleUnexpectedToken(Integer.class, parser);
            }
            return parser.getIntValue();
        }
    }
}
