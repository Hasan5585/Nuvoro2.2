# NUVORO 2.3 — Implementation status

## Included in this source
- Mobile-first dashboard shortcuts rendered as two-column square tiles.
- More/utility sections reorganized into square tile grids.
- Settings reorganized into tile-based sections.
- Bank card capture flow using Android camera intent and FileProvider.
- Gallery image selection, uCrop manual crop, and ML Kit text recognition for 16-digit card number extraction.
- Card number, IBAN, and account number encrypted locally using Android Keystore AES-GCM.
- Persian UI is intentionally enforced until the English catalogue is complete; this avoids mixed-language screens.
- Local SQLite storage and local automatic JSON backup remain in place.

## Google Drive sync status
Google Drive sync is NOT active in this build. The settings tile explains this accurately. The app still needs a registered Android OAuth client (package name and SHA-1), Drive API configuration, encrypted sync envelope/key-recovery design, conflict handling, and real-device tests. No Gmail password or private signing key should be shared.

## Important QA notes
- This source has not been built by GitHub Actions or installed on a device in this environment.
- Verify the app upgrade signature before installing over an existing build.
- Verify camera capture, crop, OCR on multiple bank-card photos, and database backup/restore on a real phone.
- Do not store CVV, PIN, or online banking passwords.
