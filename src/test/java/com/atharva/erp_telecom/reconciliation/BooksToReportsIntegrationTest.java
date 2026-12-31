package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The example of the slice 9 and 10 designs: two customers, two month ends, the reports of January and over 1 April. */
class BooksToReportsIntegrationTest extends CustomerJourneyTestBase {

    private ResultActions report(String name, String... params) throws Exception {
        var request = get("/reports/" + name).param("companyCode", "PHOTON_MH");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return as("AUDITOR", request).andExpect(status().isOk());
    }

    private void journal(String voucher, String date, String reason, String debitAccount, String creditAccount, String amount) throws Exception {
        send("FINANCE", "/journals", """
                {"companyCode": "PHOTON_MH", "voucherNumber": "%s", "date": "%s", "reason": "%s",
                 "lines": [{"accountCode": "%s", "debit": %s}, {"accountCode": "%s", "credit": %s}]}
                """.formatted(voucher, date, reason, debitAccount, amount, creditAccount, amount)).andExpect(status().isCreated());
    }

    /** A second customer in Karnataka, in service for the whole cycle from 5 December, for 300.00 a month. */
    private void startVikram() throws Exception {
        ResultActions product = send("ADMIN", "/products", """
                {"productCode": "MOBILE_300", "productName": "Mobile 300", "productCategory": "MOBILE",
                 "chargePlans": [{"planType": "POSTPAID", "billingCycle": "MONTHLY", "currency": "INR", "defaultPlan": true,
                                  "recurringCharge": 300.00}]}
                """).andExpect(status().isCreated());
        int customer = id(send("AGENT", "/customers", """
                {"type": "INDIVIDUAL", "firstName": "Vikram", "lastName": "Shetty", "email": "vikram@example.com", "stateCode": "29"}
                """).andExpect(status().isCreated()), "$.id");
        int billingAccount = id(send("AGENT", "/customers/" + customer + "/billing-accounts", """
                {"companyCode": "PHOTON_MH", "currencyCode": "INR", "billCycleDay": 5, "paymentTermDays": 15, "stateCode": "29"}
                """).andExpect(status().isCreated()), "$.id");
        ResultActions order = send("AGENT", "/orders", """
                {"customerId": %d, "billingAccountId": %d, "lines": [{"productId": %d}]}
                """.formatted(customer, billingAccount, id(product, "$.productId"))).andExpect(status().isCreated());
        jdbc.update("UPDATE orders SET created_on = '2026-12-04' WHERE order_id = ?", id(order, "$.orderId"));
        int contract = id(send("AGENT", "/orders/" + id(order, "$.orderId") + "/activate", """
                {"lines": [{"orderLineId": %d, "subscriberId": "KA-300", "startDate": "2026-12-05"}]}
                """.formatted(id(order, "$.lines[0].orderLineId"))).andExpect(status().isOk()), "$[0].subscriptionId");
        jdbc.update("UPDATE contracts SET created_on = '2026-12-20' WHERE contract_id = ?", contract);
    }

    /** The run on the 1st, and again: the second one finds nothing to book. The seed has a third account, without fees. */
    private void monthEndOn(String day, String upTo) throws Exception {
        now = Instant.parse(day + "T05:00:00Z");
        for (boolean first : new boolean[]{true, false}) {
            as("FINANCE", post("/revenue/runs")).andExpect(status().isOk()).andExpect(jsonPath("$.upTo").value(upTo))
                    .andExpect(jsonPath("$.accounts").value(3)).andExpect(jsonPath("$.failedAccounts.length()").value(0))
                    .andExpect(jsonPath("$.journals").value(first ? greaterThan(0) : is(0)));
        }
    }

    @Test
    void twoCustomersCapitalAndRentEndInReportsThatAgree() throws Exception {
        startCustomer();
        startVikram();
        monthEndOn("2027-01-01", "2026-12-31");
        now = Instant.parse("2027-01-05T05:00:00Z");
        as("ADMIN", post("/dev/billing/runs").param("runDate", "2027-01-04")).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(2)).andExpect(jsonPath("$.failed").value(0));
        now = Instant.parse("2027-01-10T05:00:00Z");
        send("FINANCE", "/billing-accounts/" + account + "/payments", """
                {"amount": 1200.00, "method": "CHEQUE", "reference": "004512", "receivedOn": "2027-01-10"}
                """).andExpect(status().isCreated());
        journal("CAP-1", "2027-01-01", "Capital of the owner", "1010", "3000", "10000.00");
        now = Instant.parse("2027-01-31T05:00:00Z");
        journal("RENT-1", "2027-01-15", "Rent for January", "5100", "1010", "2000.00");

        monthEndOn("2027-02-01", "2027-01-31");

