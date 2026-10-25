package com.urbanpulse.backend.incidents.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.incidents.LocationSource;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class IncidentCreateRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    void validate_validRequest_noViolations() {
        assertThat(validator.validate(request("Farola apagada", "Calle Larios", null, 36.7196, -4.4214)))
                .isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(doubles = {90.0001, -90.0001})
    void validate_latitudeInvalid_singleViolationOnLatitude(Double latitude) {
        assertSingleViolationOn(request("t", null, null, latitude, 0.0), "latitude");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(doubles = {180.0001, -180.0001})
    void validate_longitudeInvalid_singleViolationOnLongitude(Double longitude) {
        assertSingleViolationOn(request("t", null, null, 0.0, longitude), "longitude");
    }

    @ParameterizedTest
    @ValueSource(doubles = {90.0, -90.0})
    void validate_latitudeAtBoundary_noViolations(double latitude) {
        assertThat(validator.validate(request("t", null, null, latitude, 0.0))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(doubles = {180.0, -180.0})
    void validate_longitudeAtBoundary_noViolations(double longitude) {
        assertThat(validator.validate(request("t", null, null, 0.0, longitude))).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void validate_titleBlankOrNull_violationOnTitle(String title) {
        assertSingleViolationOn(request(title, null, null, 0.0, 0.0), "title");
    }

    @Test
    void validate_titleTooLong_violationOnTitle() {
        assertSingleViolationOn(request("a".repeat(201), null, null, 0.0, 0.0), "title");
    }

    @Test
    void validate_titleAtMaxLength_noViolations() {
        assertThat(validator.validate(request("a".repeat(200), null, null, 0.0, 0.0))).isEmpty();
    }

    @Test
    void validate_descriptionTooLong_violationOnDescription() {
        assertSingleViolationOn(request("t", "a".repeat(5001), null, 0.0, 0.0), "description");
    }

    @Test
    void validate_descriptionNullOrAtMaxLength_noViolations() {
        assertThat(validator.validate(request("t", null, null, 0.0, 0.0))).isEmpty();
        assertThat(validator.validate(request("t", "a".repeat(5000), null, 0.0, 0.0))).isEmpty();
    }

    @Test
    void validate_categoryTooLong_violationOnCategory() {
        assertSingleViolationOn(request("t", null, "a".repeat(101), 0.0, 0.0), "category");
    }

    @Test
    void validate_categoryNullOrAtMaxLength_noViolations() {
        assertThat(validator.validate(request("t", null, null, 0.0, 0.0))).isEmpty();
        assertThat(validator.validate(request("t", null, "a".repeat(100), 0.0, 0.0))).isEmpty();
    }

    @Test
    void validate_gpsWithoutAccuracy_singleViolationOnAccuracyConsistency() {
        assertSingleViolationOn(request(LocationSource.GPS, null), "accuracyConsistentWithLocationSource");
    }

    @Test
    void validate_gpsWithNegativeAccuracy_violation() {
        assertThat(validator.validate(request(LocationSource.GPS, -1.0))).isNotEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = LocationSource.class, names = {"MAP", "MANUAL"})
    void validate_mapOrManualWithAccuracy_singleViolationOnAccuracyConsistency(LocationSource source) {
        assertSingleViolationOn(request(source, 12.5), "accuracyConsistentWithLocationSource");
    }

    @Test
    void validate_withoutLocationSource_violationOnLocationSource() {
        assertSingleViolationOn(request(null, null), "locationSource");
    }

    @Test
    void validate_consistentAccuracy_noViolations() {
        assertThat(validator.validate(request(LocationSource.GPS, 12.5))).isEmpty();
        assertThat(validator.validate(request(LocationSource.GPS, 0.0))).isEmpty();
        assertThat(validator.validate(request(LocationSource.MAP, null))).isEmpty();
        assertThat(validator.validate(request(LocationSource.MANUAL, null))).isEmpty();
    }

    private static IncidentCreateRequest request(
            String title, String description, String category, Double latitude, Double longitude) {
        return new IncidentCreateRequest(
                title, description, category, latitude, longitude, LocationSource.MAP, null);
    }

    private static IncidentCreateRequest request(LocationSource locationSource, Double accuracyMeters) {
        return new IncidentCreateRequest("t", null, null, 0.0, 0.0, locationSource, accuracyMeters);
    }

    private static void assertSingleViolationOn(IncidentCreateRequest request, String property) {
        Set<ConstraintViolation<IncidentCreateRequest>> violations = validator.validate(request);
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getPropertyPath()).hasToString(property);
    }
}
