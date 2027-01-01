package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.accounting.dto.ManualJournalRequest;
import com.atharva.erp_telecom.accounting.service.ManualJournalService;
import com.atharva.erp_telecom.billing.BillRunResult;
import com.atharva.erp_telecom.billing.BillRunService;
import com.atharva.erp_telecom.billing.BillingAccountRequest;
import com.atharva.erp_telecom.billing.BillingAccountService;
import com.atharva.erp_telecom.crm.dto.CustomerRequest;
import com.atharva.erp_telecom.crm.enums.BusinessEntityType;
import com.atharva.erp_telecom.crm.service.CustomerService;
import com.atharva.erp_telecom.invoicing.enums.BillingCycle;
import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.mediation.UsagePriceService;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.atharva.erp_telecom.reconciliation.ReconciliationRunEntity;
import com.atharva.erp_telecom.reconciliation.ReconciliationService;
import com.atharva.erp_telecom.reconciliation.RunStatus;
import com.atharva.erp_telecom.salesorder.dto.ActivationRequest;
import com.atharva.erp_telecom.invoicing.dto.ChargePlanRequest;
import com.atharva.erp_telecom.salesorder.dto.OrderRequest;
import com.atharva.erp_telecom.salesorder.dto.OrderResponse;
import com.atharva.erp_telecom.salesorder.dto.ProductRequest;
import com.atharva.erp_telecom.salesorder.dto.ProductResponse;
import com.atharva.erp_telecom.salesorder.enums.PlanType;
import com.atharva.erp_telecom.salesorder.service.OrderService;
import com.atharva.erp_telecom.salesorder.service.ProductService;
import com.atharva.erp_telecom.salesorder.service.SubscriptionService;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsagePipeline;
import com.atharva.erp_telecom.usage.UsageUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Two customers in the last two full months, from the order to the payment, and some usage of today that waits for
 * the next invoice. Everything goes through the services that the API uses, so the invoices, journals and balances
 * are results and not prepared rows. Usage goes straight to the pipeline behind the Kafka listener: the demo should
 * not depend on how fast messages arrive.
 */
@Component
@Profile("demo")
@RequiredArgsConstructor
class DemoStory {

    /** Asha's connection starts on the first of a month, so her figures are the same whenever the demo starts. */
    static final String ASHA = "SUB-ASHA";
    /** The company's second connection starts on the 15th: its first fee depends on the length of the month. */
    static final String OFFICE = "SUB-OFFICE";
    static final String WAREHOUSE = "SUB-WAREHOUSE";

    private static final String SWITCH = "DEMO-SWITCH";
    private static final String MAHARASHTRA = "27";
    private static final String KARNATAKA = "29";

    private final ProductService products;
    private final UsagePriceService prices;
    private final CustomerService customers;
    private final BillingAccountService billingAccounts;
    private final OrderService orders;
    private final SubscriptionService subscriptions;
    private final UsagePipeline usage;
    private final BillRunService billRuns;
    private final PaymentService payments;
    private final ManualJournalService journals;
    private final ReconciliationService reconciliation;
    private final JdbcTemplate jdbc;
    private final Clock ledgerClock;
    private final ZoneId ledgerZone;

    void tell() {
        LocalDate today = LocalDate.now(ledgerClock);
        LocalDate thisMonth = today.withDayOfMonth(1);
        LocalDate secondMonth = thisMonth.minusMonths(1);
        LocalDate firstMonth = thisMonth.minusMonths(2);

        journal("CAPITAL-1", firstMonth, "Capital paid in by the owner", "1010", "3000", "100000.00");
        ProductResponse mobile = product("POSTPAID_499", "Postpaid 499", "499.00", "100.00");
        ProductResponse business = product("BUSINESS_999", "Business 999", "999.00", null);

        long asha = customers.create(new CustomerRequest(BusinessEntityType.INDIVIDUAL, "Asha", "Rao", null,
                "asha.rao@example.com", null, "12 Lake Road", "Pune", MAHARASHTRA)).getBusinessEntityId();
        long ashaAccount = billingAccount(asha, MAHARASHTRA);
        connect(asha, ashaAccount, firstMonth, List.of(mobile), List.of(ASHA), List.of(firstMonth));

        // In another state than the company, so this customer pays IGST instead of CGST and SGST.
        long traders = customers.create(new CustomerRequest(BusinessEntityType.ENTERPRISE, null, null,
                "Example Traders Pvt Ltd", "accounts@example.org", null, "4 Market Street", "Bengaluru", KARNATAKA))
                .getBusinessEntityId();
        long tradersAccount = billingAccount(traders, KARNATAKA);
        connect(traders, tradersAccount, firstMonth, List.of(business, business), List.of(OFFICE, WAREHOUSE),
                List.of(firstMonth, firstMonth.plusDays(14)));

        rent("RENT-1", firstMonth.plusDays(4));
        useServices("M1", firstMonth);
        bill(secondMonth.minusDays(1));

        rent("RENT-2", secondMonth.plusDays(4));
        // Asha pays her first invoice in full, the company only a part, so the rest is overdue.
        pay(ashaAccount, "842.40", PaymentMethod.UPI, "UPI-1001", secondMonth.plusDays(9));
        pay(tradersAccount, "1000.00", PaymentMethod.NET_BANKING, "NEFT-2001", secondMonth.plusDays(11));
        useServices("M2", secondMonth);
        bill(thisMonth.minusDays(1));

        // Not on any invoice yet.
        use(ASHA, "TODAY-CALL", UsageUnit.SECONDS, "180", today);
        use(ASHA, "TODAY-DATA", UsageUnit.MB, "256", today);

        ReconciliationRunEntity run = reconciliation.run(today);
        if (run.getStatus() != RunStatus.BALANCED) {
            throw new IllegalStateException("The books of the demo do not balance: reconciliation run " + run.getId()
                    + " is " + run.getStatus());
        }
    }