        ResultActions trialBalance = report("trial-balance", "asOf", "2027-01-31")
                .andExpect(jsonPath("$.totalDebit").value(12049.4)).andExpect(jsonPath("$.totalCredit").value(12049.4))
                .andExpect(jsonPath("$.header.status").value("PROVISIONAL")).andExpect(jsonPath("$.accounts.length()").value(9));
        String[][] expected = {{"1010", "debit", "9200.0"}, {"1100", "debit", "153.5"}, {"1150", "debit", "695.9"},
                {"2230", "credit", "206.47"}, {"3000", "credit", "10000.0"}, {"4100", "credit", "9.0"},
                {"4200", "credit", "1333.93"}, {"4300", "credit", "500.0"}, {"5100", "debit", "2000.0"}};
        for (int i = 0; i < expected.length; i++) {
            trialBalance.andExpect(jsonPath("$.accounts[" + i + "].accountCode").value(expected[i][0]))
                    .andExpect(jsonPath("$.accounts[" + i + "]." + expected[i][1]).value(Double.parseDouble(expected[i][2])));
        }

        report("accounts/1010", "from", "2027-01-01", "to", "2027-01-31").andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[2].description").value("Rent for January"))
                .andExpect(jsonPath("$.lines[2].balance").value(9200.0));
        report("profit-and-loss", "from", "2026-12-01", "to", "2026-12-31")
                .andExpect(jsonPath("$.totalRevenue").value(1043.94)).andExpect(jsonPath("$.result").value(1043.94));
        report("profit-and-loss", "from", "2027-01-01", "to", "2027-01-31")
                .andExpect(jsonPath("$.totalRevenue").value(798.99)).andExpect(jsonPath("$.totalExpenses").value(2000.0))
                .andExpect(jsonPath("$.result").value(-1201.01));
        report("profit-and-loss", "to", "2027-01-31").andExpect(jsonPath("$.result").value(-157.07));

        report("balance-sheet", "asOf", "2027-01-31")
                .andExpect(jsonPath("$.assets[0].amount").value(9200.0)).andExpect(jsonPath("$.assets[1].amount").value(354.0))
                .andExpect(jsonPath("$.assets[2].amount").value(695.9)).andExpect(jsonPath("$.totalAssets").value(10249.9))
                .andExpect(jsonPath("$.liabilities[0].amount").value(200.5)).andExpect(jsonPath("$.liabilities[1].amount").value(206.47))
                .andExpect(jsonPath("$.equity[0].amount").value(10000.0)).andExpect(jsonPath("$.equity[1].amount").value(-157.07))
                .andExpect(jsonPath("$.totalLiabilitiesAndEquity").value(10249.9)).andExpect(jsonPath("$.balanced").value(true));
        expectBalanced("2027-02-02");

        // 3 February: Asha's service ended on 25 January, so 96.58 of January was not earned
        now = Instant.parse("2027-02-03T05:00:00Z");
        send("AGENT", "/subscriptions/" + subscription + "/terminate", "{\"endDate\": \"2027-01-25\", \"reason\": \"Moved away\"}")
                .andExpect(status().isOk());
        as("AUDITOR", get("/subscriptions/" + subscription + "/earned-fees")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parts.length()").value(5)).andExpect(jsonPath("$.parts[4].amount").value(-96.58))
                .andExpect(jsonPath("$.total").value(1176.06));      // 500.00 and the two invoice lines of 338.03
        report("profit-and-loss", "from", "2027-01-01", "to", "2027-01-31").andExpect(jsonPath("$.totalRevenue").value(702.41));
        now = Instant.parse("2027-02-05T05:00:00Z");
        as("ADMIN", post("/dev/billing/runs").param("runDate", "2027-02-04")).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(2)).andExpect(jsonPath("$.failed").value(0));
        expectBalanced("2027-02-06");
        report("balance-sheet", "asOf", "2027-02-06").andExpect(jsonPath("$.totalAssets").value(10106.38))
                .andExpect(jsonPath("$.equity[1].amount").value(-214.94)).andExpect(jsonPath("$.balanced").value(true));

        // 1 April: a new year without a closing journal
        jdbc.update("""
                INSERT INTO posting_periods (company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (1, 2027, 4, 'OPEN', '2027-04-01 00:00:00', '2027-04-30 23:59:59', NOW())""");
        now = Instant.parse("2027-04-01T05:00:00Z");
        journal("RENT-2", "2027-04-01", "Rent for April", "5100", "1010", "2000.00");
        report("balance-sheet", "asOf", "2027-03-31").andExpect(jsonPath("$.equity.length()").value(2))
                .andExpect(jsonPath("$.equity[1].amount").value(-214.94));
        report("balance-sheet").andExpect(jsonPath("$.equity[1].name").value("Result of earlier years"))
                .andExpect(jsonPath("$.equity[1].amount").value(-214.94)).andExpect(jsonPath("$.equity[2].amount").value(-2000.0))
                .andExpect(jsonPath("$.totalAssets").value(8106.38)).andExpect(jsonPath("$.balanced").value(true));
        report("profit-and-loss").andExpect(jsonPath("$.result").value(-2000.0));
        report("balance-sheet", "asOf", "2027-01-31").andExpect(jsonPath("$.totalAssets").value(10153.32));
    }
}
