-- Invoices and credit notes get short numbers without gaps, such as MH-2627-000001 (CGST rules 46 and 53). Documents that
-- exist already keep their number.
alter table companies add column document_prefix varchar(3);
alter table companies add constraint uk_companies_document_prefix unique (document_prefix);

create table document_counter (
    company_code varchar(50) not null,
    financial_year varchar(4) not null,
    kind varchar(20) not null,
    last_number bigint not null,
    primary key (company_code, financial_year, kind)
);

drop sequence usage_invoice_number_seq;
drop sequence credit_note_number_seq;
