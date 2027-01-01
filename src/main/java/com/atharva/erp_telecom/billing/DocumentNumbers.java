package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Numbers for invoices and credit notes, such as MH-2627-000001. CGST rule 46 asks for at most 16 characters, and for
 * consecutive numbers that are unique in a financial year.
 */
@Component
@RequiredArgsConstructor
public class DocumentNumbers {

    private static final int MAX_LENGTH = 16;

    private final JdbcTemplate jdbc;
    private final CompanyRepository companies;

    /**
     * The next number, in the caller's transaction: when that fails, the number is given back and there is no gap. The
     * price is that the counter stays locked until the caller is done, so take the number as late as possible.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String next(DocumentKind kind, String companyCode, LocalDate date) {
        String prefix = companies.findByCompanyCode(companyCode).map(CompanyEntity::getDocumentPrefix)
                .orElseThrow(() -> new IllegalStateException("Company " + companyCode + " has no documentPrefix"));
        String year = financialYear(date);
        Long n = jdbc.queryForObject("""
                INSERT INTO document_counter (company_code, financial_year, kind, last_number) VALUES (?, ?, ?, 1)
                ON CONFLICT (company_code, financial_year, kind) DO UPDATE SET last_number = document_counter.last_number + 1
                RETURNING last_number""", Long.class, companyCode, year, kind.name());
        String number = "%s%s-%s-%06d".formatted(prefix, kind.letter(), year, n);
        if (number.length() > MAX_LENGTH) {
            throw new IllegalStateException(number + " is longer than the " + MAX_LENGTH + " characters that GST allows");
        }
        return number;
    }

    /**
     * 2627 for 1 April 2026 to 31 March 2027. Always the year of the tax law, also for a company whose own books start in
     * another month.
     */
    static String financialYear(LocalDate date) {
        int start = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        return "%02d%02d".formatted(start % 100, (start + 1) % 100);
    }
}
