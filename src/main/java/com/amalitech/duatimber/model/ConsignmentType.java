package com.amalitech.duatimber.model;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * The consignment types and their legal weight limits. This is the only place the weight rules
 * live: adding a type (for example transhipment) means adding one constant here, and the
 * constructor makes its limit and label mandatory.
 */
public enum ConsignmentType {
    DOMESTIC(28_000, "domestic"),
    EXPORT(26_000, "export");

    private final long limitKg;
    private final String label;

    ConsignmentType(long limitKg, String label) {
        this.limitKg = limitKg;
        this.label = label;
    }

    /** A container is overweight only when it is strictly heavier than the limit. */
    boolean isOverweight(long weightKg) {
        return weightKg > limitKg;
    }

    /** The limit as the report words it, for example {@code export limit 26000}. */
    String limitDescription() {
        return label + " limit " + limitKg;
    }

    /** Returns the type whose name is exactly {@code code}, as written in a manifest. */
    static ConsignmentType fromCode(String code) {
        for (ConsignmentType type : values()) {
            if (type.name().equals(code)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown consignment type \"" + code
                + "\" (expected " + validCodes() + ")");
    }

    private static String validCodes() {
        return Arrays.stream(values()).map(Enum::name).collect(Collectors.joining(" or "));
    }
}
