# NUVORO 2.8.7 — Integrated source

This source package combines:
- Stage 2 security: CVV2 is no longer collected, displayed, stored, or exported. Existing CVV2 database values are removed by SQLite schema migration to version 12.
- Stage 3 OCR: 16-digit card extraction with Luhn validation, Iranian IBAN extraction, and expiry-date extraction.
- Stage 4 SMS: improved bank-SMS receiver, duplicate filtering, pending-review notifications, and home-screen review indicator. SMS never creates a financial entry without user confirmation.

Other Stage 3 project files, resources, Gradle configuration, and manifest are retained. The app version is 2.8.7 (versionCode 28).

## Upgrade notes
- Install as an update over the existing app; do not uninstall first, because uninstalling can remove local app data.
- Make an in-app backup before installing.
- On first launch, database migration removes the CVV2 column and its previous values. This removal is permanent.
- OCR results must be reviewed by the user before saving a bank card.
- SMS messages are queued for review; they are not automatically posted as income or expense.

## Verification status
Static source, XML, ZIP, and SQLite migration checks were performed. An Android Gradle build and on-device runtime test have not yet been performed in this environment. Run the included GitHub Actions workflow and test installation/update on the target device before release.
