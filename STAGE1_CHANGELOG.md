# NUVORO 2.8.5 – Stage 1 change log

## Financial settlement integrity
- Database schema upgraded from 10 to 11.
- Added `entries.due_id` to associate each new settlement entry with the exact debt/receivable row.
- Added `tx.entry_id` to associate the matching people-ledger settlement record with its financial entry.
- Single and bulk settlements now create both records and update `dues.paid` in one SQLite transaction.
- Deleting a newly linked settlement reverses `dues.paid`, removes its paired people-ledger record, removes its attachments, and deletes the financial entry atomically.
- Settlement entries cannot be edited; the user must delete and recreate a newly linked settlement instead.
- Legacy settlement entries from earlier versions have no reliable debt-row ID. They are intentionally protected from editing/deletion rather than guessing which debt/receivable to change.
- Deleting a debt/receivable keeps its historical settlement transactions, detaching the references first.
- JSON backup/restore now preserves the new settlement relationships and remaps IDs on restore.

## Version
- `versionCode`: 26
- `versionName`: 2.8.5

## Validation status
- SQLite schema migration and single/bulk settlement reversal scenarios were exercised in a local SQLite test harness.
- Backup ID-remapping behavior was exercised in a local SQLite test harness.
- Kotlin source was checked for parser/syntax diagnostics, but a full Android/Gradle build was not run here. Run the GitHub Actions build and install over 2.8.4 to verify the Android build and migration on the device.
