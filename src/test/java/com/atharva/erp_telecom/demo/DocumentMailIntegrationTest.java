package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.billing.DocumentKind;
import com.atharva.erp_telecom.billing.BillRunService;
import com.atharva.erp_telecom.documents.DocumentFiles;
import com.atharva.erp_telecom.documents.DocumentMails;
import com.atharva.erp_telecom.documents.MailWorker;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import com.jayway.jsonpath.JsonPath;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

/** Mails against a real mail server that keeps everything to itself (Mailpit). The test starts the worker by hand. */
class DocumentMailIntegrationTest extends DemoIntegrationTestBase {

    @Container
    static GenericContainer<?> mailpit = new GenericContainer<>("axllent/mailpit:v1.35.1").withExposedPorts(1025, 8025);

    @DynamicPropertySource
    static void mail(DynamicPropertyRegistry registry) {
        registry.add("photon.mail.enabled", () -> true);
        registry.add("photon.mail.from", () -> "billing@photon.example");
        registry.add("photon.mail.every", () -> "1h");
        registry.add("spring.mail.host", mailpit::getHost);
        registry.add("spring.mail.port", () -> mailpit.getMappedPort(1025));
    }

    @Autowired MailWorker worker;
    @Autowired DocumentMails mails;
    @Autowired DocumentFiles files;
    @Autowired BillRunService billRuns;
    @Autowired UsageCorrectionService corrections;
    @MockitoSpyBean JavaMailSender sender;

    private final HttpClient http = HttpClient.newHttpClient();

    /** Every test starts with the four mails of the demo sent and an empty inbox. */
    @BeforeEach
    void emptyInbox() throws Exception {
        jdbc.update("UPDATE business_entity SET email = 'asha.rao@example.com' WHERE first_name = 'Asha'");
        worker.sendAllDue();
        http.send(request("/messages").DELETE().build(), BodyHandlers.discarding());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://%s:%d/api/v1%s".formatted(mailpit.getHost(), mailpit.getMappedPort(8025), path)));
    }

    private byte[] read(String path) throws Exception {
        return http.send(request(path).build(), BodyHandlers.ofByteArray()).body();
    }

    private List<Map<String, Object>> inbox() throws Exception {
        return JsonPath.read(new String(read("/messages")), "$.messages");
    }

    private String firstInvoice() {
        return jdbc.queryForObject("SELECT MIN(invoice_number) FROM invoice WHERE customer_name = 'Asha Rao'", String.class);
    }

    private Map<String, Object> mail(String number) {
        return jdbc.queryForMap("SELECT * FROM document_mail WHERE number = ?", number);
    }

    private void sendAgain(String number) {
        mails.sendAgain(DocumentKind.INVOICE, number, (Long) mail(number).get("finance_profile_id"));
    }

    /** As if the time until the next attempt had gone by. */
    private void due() {
        jdbc.update("UPDATE document_mail SET next_attempt_on = now() - interval '1 second' WHERE status = 'WAITING'");
    }

    private long minutesToNextAttempt(String number) {
        return Math.round(jdbc.queryForObject(
                "SELECT EXTRACT(EPOCH FROM next_attempt_on - now()) / 60 FROM document_mail WHERE number = ?", Double.class, number));
    }

    @Test
    void theCustomerGetsTheKeptFile() throws Exception {
        assertThat(jdbc.queryForList("SELECT DISTINCT status FROM document_mail", String.class)).containsExactly("SENT");
        String number = firstInvoice();
        sendAgain(number);
        sendAgain(number);   // a double click
        worker.sendAllDue();

        assertThat(inbox()).hasSize(1);
        String id = (String) inbox().get(0).get("ID");
        String message = new String(read("/message/" + id));
        assertThat((String) JsonPath.read(message, "$.Subject")).isEqualTo("Invoice " + number + " from Photon Networks LLP - Maharashtra");
        assertThat((String) JsonPath.read(message, "$.From.Address")).isEqualTo("billing@photon.example");
        assertThat((String) JsonPath.read(message, "$.To[0].Address")).isEqualTo("asha.rao@example.com");
        assertThat((String) JsonPath.read(message, "$.Text")).contains("Dear Asha Rao", "Amount: ₹ 842.40");
        assertThat((String) JsonPath.read(message, "$.Attachments[0].FileName")).isEqualTo(number + ".pdf");
        byte[] attached = read("/message/" + id + "/part/" + JsonPath.read(message, "$.Attachments[0].PartID"));
        assertThat(attached).isEqualTo(files.pdf(DocumentKind.INVOICE, number));
        assertThat(mail(number)).containsEntry("status", "SENT").containsEntry("sent_to", "asha.rao@example.com");
    }