    private ProductResponse product(String code, String name, String monthly, String oneOff) {
        ProductResponse product = products.createProduct(new ProductRequest(code, name, null, "MOBILE", null,
                List.of(new ChargePlanRequest(PlanType.POSTPAID, new BigDecimal(monthly),
                        oneOff == null ? null : new BigDecimal(oneOff), BillingCycle.MONTHLY, null, "INR", true))));
        LocalDate always = LocalDate.of(2020, 1, 1);
        price(product, UsageUnit.SECONDS, "0.01", always);
        price(product, UsageUnit.MB, "0.05", always);
        price(product, UsageUnit.COUNT, "0.25", always);
        return product;
    }

    private void price(ProductResponse product, UsageUnit unit, String rate, LocalDate from) {
        prices.add(product.chargePlans().get(0).chargePlanId(), unit.usageType(), new BigDecimal(rate), from,
                "Demo price", DemoUsers.ADMIN);
    }

    private long billingAccount(long customerId, String state) {
        return billingAccounts.create(customerId, new BillingAccountRequest(DemoBase.COMPANY, "INR", 1, 15, state, null))
                .getFinanceProfileId();
    }

    /** Orders one connection per product and activates them on their first days. */
    private void connect(long customerId, long accountId, LocalDate orderedOn, List<ProductResponse> ordered,
                         List<String> subscriberIds, List<LocalDate> starts) {
        OrderResponse order = orders.create(new OrderRequest(customerId, accountId,
                ordered.stream().map(p -> new OrderRequest.Line(p.productId(), null)).toList(), null), DemoUsers.AGENT);
        // The app dates an order now and refuses a service that starts before its order. This one is two months old.
        jdbc.update("UPDATE orders SET created_on = ? WHERE order_id = ?", orderedOn.atTime(9, 0), order.orderId());
        List<ActivationRequest.Line> lines = new ArrayList<>();
        for (int i = 0; i < subscriberIds.size(); i++) {
            lines.add(new ActivationRequest.Line(order.lines().get(i).orderLineId(), subscriberIds.get(i), null, starts.get(i)));
        }
        subscriptions.activate(order.orderId(), new ActivationRequest(lines), DemoUsers.AGENT);
        jdbc.update("""
                UPDATE contracts SET created_on = ? WHERE order_item_id IN
                (SELECT order_item_id FROM order_items WHERE order_id = ?)""", orderedOn.atTime(9, 30), order.orderId());
    }

    /** The same usage in both months. The 16th and the 20th are after the start of the second connection. */
    private void useServices(String prefix, LocalDate month) {
        use(ASHA, prefix + "-CALL-1", UsageUnit.SECONDS, "300", month.plusDays(2));
        use(ASHA, prefix + "-CALL-2", UsageUnit.MINUTES, "10", month.plusDays(7));
        use(ASHA, prefix + "-CALL-3", UsageUnit.SECONDS, "100", month.plusDays(19));
        // The switch sends this call twice. It is charged once.
        use(ASHA, prefix + "-CALL-3", UsageUnit.SECONDS, "100", month.plusDays(19));
        use(ASHA, prefix + "-DATA-1", UsageUnit.GB, "2", month.plusDays(11));
        use(ASHA, prefix + "-SMS-1", UsageUnit.COUNT, "10", month.plusDays(12));
        use(OFFICE, prefix + "-CALL-4", UsageUnit.MINUTES, "120", month.plusDays(8));
        use(WAREHOUSE, prefix + "-DATA-2", UsageUnit.GB, "5", month.plusDays(15));
    }

    private void use(String subscriber, String eventId, UsageUnit unit, String quantity, LocalDate day) {
        usage.handle(new UsageEvent(UsageEvent.SUPPORTED_SCHEMA_VERSION, eventId, SWITCH, DemoBase.COMPANY, subscriber,
                unit.usageType(), new BigDecimal(quantity), unit, day.atStartOfDay(ledgerZone).toInstant()));
    }

    /** The cycle closes on the last day of the month. */
    private void bill(LocalDate lastDay) {
        BillRunResult result = billRuns.run(lastDay);
        if (result.invoicesCreated() != 2 || result.failed() != 0) {
            throw new IllegalStateException("The bill run of the demo should make two invoices: " + result);
        }
    }

    private void pay(long accountId, String amount, PaymentMethod method, String reference, LocalDate day) {
        payments.record(accountId, new PaymentRequest(new BigDecimal(amount), method, reference, day, null), DemoUsers.FINANCE);
    }

    private void rent(String voucher, LocalDate day) {
        journal(voucher, day, "Office rent", "5100", "1010", "10000.00");
    }

    private void journal(String voucher, LocalDate day, String reason, String debit, String credit, String amount) {
        BigDecimal value = new BigDecimal(amount);
        journals.enter(new ManualJournalRequest(DemoBase.COMPANY, voucher, day, reason, List.of(
                new ManualJournalRequest.Line(debit, value, null),
                new ManualJournalRequest.Line(credit, null, value))), DemoUsers.FINANCE);
    }
}
