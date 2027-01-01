package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.documents.InvoicePageService;
import com.atharva.erp_telecom.documents.PdfText;
import com.atharva.erp_telecom.documents.PdfWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The invoices of the demo on paper. */
class InvoicePdfIntegrationTest extends DemoIntegrationTestBase {

    @Autowired InvoicePageService pages;
    @Autowired PdfWriter writer;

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
        assertThat(print(number)).isEqualTo(before);
    }
}
