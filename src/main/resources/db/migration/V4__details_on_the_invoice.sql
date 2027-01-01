-- An invoice keeps the names, addresses, GSTINs, service codes and the GST rate of the day it was issued (CGST rule 46).
-- They are empty on the invoices that exist already, which are printed with today's details.
alter table invoice
    add column seller_name varchar(255),
    add column seller_address varchar(800),
    add column seller_gstin varchar(15),
    add column seller_state_code varchar(2),
    add column customer_name varchar(511),
    add column customer_address varchar(800),
    add column customer_gstin varchar(15),
    add column customer_state_code varchar(2),
    add column place_of_supply varchar(2),
    add column gst_rate numeric(6,3);

-- 998413: mobile telecommunications services.
alter table product add column service_code varchar(6) default '998413' not null;
alter table invoice_items add column service_code varchar(6);
