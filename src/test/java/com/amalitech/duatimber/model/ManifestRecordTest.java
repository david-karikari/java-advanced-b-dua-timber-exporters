package com.amalitech.duatimber.model;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Reading and writing one manifest line, and the flag text the report prints for it. */
class ManifestRecordTest {

    private static final String EXPORT_LINE = "VESSEL_001,DUA001-23,EXPORT,26334";

    @Test
    void parseSplitsALineIntoItsFields() {
        ManifestRecord record = ManifestRecord.parse(EXPORT_LINE);

        assertEquals(new ManifestRecord("VESSEL_001", "DUA001-23", ConsignmentType.EXPORT, 26_334),
                record);
    }

    @Test
    void toLineWritesTheLineThatParseReads() {
        assertEquals(EXPORT_LINE, ManifestRecord.parse(EXPORT_LINE).toLine());
    }

    @Test
    void overweightExportFlagMatchesTheOriginalReport() {
        ManifestRecord record = ManifestRecord.parse(EXPORT_LINE);

        assertAll(
                () -> assertTrue(record.isOverweight()),
                () -> assertEquals(
                        "Overweight: DUA001-23 on VESSEL_001, 26334 kg (export limit 26000)",
                        record.overweightFlag()));
    }

    @Test
    void overweightDomesticFlagNamesTheDomesticLimit() {
        ManifestRecord record = ManifestRecord.parse("VESSEL_007,DUA007-04,DOMESTIC,28001");

        assertAll(
                () -> assertTrue(record.isOverweight()),
                () -> assertEquals(
                        "Overweight: DUA007-04 on VESSEL_007, 28001 kg (domestic limit 28000)",
                        record.overweightFlag()));
    }

    @Test
    void domesticWeightAboveTheExportLimitIsNotOverweight() {
        assertFalse(ManifestRecord.parse("VESSEL_007,DUA007-05,DOMESTIC,27000").isOverweight());
    }

    /**
     * {@code String.split} drops trailing empty strings, so trailing commas are accepted, exactly
     * as in the original. Whether they should be rejected is an open question for operations
     * (DESIGN_DECISIONS.md).
     */
    @ParameterizedTest(name = "\"{0}\" is accepted")
    @ValueSource(strings = {EXPORT_LINE + ",", EXPORT_LINE + ",,,"})
    void trailingEmptyFieldsAreIgnoredAsInTheOriginal(String line) {
        assertEquals(ManifestRecord.parse(EXPORT_LINE), ManifestRecord.parse(line));
    }

    @ParameterizedTest(name = "\"{0}\" is rejected")
    @ValueSource(strings = {
        "",
        "VESSEL_001,DUA001-01,EXPORT",
        "VESSEL_001,DUA001-01,EXPORT,20000,extra",
    })
    void lineWithoutExactlyFourFieldsIsRejected(String line) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> ManifestRecord.parse(line));

        assertTrue(failure.getMessage().startsWith("expected 4 comma-separated fields"),
                failure.getMessage());
    }

    @ParameterizedTest(name = "weight \"{0}\" is rejected")
    @ValueSource(strings = {"heavy", "20000.5", "26x500"})
    void weightThatIsNotAWholeNumberIsRejectedKeepingTheCause(String weight) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> ManifestRecord.parse("VESSEL_001,DUA001-01,EXPORT," + weight));

        assertAll(
                () -> assertEquals("weight \"" + weight
                        + "\" is not a whole number of kilograms", failure.getMessage()),
                () -> assertInstanceOf(NumberFormatException.class, failure.getCause()));
    }
}
