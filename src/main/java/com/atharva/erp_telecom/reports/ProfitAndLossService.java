package com.atharva.erp_telecom.reports;

import com.atharva.erp_telecom.accounting.enums.AccountCategory;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Revenue and expenses between two days. */
@Service
@RequiredArgsConstructor
public class ProfitAndLossService {

    /** Part of every report until revenue is spread over the days of service. */
    static final String REVENUE_NOTE = "Usage counts on the day of use, monthly fees by the days of service and one-off fees on the first day. "
            + "Monthly fees since the last month end are missing until the bill run or the revenue run books them.";

    private final LedgerReader ledger;

    public record Row(String accountCode, String accountName, BigDecimal amount) {
    }

    /** @param result revenue minus expenses: a profit, or a loss when it is negative */
    public record ProfitAndLoss(ReportHeader header, List<Row> revenue, List<Row> expenses, BigDecimal totalRevenue,
                                BigDecimal totalExpenses, BigDecimal result, String note) {
    }

    /**
     * @param from first day, or null for the start of the financial year
     * @param to   last day, or null for today
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProfitAndLoss profitAndLoss(String companyCode, LocalDate from, LocalDate to) {
        CompanyEntity company = ledger.company(companyCode);
        LocalDate lastDay = ledger.dayOrToday(to);
        LocalDate firstDay = from == null ? LedgerReader.yearStart(company, lastDay) : from;
        ReportHeader header = ledger.header(company, firstDay, lastDay);

        List<LedgerReader.AccountBalance> balances = ledger.balances(company, firstDay, lastDay);
        List<Row> revenue = balances.stream().filter(a -> a.category() == AccountCategory.REVENUE)
                .map(a -> new Row(a.accountCode(), a.accountName(), a.balance().negate())).toList();
        List<Row> expenses = balances.stream().filter(a -> a.category() == AccountCategory.EXPENSE)
                .map(a -> new Row(a.accountCode(), a.accountName(), a.balance())).toList();
        BigDecimal totalRevenue = LedgerReader.sum(revenue.stream().map(Row::amount).toList());
        BigDecimal totalExpenses = LedgerReader.sum(expenses.stream().map(Row::amount).toList());
        return new ProfitAndLoss(header, revenue, expenses, totalRevenue, totalExpenses,
                totalRevenue.subtract(totalExpenses), REVENUE_NOTE);
    }
}
