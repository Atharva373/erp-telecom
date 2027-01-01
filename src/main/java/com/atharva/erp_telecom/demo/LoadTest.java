package com.atharva.erp_telecom.demo;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Sends usage for a month over Kafka to a running app, waits until everything is booked, runs the month end, and
 * compares each charge with its own calculation. A program of its own, without Spring: docker-compose.load.yml starts it
 * next to the app. It never talks to the app while usage is processed, so the app may be killed and started again.
 */
public final class LoadTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final String USAGE = "FROM mediated_usage WHERE source_system = '" + LoadPlan.SOURCE + "'";

    /** @param nothingNewFor give up when no record was booked for this long */
    record Settings(String kafka, String topic, String jdbcUrl, String dbUser, String dbPassword, String app,
                    String password, int customers, int records, Duration nothingNewFor) {
    }

    record Report(int records, int copies, double usageSeconds, double billRunSeconds, double reconciliationSeconds,
                  List<String> problems) {

        long perSecond() {
            return Math.round(records / usageSeconds);
        }

        String text(int customers) {
            String figures = String.format(Locale.ROOT, """

                    ---- Load test ------------------------------------------------
                    Usage:          %,d records and %,d sent twice, %,d customers
                                    %.1f s, %,d records per second
                    Bill run:       %.1f s for %,d invoices
                    Reconciliation: %.1f s
                    Processors:     %d
                    """, records, copies, customers, usageSeconds, perSecond(), billRunSeconds, customers,
                    reconciliationSeconds, Runtime.getRuntime().availableProcessors());
            return figures + (problems.isEmpty()
                    ? "Result:         OK, every record is charged once and the books balance\n"
                    : "Result:         FAILED\n  - " + String.join("\n  - ", problems) + "\n")
                    + "---------------------------------------------------------------";
        }
    }

    private final Settings settings;
    private final LoadPlan plan;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    LoadTest(Settings settings) {
        this.settings = settings;
        this.plan = new LoadPlan(settings.customers(), settings.records(),
                LoadPlan.lastFullMonth(LocalDate.now(ZONE)));
    }

    public static void main(String[] args) throws Exception {
        // Without Spring nothing reads the app's log settings, and the Kafka client says a lot.
        ((Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME)).setLevel(Level.WARN);
        Settings settings = new Settings(env("SPRING_KAFKA_BOOTSTRAP_SERVERS", "localhost:9092"), "usage.events.v1",
                env("SPRING_DATASOURCE_URL", "jdbc:postgresql://localhost:5433/photon_erp"), env("DB_USERNAME", "photon"),
                env("DB_PASSWORD", "photon"), env("LOAD_APP", "http://localhost:8001"), env("LOAD_PASSWORD", "photon-demo"),
                Integer.parseInt(env("LOAD_CUSTOMERS", "1000")), Integer.parseInt(env("LOAD_RECORDS", "100000")),
                Duration.ofMinutes(3));
        Report report = new LoadTest(settings).run();
        System.out.println(report.text(settings.customers()));
        System.exit(report.problems().isEmpty() ? 0 : 1);
    }

    Report run() throws Exception {
        try (Connection db = DriverManager.getConnection(settings.jdbcUrl(), settings.dbUser(), settings.dbPassword())) {
            waitForCustomers(db);
            if (number(db, "SELECT COUNT(*) " + USAGE) > 0) {
                throw new IllegalStateException("This database has the usage of an earlier run. Remove it with "
                        + "'docker compose -f docker-compose.load.yml down -v' and start again");
            }
            say("Sending " + plan.records() + " records");
            send();
            waitUntilBooked(db);
            double usageSeconds = decimal(db, "SELECT EXTRACT(EPOCH FROM MAX(modified_on) - MIN(created_on)) " + USAGE);

            say("All usage is booked. Bill run");
            String token = login();
            LocalDate monthEnd = plan.month().plusMonths(1).minusDays(1);
            long start = System.nanoTime();
            JsonNode bills = post("/dev/billing/runs?runDate=" + monthEnd, token);
            double billRunSeconds = secondsSince(start);

            say("Reconciliation");
            start = System.nanoTime();
            JsonNode books = post("/dev/reconciliation/runs?asOf=" + LocalDate.now(ZONE), token);
            double reconciliationSeconds = secondsSince(start);
            return new Report(plan.records(), plan.copies(), usageSeconds, billRunSeconds, reconciliationSeconds,
                    problems(db, bills, books));
        }
    }

    private void waitForCustomers(Connection db) throws Exception {
        say("Waiting for " + plan.customers() + " customers");
        long deadline = System.nanoTime() + Duration.ofMinutes(10).toNanos();
        while (true) {
            boolean ready = number(db, "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'contracts'") > 0
                    && number(db, "SELECT COUNT(*) FROM contracts WHERE subscriber_id LIKE '" + LoadPlan.SUBSCRIBER_PREFIX + "%'")
                    >= plan.customers();
            if (ready) {
                return;
            }
            if (System.nanoTime() > deadline) {
                throw new IllegalStateException("The app has not made its customers within 10 minutes; see its log");
            }
            Thread.sleep(1000);
        }
    }

    private void send() throws Exception {
        Properties config = new Properties();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, settings.kafka());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.LINGER_MS_CONFIG, 20);
        AtomicReference<Exception> failure = new AtomicReference<>();
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(config)) {
            for (int n = 0; n < plan.records(); n++) {
                var event = plan.event(n, ZONE);
                String value = json.writeValueAsString(event);
                send(producer, event.subscriberId(), value, failure);
                if (n % LoadPlan.COPY_EVERY == 0) {
                    // Another key, so the copy often goes to another partition and arrives at the same moment.
                    send(producer, "copy-" + n, value, failure);
                }
            }
        }
        if (failure.get() != null) {
            throw new IllegalStateException("Kafka did not take all records", failure.get());
        }
    }

    private void send(KafkaProducer<String, String> producer, String key, String value, AtomicReference<Exception> failure) {
        producer.send(new ProducerRecord<>(settings.topic(), key, value), (metadata, e) -> {
            if (e != null) {
                failure.compareAndSet(null, e);
            }
        });
    }

    private void waitUntilBooked(Connection db) throws Exception {
        long booked = 0;
        long lastProgress = System.nanoTime();
        long lastSaid = lastProgress;
        while (booked < plan.records()) {
            Thread.sleep(500);
            long now = number(db, "SELECT COUNT(*) " + USAGE + " AND status = 'POSTED'");
            if (now > booked) {
                booked = now;
                lastProgress = System.nanoTime();
            } else if (secondsSince(lastProgress) > settings.nothingNewFor().toSeconds()) {
                say("Nothing new for " + settings.nothingNewFor().toSeconds() + " s, going on with " + booked + " records");
                return;
            }
            if (secondsSince(lastSaid) >= 10) {
                say(booked + " of " + plan.records() + " booked");
                lastSaid = System.nanoTime();
            }
        }
    }

    private List<String> problems(Connection db, JsonNode bills, JsonNode books) throws SQLException {
        List<String> problems = new ArrayList<>();
        expect(problems, "invoices", plan.customers(), bills.path("invoicesCreated").asLong());
        expect(problems, "accounts that the bill run could not bill", 0, bills.path("failed").asLong());
        if (!"BALANCED".equals(books.path("status").asText())) {
            problems.add("The reconciliation is " + books.path("status").asText() + ": " + books.path("findings"));
        }
        problems.addAll(chargeProblems(db));
        return problems;
    }

    /** Compares every single charge, not only the totals: two mistakes could cancel out there. */
    List<String> chargeProblems(Connection db) throws SQLException {
        List<String> problems = new ArrayList<>();
        expect(problems, "rejected records", 0, number(db, "SELECT COUNT(*) FROM rejected_usage"));
        expect(problems, "journals of usage", plan.records(), number(db, """
                SELECT COUNT(*) FROM journal_entries WHERE event_type = 'UNBILLED_REVENUE_ACCRUED'
                AND source_transaction_id LIKE '%s:%%'""".formatted(LoadPlan.SOURCE)));

        Map<String, BigDecimal> charged = new HashMap<>();
        long rows = 0;
        try (Statement statement = db.createStatement();
             ResultSet row = statement.executeQuery("SELECT source_event_id, amount " + USAGE)) {
            while (row.next()) {
                charged.put(row.getString(1), row.getBigDecimal(2));
                rows++;
            }
        }
        expect(problems, "charged records", plan.records(), rows);
        long wrong = 0;
        for (int n = 0; n < plan.records(); n++) {
            BigDecimal amount = charged.get(LoadPlan.eventId(n));
            if (amount == null || amount.compareTo(plan.amount(n)) != 0) {
                wrong++;
            }
        }
        expect(problems, "records with a missing or wrong amount", 0, wrong);
        return problems;
    }

    private static void expect(List<String> problems, String what, long expected, long actual) {
        if (expected != actual) {
            problems.add(what + ": " + actual + " instead of " + expected);
        }
    }

    private String login() throws Exception {
        String body = json.writeValueAsString(Map.of("username", DemoUsers.ADMIN, "password", settings.password()));
        // The app may just be starting again.
        for (int i = 0; i < 120; i++) {
            try {
                HttpResponse<String> answer = http.send(HttpRequest.newBuilder(URI.create(settings.app() + "/users/login"))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                        HttpResponse.BodyHandlers.ofString());
                if (answer.statusCode() == 200) {
                    return json.readTree(answer.body()).path("jwt").asText();
                }
            } catch (IOException e) {
                // Not up yet.
            }
            Thread.sleep(1000);
        }
        throw new IllegalStateException("Could not log in to " + settings.app() + " within two minutes");
    }

    private JsonNode post(String path, String token) throws Exception {
        HttpResponse<String> answer = http.send(HttpRequest.newBuilder(URI.create(settings.app() + path))
                        .header("Authorization", "Bearer " + token).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        if (answer.statusCode() != 200) {
            throw new IllegalStateException(path + " answered " + answer.statusCode() + ": " + answer.body());
        }
        return json.readTree(answer.body());
    }

    private static long number(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            row.next();
            return row.getLong(1);
        }
    }

    private static double decimal(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            row.next();
            return row.getDouble(1);
        }
    }

    private static double secondsSince(long start) {
        return (System.nanoTime() - start) / 1e9;
    }

    private static void say(String text) {
        System.out.println(text);
    }

    private static String env(String name, String otherwise) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? otherwise : value;
    }
}
