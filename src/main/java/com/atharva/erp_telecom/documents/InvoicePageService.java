package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.BillingAccountRepository;
import com.atharva.erp_telecom.billing.FeeType;
import com.atharva.erp_telecom.billing.InvoiceParties;
import com.atharva.erp_telecom.documents.InvoicePage.Line;
import com.atharva.erp_telecom.documents.InvoicePage.Tax;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceItemEntity;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceParty;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import com.atharva.erp_telecom.usage.UsageType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/** Reads an invoice and writes down everything that its PDF shows. */
@Service
@RequiredArgsConstructor
public class InvoicePageService {

    private final InvoiceRepository invoices;
    private final BillingAccountRepository billingAccounts;
    private final InvoiceParties parties;

    @Transactional(readOnly = true)
    public InvoicePage page(String invoiceNumber) {
        InvoiceEntity invoice = invoices.findByInvoiceNumber(invoiceNumber)
                .orElseThrow(() -> new ResourceNotFoundException("No invoice " + invoiceNumber));
        return page(invoice);
    }

    InvoicePage page(InvoiceEntity invoice) {
        if (invoice.getFinanceProfileId() == null) {
            throw new ConflictException("Invoice " + invoice.getInvoiceNumber() + " was made for an order in version 1 and has no PDF");
        }
        FinanceProfile account = billingAccounts.findById(invoice.getFinanceProfileId()).orElseThrow();
        String placeOfSupply = invoice.getPlaceOfSupply() == null ? account.getPlaceOfSupplyStateCode() : invoice.getPlaceOfSupply();
        return new InvoicePage(invoice.getInvoiceNumber(), Print.date(invoice.getInvoiceDate().toLocalDate()),
                PrintedParty.of(seller(invoice)), PrintedParty.of(customer(invoice, account)),
                Print.period(invoice.getCycleStart(), invoice.getCycleEnd()), Print.date(invoice.getDueDate()),
                account.getProfileCode(), Print.state(placeOfSupply), Print.currency(invoice.getCurrencyCode()),
                invoice.getInvoiceItemEntities().stream().sorted(Comparator.comparing(InvoiceItemEntity::getInvoiceItemId))
                        .map(InvoicePageService::line).toList(),
                Print.amount(invoice.getSubTotal()),
                taxes(gstRate(invoice), invoice.getIgstAmount().signum() == 0, invoice.getCgstAmount(),
                        invoice.getSgstAmount(), invoice.getIgstAmount()),
                Print.amount(invoice.getTotalAmount()));
    }

    /** Invoices from before slice 15 hold no details, so those of today have to do. */
    private InvoiceParty seller(InvoiceEntity invoice) {
        return invoice.getSeller() == null ? parties.seller(invoice.getCompanyCode()) : invoice.getSeller();
    }

    private InvoiceParty customer(InvoiceEntity invoice, FinanceProfile account) {
        return invoice.getCustomer() == null ? parties.customer(account) : invoice.getCustomer();
    }

    static BigDecimal gstRate(InvoiceEntity invoice) {
        return invoice.getGstRate() == null
                ? invoice.getInvoiceItemEntities().get(0).getTaxEntity().getIgstPercentage() : invoice.getGstRate();
    }

    static List<Tax> taxes(BigDecimal rate, boolean sameState, BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {
        if (!sameState) {
            return List.of(new Tax("IGST " + Print.percent(rate), Print.amount(igst)));
        }
        String half = Print.percent(rate.divide(BigDecimal.valueOf(2)));
        return List.of(new Tax("CGST " + half, Print.amount(cgst)), new Tax("SGST " + half, Print.amount(sgst)));
    }

    private static Line line(InvoiceItemEntity item) {
        String code = item.getServiceCode() == null ? Product.MOBILE_SERVICES : item.getServiceCode();
        String amount = Print.amount(item.getBaseAmount());
        String price = Print.price(item.getUnitPrice());
        if (item.getFeeType() == FeeType.ONE_OFF) {
            return new Line(item.getAdditionalInfo(), null, code, "1", price, amount);
        }
        if (item.getFeeType() != null) {
            long days = ChronoUnit.DAYS.between(item.getFirstDay(), item.getLastDay()) + 1;
            // The description ends with the same days in another form.
            String description = item.getAdditionalInfo().replace(", " + item.getFirstDay() + " to " + item.getLastDay(), "");
            return new Line(description, Print.period(item.getFirstDay(), item.getLastDay()), code, days == 1 ? "1 day" : days + " days", price + " a month", amount);
        }
        int records = item.getQuantity();
        return new Line(name(item.getUsageType()), records == 1 ? "1 record" : records + " records", code,
                Print.quantity(item.getUsageQuantity()) + unit(item.getUsageType()), price, amount);
    }

    static String name(UsageType type) {
        return switch (type) {
            case VOICE -> "Calls";
            case DATA -> "Data";
            case SMS -> "Messages";
        };
    }

    static String unit(UsageType type) {
        return switch (type) {
            case VOICE -> " seconds";
            case DATA -> " MB";
            case SMS -> "";
        };
    }
}
