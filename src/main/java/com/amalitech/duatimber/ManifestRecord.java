package com.amalitech.duatimber;

/**
 * One line of a manifest: {@code vessel,container,TYPE,weightKg}. Converts between the line and
 * its parts, so the line format is defined in one place.
 */
record ManifestRecord(String vessel, String container, ConsignmentType type, long weightKg) {

    private static final String SEPARATOR = ",";
    private static final int FIELD_COUNT = 4;

    /**
     * Parses one manifest line.
     *
     * @throws IllegalArgumentException if the line does not have exactly four fields, the type is
     *     unknown, or the weight is not a whole number
     */
    static ManifestRecord parse(String line) {
        String[] fields = line.split(SEPARATOR);
        if (fields.length != FIELD_COUNT) {
            throw new IllegalArgumentException("expected " + FIELD_COUNT
                    + " comma-separated fields but found " + fields.length);
        }
        return new ManifestRecord(fields[0], fields[1], ConsignmentType.fromCode(fields[2]),
                parseWeight(fields[3]));
    }

    String toLine() {
        return String.join(SEPARATOR, vessel, container, type.name(), Long.toString(weightKg));
    }

    boolean isOverweight() {
        return type.isOverweight(weightKg);
    }

    String overweightFlag() {
        return "Overweight: " + container + " on " + vessel + ", " + weightKg + " kg ("
                + type.limitDescription() + ")";
    }

    private static long parseWeight(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException notANumber) {
            throw new IllegalArgumentException(
                    "weight \"" + text + "\" is not a whole number of kilograms", notANumber);
        }
    }
}
