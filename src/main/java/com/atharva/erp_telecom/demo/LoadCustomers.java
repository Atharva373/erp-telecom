package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.billing.BillingAccountRequest;
import com.atharva.erp_telecom.billing.BillingAccountService;
import com.atharva.erp_telecom.crm.dto.CustomerRequest;
import com.atharva.erp_telecom.crm.enums.BusinessEntityType;
import com.atharva.erp_telecom.crm.service.CustomerService;
import com.atharva.erp_telecom.invoicing.dto.ChargePlanRequest;
import com.atharva.erp_telecom.invoicing.enums.BillingCycle;
import com.atharva.erp_telecom.mediation.UsagePriceService;
import com.atharva.erp_telecom.salesorder.dto.ActivationRequest;
import com.atharva.erp_telecom.salesorder.dto.OrderRequest;
import com.atharva.erp_telecom.salesorder.dto.OrderResponse;
import com.atharva.erp_telecom.salesorder.dto.ProductRequest;
import com.atharva.erp_telecom.salesorder.dto.ProductResponse;
import com.atharva.erp_telecom.salesorder.enums.PlanType;
import com.atharva.erp_telecom.salesorder.service.OrderService;
import com.atharva.erp_telecom.salesorder.service.ProductService;
import com.atharva.erp_telecom.salesorder.service.SubscriptionService;
import com.atharva.erp_telecom.usage.UsageUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The customers of the load test, on top of the demo data. After a restart it continues where it stopped, so the test
 * may kill the app at any time.
 */
@Slf4j
@Component
@Profile("demo & load")
@Order(3)
class LoadCustomers implements ApplicationRunner {

    static final String PRODUCT = "LOAD_199";

    private final ProductService products;
    private final UsagePriceService prices;
    private final CustomerService customers;
    private final BillingAccountService billingAccounts;
    private final OrderService orders;
    private final SubscriptionService subscriptions;
    private final JdbcTemplate jdbc;
    private final Clock ledgerClock;
    private final int count;

    LoadCustomers(ProductService products, UsagePriceService prices, CustomerService customers,
                  BillingAccountService billingAccounts, OrderService orders, SubscriptionService subscriptions,
                  JdbcTemplate jdbc, Clock ledgerClock, @Value("${photon.load.customers}") int count) {
        this.products = products;
        this.prices = prices;
        this.customers = customers;
        this.billingAccounts = billingAccounts;
        this.orders = orders;
        this.subscriptions = subscriptions;
        this.jdbc = jdbc;
        this.ledgerClock = ledgerClock;
        this.count = count;
    }

    @Override
    public void run(ApplicationArguments args) {
        Set<String> done = new HashSet<>(jdbc.queryForList(
                "SELECT subscriber_id FROM contracts WHERE subscriber_id LIKE '" + LoadPlan.SUBSCRIBER_PREFIX + "%'", String.class));
        if (done.size() < count) {
            long product = product();
            LocalDate start = LoadPlan.lastFullMonth(LocalDate.now(ledgerClock));
            for (int i = 0; i < count; i++) {
                if (!done.contains(LoadPlan.subscriber(i))) {
                    connect(i, product, start);
                }
            }
        }
        log.info("{} customers are ready for the load test", count);
    }

    private long product() {
        List<ProductResponse> existing = products.getAllProducts().stream()
                .filter(p -> p.productCode().equals(PRODUCT)).toList();
        ProductResponse product = existing.isEmpty() ? products.createProduct(new ProductRequest(PRODUCT, "Load test 199",
                null, "MOBILE", null, List.of(new ChargePlanRequest(PlanType.POSTPAID, new BigDecimal("199.00"), null,
                BillingCycle.MONTHLY, null, "INR", true)))) : existing.get(0);
        // A price that is there already is left alone, in case the app was killed between two of them.
        long plan = product.chargePlans().get(0).chargePlanId();
        Set<Object> priced = new HashSet<>();
        prices.list(plan).forEach(p -> priced.add(p.price().getUsageType()));
        price(plan, UsageUnit.SECONDS, LoadPlan.PER_SECOND, priced);
        price(plan, UsageUnit.MB, LoadPlan.PER_MB, priced);
        price(plan, UsageUnit.COUNT, LoadPlan.PER_SMS, priced);
        return product.productId();
    }

    private void price(long plan, UsageUnit unit, BigDecimal rate, Set<Object> priced) {
        if (!priced.contains(unit.usageType())) {
            prices.add(plan, unit.usageType(), rate, LocalDate.of(2020, 1, 1), "Load test price", DemoUsers.ADMIN);
        }
    }

    private void connect(int i, long product, LocalDate start) {
        long customer = customers.create(new CustomerRequest(BusinessEntityType.INDIVIDUAL, "Load", "Customer " + i, null,
                null, null, null, null, "27")).getBusinessEntityId();
        long account = billingAccounts.create(customer, new BillingAccountRequest(DemoBase.COMPANY, "INR", 1, 15, "27", null))
                .getFinanceProfileId();
        OrderResponse order = orders.create(new OrderRequest(customer, account,
                List.of(new OrderRequest.Line(product, null)), null), DemoUsers.AGENT);
        // As in DemoStory: the app dates an order now, and a service cannot start before its order.
        jdbc.update("UPDATE orders SET created_on = ? WHERE order_id = ?", start.atTime(9, 0), order.orderId());
        subscriptions.activate(order.orderId(), new ActivationRequest(List.of(new ActivationRequest.Line(
                order.lines().get(0).orderLineId(), LoadPlan.subscriber(i), null, start))), DemoUsers.AGENT);
        jdbc.update("""
                UPDATE contracts SET created_on = ? WHERE order_item_id IN
                (SELECT order_item_id FROM order_items WHERE order_id = ?)""", start.atTime(9, 30), order.orderId());
    }
}
