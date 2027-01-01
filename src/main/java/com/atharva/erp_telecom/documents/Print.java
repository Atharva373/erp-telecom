package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.crm.enums.IndianState;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** How dates, amounts and states look on paper. */
final class Print {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private Print() {
    }

    static String date(LocalDate date) {
        return DAY.format(date);
    }

    /** 1 Nov 2026 to 30 Nov 2026. */
    static String period(LocalDate first, LocalDate last) {
        return date(first) + " to " + date(last);
    }

    /** Two decimals and Indian groups: 1,23,456.70. */
    static String amount(BigDecimal amount) {
        return groups(amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString());
    }

    /** A price keeps the decimals it has, but at least two: 0.01 and 0.0125. */
    static String price(BigDecimal price) {
        BigDecimal plain = price.stripTrailingZeros();
        return groups(plain.setScale(Math.max(2, plain.scale())).toPlainString());
    }

    static String quantity(BigDecimal quantity) {
        return groups(quantity.stripTrailingZeros().toPlainString());
    }

    /** The rate in percent without zeros at the end: 18 or 2.5. */
    static String percent(BigDecimal rate) {
        return rate.stripTrailingZeros().toPlainString() + "%";
    }

    static String state(String code) {
        IndianState state = IndianState.fromCode(code);
        return state == null ? code : state.getName() + " (" + code + ")";
    }

    static String currency(String code) {
        return "INR".equals(code) ? "₹" : code;
    }

    /** Java's own formats only know groups of one size. */
    private static String groups(String number) {
        int point = number.indexOf('.');
        String whole = point < 0 ? number : number.substring(0, point);
        return whole.replaceAll("(?<=\\d)(?=(\\d\\d)+\\d$)", ",") + number.substring(whole.length());
    }
}
