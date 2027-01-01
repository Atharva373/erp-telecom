package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.FeeType;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceItemEntity;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceParty;
import com.atharva.erp_telecom.usage.UsageType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * One invoice with its lines and credit notes.
 *
 * @param invoice  as in the list
 * @param seller   seller, customer, placeOfSupply and gstRate are null on an invoice from before slice 15
 * @param mail     null for an invoice from before there was any mail
 */
public record InvoiceDetails(InvoiceRow invoice, LocalDate cycleStart, LocalDate cycleEnd, InvoiceParty seller, InvoiceParty customer,
                             String placeOfSupply, BigDecimal gstRate, BigDecimal taxableValue, BigDecimal cgstAmount,
                             BigDecimal sgstAmount, BigDecimal igstAmount, List<Line> lines, List<CreditNoteRow> creditNotes,
                             MailState mail) {

    /**
     * A fee has feeType, description, subscriptionId, firstDay and lastDay. Usage has usageType, records and quantity,
     * in seconds, MB or messages.
     */
    public record Line(FeeType feeType, String description, Long subscriptionId, LocalDate firstDay, LocalDate lastDay,
                       UsageType usageType, Integer records, BigDecimal quantity, String serviceCode, BigDecimal price,
                       BigDecimal amount) {
    }

    static InvoiceDetails of(InvoiceEntity i, InvoiceRow row, List<CreditNoteRow> creditNotes, MailState mail) {
        return new InvoiceDetails(row, i.getCycleStart(), i.getCycleEnd(), i.getSeller(), i.getCustomer(), i.getPlaceOfSupply(),
                i.getGstRate(), i.getSubTotal(), i.getCgstAmount(), i.getSgstAmount(), i.getIgstAmount(),
                i.getInvoiceItemEntities().stream().sorted(Comparator.comparing(InvoiceItemEntity::getInvoiceItemId))
                        .map(InvoiceDetails::line).toList(), creditNotes, mail);
    }

    private static Line line(InvoiceItemEntity item) {
        boolean usage = item.getUsageType() != null;
        return new Line(item.getFeeType(), item.getAdditionalInfo(), item.getContractId(), item.getFirstDay(), item.getLastDay(),
                item.getUsageType(), usage ? item.getQuantity() : null, item.getUsageQuantity(), item.getServiceCode(),
                item.getUnitPrice(), item.getBaseAmount());
    }
}
