package com.urbanpulse.audit.query;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Las fechas del listado. No usa @AssertTrue para que el error nombre el parámetro y no un método de Java. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidDates.Validator.class)
@interface ValidDates {

    String message() default "Fechas no válidas";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidDates, AuditEventQuery> {

        private static final String OUT_OF_RANGE = "está fuera del rango admitido";

        @Override
        public boolean isValid(AuditEventQuery query, ConstraintValidatorContext context) {
            context.disableDefaultConstraintViolation();
            boolean valid = true;
            if (query.from() != null && !AuditEventQuery.inRange(query.from())) {
                valid = reject(context, "from", OUT_OF_RANGE);
            }
            if (query.to() != null && !AuditEventQuery.inRange(query.to())) {
                valid = reject(context, "to", OUT_OF_RANGE);
            }
            // Con from igual a to no sale nada, pero no es un error
            if (valid && query.from() != null && query.to() != null && query.from().isAfter(query.to())) {
                valid = reject(context, "from", "no puede ser posterior a to");
            }
            return valid;
        }

        private static boolean reject(ConstraintValidatorContext context, String field, String message) {
            context.buildConstraintViolationWithTemplate(message).addPropertyNode(field).addConstraintViolation();
            return false;
        }
    }
}
