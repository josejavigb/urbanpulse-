package com.urbanpulse.audit.query;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** El periodo de las estadísticas. Que falte una fecha lo dice @NotNull; aquí se mira lo que valen. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidPeriod.Validator.class)
@interface ValidPeriod {

    String message() default "Periodo no válido";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidPeriod, StatsPeriod> {

        private static final int MAX_DAYS = 366;

        @Override
        public boolean isValid(StatsPeriod period, ConstraintValidatorContext context) {
            context.disableDefaultConstraintViolation();
            LocalDate from = period.from();
            LocalDate to = period.to();
            boolean valid = true;
            if (from != null && !inRange(from)) {
                valid = ValidDates.Validator.reject(context, "from", ValidDates.Validator.OUT_OF_RANGE);
            }
            if (to != null && !inRange(to)) {
                valid = ValidDates.Validator.reject(context, "to", ValidDates.Validator.OUT_OF_RANGE);
            }
            if (!valid || from == null || to == null) {
                return valid;
            }
            if (from.isAfter(to)) {
                return ValidDates.Validator.reject(context, "from", "no puede ser posterior a to");
            }
            // Los dos días cuentan
            if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
                return ValidDates.Validator.reject(context, "to",
                        "el periodo no puede pasar de " + MAX_DAYS + " días");
            }
            return true;
        }

        // Más allá, PostgreSQL falla
        private static boolean inRange(LocalDate date) {
            return date.getYear() >= 1 && date.getYear() <= 9999;
        }
    }
}
