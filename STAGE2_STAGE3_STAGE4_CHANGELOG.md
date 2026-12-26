# NUVORO 2.8.7 integration notes

- Integrated Stage 3 OCR extraction: Luhn-validated card number, IR IBAN, and expiry date.
- Preserved Stage 2 CVV2 removal and added schema version 12 migration for databases from version 11.
- Preserved Stage 4 SMS receiver and pending-review UI.
- Preserved Stage 3 schema migration for `entries.due_id` and `tx.entry_id`.
- Updated app version to 2.8.7 / versionCode 28.
