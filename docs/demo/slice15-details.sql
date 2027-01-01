-- For a database with the company PHOTON_MH from before slice 15. Start the app once first: it brings the new columns.
-- Without these details the bill run refuses to bill, because a GST invoice has to show them. They are made up.
-- On a real company use PATCH /companies/{id} instead.
UPDATE companies
SET document_prefix = COALESCE(document_prefix, 'MH'),
    address_line1 = COALESCE(address_line1, '1 Example Road'),
    city = COALESCE(city, 'Mumbai'),
    pin_code = COALESCE(pin_code, '400001'),
    gst_number = COALESCE(gst_number, '27AAAAA0000A1Z2')
WHERE company_code = 'PHOTON_MH' AND state_code = '27';
