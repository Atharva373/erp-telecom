package com.atharva.erp_telecom.reports;

import java.time.LocalDate;
import java.util.List;

/**
 * What a report is about, and whether it can still change.
 *
 * @param from                     first day, or null for a report that adds up everything until a day
 * @param status                   FINAL once every posting period of the report is locked. A closed period can still
 *                                 be opened again
 * @param openPeriods              the posting periods that are not locked, such as "2027-1"
 * @param journalsInOtherCurrencies journals that are not in the report because the company's currency is another one
 */
public record ReportHeader(String companyCode, String companyName, String currencyCode, LocalDate from, LocalDate to,
                           Status status, List<String> openPeriods, long journalsInOtherCurrencies) {

    public enum Status { FINAL, PROVISIONAL }
}
