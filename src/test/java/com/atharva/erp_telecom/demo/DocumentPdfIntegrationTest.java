package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.billing.DocumentKind;
import com.atharva.erp_telecom.documents.DocumentFiles;
import com.atharva.erp_telecom.documents.InvoicePageService;
import com.atharva.erp_telecom.documents.PdfText;
import com.atharva.erp_telecom.documents.PdfWriter;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The invoices and credit notes of the demo on paper. */
class DocumentPdfIntegrationTest extends DemoIntegrationTestBase {

    @Autowired InvoicePageService pages;
    @Autowired PdfWriter writer;
    @Autowired DocumentFiles files;
    @Autowired UsageCorrectionService corrections;

    private String print(String number) throws Exception {
        byte[] pdf = writer.write("invoice", pages.page(number));
        Files.write(Path.of("target", number + ".pdf"), pdf);
        return PdfText.of(pdf);
    }

    private List<String> numbersOf(String customer) {
        return jdbc.queryForList("SELECT invoice_number FROM invoice WHERE customer_name = ? ORDER BY invoice_id", String.class, customer);
    }

    @Test
    void aConsumerInTheSameState() throws Exception {
        assertThat(print(numbersOf("Asha Rao").get(0))).contains("12 Lake Road", "Maharashtra (27)", "Monthly fee, Postpaid 499, SUB-ASHA 998413", "499.00 a month",
                "One-off fee", "1,000 seconds", "2,048 MB", "Taxable value 713.90", "CGST 9% 64.25", "SGST 9% 64.25", "Total ₹ 842.40")
                .doesNotContain("IGST");
    }

    @Test
    void aBusinessInAnotherState() throws Exception {
        assertThat(print(numbersOf("Example Traders Pvt Ltd").get(0))).contains("Example Traders Pvt Ltd", "Karnataka (29)", "IGST 18%",
                "999.00 a month").doesNotContain("CGST");
    }

    @Test
    void anInvoiceFromBeforeSlice15ShowsTheDetailsOfToday() throws Exception {
        String number = numbersOf("Asha Rao").get(1);
        String before = print(number);
        jdbc.update("""
                UPDATE invoice SET seller_name = NULL, seller_address = NULL, seller_gstin = NULL, seller_state_code = NULL,
                customer_name = NULL, customer_address = NULL, customer_gstin = NULL, customer_state_code = NULL,
                place_of_supply = NULL, gst_rate = NULL WHERE invoice_number = ?""", number);
        jdbc.update("UPDATE invoice_items SET service_code = NULL");
        // Without an address and a GSTIN no file is kept, because it would stay wrong for ever.
        jdbc.update("UPDATE companies SET gst_number = NULL");
        assertThatThrownBy(() -> files.pdf(DocumentKind.INVOICE, number)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("gstNumber");
        jdbc.update("UPDATE companies SET gst_number = '27AAAAA0000A1Z2'");
        assertThat(print(number)).isEqualTo(before);
    }

    @Test
    void aCreditNoteNamesItsInvoice() throws Exception {
        String note = corrections.cancel("DEMO-SWITCH", "M1-CALL-1", 1, "Secret reason", "finance").creditNoteNumber();
        byte[] pdf = files.pdf(DocumentKind.CREDIT_NOTE, note);
        Files.write(Path.of("target", note + ".pdf"), pdf);
        assertThat(note).startsWith("MHC-");
        assertThat(PdfText.of(pdf)).contains("Credit note", note, "For invoice " + numbersOf("Asha Rao").get(0), "Invoice date",
                        "12 Lake Road", "SUB-ASHA", "300 seconds 0.01 3.00", "Taxable value 3.00", "CGST 9% 0.27", "SGST 9% 0.27",
                        "Total credited ₹ 3.54", "For Photon Networks LLP - Maharashtra", "Authorised signatory")
                .doesNotContain("IGST", "Secret reason", "Tax invoice");
    }

    @Test
    void everyoneGetsTheSameFileForEver() {
        String number = numbersOf("Example Traders Pvt Ltd").get(0);
        List<CompletableFuture<byte[]>> atOnce = IntStream.range(0, 6)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> files.pdf(DocumentKind.INVOICE, number))).toList();
        byte[] first = atOnce.get(0).join();
        assertThat(atOnce).allSatisfy(file -> assertThat(file.join()).isEqualTo(first));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM document_file WHERE number = ?", Integer.class, number)).isEqualTo(1);

        // Even a change that nothing should make does not reach the file.
        jdbc.update("UPDATE invoice SET customer_address = 'Elsewhere' WHERE invoice_number = ?", number);
        assertThat(files.pdf(DocumentKind.INVOICE, number)).isEqualTo(first);
    }

    @Test
    void aNumberThatDoesNotExist() {
        assertThatThrownBy(() -> files.pdf(DocumentKind.INVOICE, "MH-2627-999999")).hasMessage("No invoice MH-2627-999999");
        assertThatThrownBy(() -> files.pdf(DocumentKind.CREDIT_NOTE, "MH-2627-000001")).hasMessageStartingWith("No credit note");
        assertThat(count("document_file WHERE number LIKE '%9999'")).isZero();
    }
}
