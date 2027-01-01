-- PostgreSQL makes no index for a link to another table. Without one, the bill run reads every subscription again for each
-- billing account, which the load test showed with 1,000 customers.
create index ix_contracts_billing_account on contracts (finance_profile_id);
create index ix_order_items_order on order_items (order_id);
create index ix_finance_profile_customer on finance_profile (business_entity_id);
create index ix_invoice_items_invoice on invoice_items (invoice_id);
