package com.atharva.erp_telecom.utils;

/**
 * Checks a GSTIN: 2 digits for the GST state, a 10 character PAN, an entity number, Z and a check character.
 * It finds typing mistakes. Whether the number is registered is known only to the GST portal.
 */
public final class Gstin {

    private static final String FORMAT = "[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]";
    private static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private Gstin() {
    }

    public static boolean isValid(String gstin) {
        return gstin.matches(FORMAT) && gstin.charAt(14) == checkCharacter(gstin);
    }

    public static String stateCode(String gstin) {
        return gstin.substring(0, 2);
    }

    /** Base 36: every second character counts double, and a product above 35 adds both of its base 36 digits. */
    private static char checkCharacter(String gstin) {
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int product = DIGITS.indexOf(gstin.charAt(i)) * (i % 2 + 1);
            sum += product / 36 + product % 36;
        }
        return DIGITS.charAt((36 - sum % 36) % 36);
    }
}