    @Test
    void aCrashAfterSendingRepeatsTheMailWithTheSameId() throws Exception {
        String number = firstInvoice();
        sendAgain(number);
        // The server takes the mail, and then the app dies: nobody writes down that it was sent.
        doAnswer(call -> {
            call.callRealMethod();
            throw new OutOfMemoryError("a crash, for the test");
        }).doCallRealMethod().when(sender).send(any(MimeMessage.class));
        assertThatThrownBy(worker::sendAllDue).isInstanceOf(OutOfMemoryError.class);
        assertThat(mail(number)).containsEntry("status", "WAITING").containsEntry("attempts", 1);

        worker.sendAllDue();   // too early: the first attempt might still be running
        assertThat(inbox()).hasSize(1);
        due();
        worker.sendAllDue();
        assertThat(mail(number)).containsEntry("status", "SENT").containsEntry("attempts", 2);
        assertThat(inbox()).hasSize(2);
        assertThat(inbox().stream().map(m -> m.get("MessageID")).distinct()).hasSize(1);

        // Sending it again on purpose is a new mail, which no mail program should hide.
        sendAgain(number);
        worker.sendAllDue();
        assertThat(inbox().stream().map(m -> m.get("MessageID")).distinct()).hasSize(2);
    }

    @Test
    void aServerThatIsDownIsTriedFiveTimes() throws Exception {
        String number = firstInvoice();
        sendAgain(number);
        doThrow(new MailSendException("down")).when(sender).send(any(MimeMessage.class));
        for (int minutes : List.of(1, 5, 30, 120)) {
            worker.sendAllDue();
            assertThat(mail(number)).containsEntry("status", "WAITING").containsEntry("last_error", "MailSendException: down");
            assertThat(minutesToNextAttempt(number)).isEqualTo(minutes);
            due();
        }
        worker.sendAllDue();
        assertThat(mail(number)).containsEntry("status", "FAILED").containsEntry("attempts", 5);
        worker.sendAllDue();
        assertThat(mail(number)).containsEntry("attempts", 5);

        doAnswer(call -> call.callRealMethod()).when(sender).send(any(MimeMessage.class));
        sendAgain(number);
        worker.sendAllDue();
        assertThat(mail(number)).containsEntry("status", "SENT").containsEntry("last_error", null);
        assertThat(inbox()).hasSize(1);
    }

    @Test
    void aCrashInTheLastAttemptIsNotTriedForEver() {
        String number = firstInvoice();
        sendAgain(number);
        jdbc.update("UPDATE document_mail SET attempts = 5 WHERE number = ?", number);
        worker.sendAllDue();
        assertThat(mail(number)).containsEntry("status", "FAILED").containsEntry("last_error", "The last attempt did not finish");
    }

    @Test
    void withoutAnAddressNothingIsTried() throws Exception {
        String number = firstInvoice();
        jdbc.update("UPDATE business_entity SET email = NULL WHERE first_name = 'Asha'");
        sendAgain(number);
        worker.sendAllDue();
        assertThat(mail(number)).containsEntry("status", "NO_ADDRESS");
        assertThat(inbox()).isEmpty();
    }

    @Test
    void aCreditNoteAndANewInvoiceGoOutByThemselves() throws Exception {
        String note = corrections.cancel("DEMO-SWITCH", "M2-CALL-2", 1, "Test", "finance").creditNoteNumber();
        assertThat(billRuns.run(LocalDate.now().withDayOfMonth(1).plusMonths(1).minusDays(1)).invoicesCreated()).isEqualTo(2);
        worker.sendAllDue();
        assertThat(inbox()).hasSize(3);
        assertThat(inbox().stream().map(m -> (String) m.get("Subject"))).anyMatch(s -> s.startsWith("Credit note " + note));
    }
}
