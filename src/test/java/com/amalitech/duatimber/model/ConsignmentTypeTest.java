package com.amalitech.duatimber.model;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The weight rules: a container is flagged only when it is heavier than its limit. */
class ConsignmentTypeTest {

    @ParameterizedTest(name = "{0} at {1} kg is overweight: {2}")
    @CsvSource({
        "DOMESTIC, 27999, false",
        "DOMESTIC, 28000, false",
        "DOMESTIC, 28001, true",
        "EXPORT,   25999, false",
        "EXPORT,   26000, false",
        "EXPORT,   26001, true",
    })
    void containerIsOverweightOnlyAboveItsLimit(ConsignmentType type, long weightKg,
            boolean expected) {
        assertEquals(expected, type.isOverweight(weightKg));
    }

    @Test
    void limitDescriptionsMatchTheReportWording() {
        assertAll(
                () -> assertEquals("domestic limit 28000",
                        ConsignmentType.DOMESTIC.limitDescription()),
                () -> assertEquals("export limit 26000",
                        ConsignmentType.EXPORT.limitDescription()));
    }

    @Test
    void fromCodeReturnsTheTypeWithThatName() {
        assertAll(
                () -> assertSame(ConsignmentType.DOMESTIC, ConsignmentType.fromCode("DOMESTIC")),
                () -> assertSame(ConsignmentType.EXPORT, ConsignmentType.fromCode("EXPORT")));
    }

    @ParameterizedTest(name = "code \"{0}\" is rejected")
    @ValueSource(strings = {"TRANSHIPMENT", "export", " EXPORT", ""})
    void fromCodeRejectsAnythingButAnExactTypeName(String code) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> ConsignmentType.fromCode(code));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("\"" + code + "\""),
                        "names the rejected code: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("expected DOMESTIC or EXPORT"),
                        "lists the valid types: " + failure.getMessage()));
    }
}
