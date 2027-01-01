package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.documents.InvoicePage.Line;
import com.atharva.erp_telecom.documents.InvoicePage.Tax;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfWriterTest {

    private final PdfWriter writer = new PdfWriter();

    private static InvoicePage page(String customer, int lines) {
        return new InvoicePage("MH-2627-000001", "30 Nov 2026",
                new PrintedParty("Photon", List.of("1 Example Road", "Mumbai 400001", "Maharashtra (27)", "GSTIN 27AAAAA0000A1Z2")),
                new PrintedParty(customer, List.of()), "1 Nov 2026 to 30 Nov 2026", "15 Dec 2026", "BA-PHOTON_MH-000001",
                "Maharashtra (27)", "₹",
                Collections.nCopies(lines, new Line("Calls", "3 records", "998413", "1,000 seconds", "0.01", "10.00")),
                "713.90", List.of(new Tax("CGST 9%", "64.25"), new Tax("SGST 9%", "64.25")), "842.40");
    }

    @Test
    void everythingIsOnThePage() throws IOException {
        byte[] pdf = writer.write("invoice", page("Zoë <b>& Sons</b> \"Łódź\"", 1));
        assertThat(PdfText.of(pdf)).contains("Tax invoice", "MH-2627-000001", "GSTIN 27AAAAA0000A1Z2", "Zoë <b>& Sons</b> \"Łódź\"",
                "Calls 998413 1,000 seconds 0.01 10.00", "3 records", "CGST 9% 64.25", "Total ₹ 842.40", "Page 1 of 1");
        assertThat(pdf.length).isLessThan(60_000);   // only the letters that are used, not the whole font
        Files.write(Path.of("target/invoice.pdf"), pdf);
    }

    @Test
    void aLongInvoiceRepeatsTheHeadOfTheTable() throws IOException {
        byte[] pdf = writer.write("invoice", page("Asha Rao", 60));
        String text = PdfText.of(pdf);
        int pages = PdfText.pages(pdf);
        assertThat(pages).isGreaterThan(1);
        assertThat(text).contains("Page " + pages + " of " + pages);
        assertThat(text.split("Description SAC", -1)).hasSize(pages + 1);
    }

    @Test
    void wrongDataFailsInsteadOfLeavingAHole() {
        assertThatThrownBy(() -> writer.write("invoice", "not an invoice")).isInstanceOf(RuntimeException.class);
    }

    @Test
    void howAmountsLook() {
        assertThat(Print.amount(new BigDecimal("0"))).isEqualTo("0.00");
        assertThat(Print.amount(new BigDecimal("999.9"))).isEqualTo("999.90");
        assertThat(Print.amount(new BigDecimal("1234.5"))).isEqualTo("1,234.50");
        assertThat(Print.amount(new BigDecimal("12345678.90"))).isEqualTo("1,23,45,678.90");
        assertThat(Print.price(new BigDecimal("0.012500"))).isEqualTo("0.0125");
        assertThat(Print.price(new BigDecimal("500.000000"))).isEqualTo("500.00");
        assertThat(Print.quantity(new BigDecimal("102400.000000"))).isEqualTo("1,02,400");
        assertThat(Print.percent(new BigDecimal("18.000"))).isEqualTo("18%");
        assertThat(Print.state("27")).isEqualTo("Maharashtra (27)");
    }
}
