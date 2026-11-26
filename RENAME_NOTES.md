# Inkwell rename notes

Delete these old files from your repo (copying a zip over it does not remove them):
- android/app/src/main/kotlin/com/willkez/inkwell/WordcraftApp.kt
- android/app/src/main/res/drawable-nodpi/wordcraft_logo.png

Kept on purpose: the upstream `repository` link in Cargo.toml (attribution) and the external crates craft-proof, craft-libs, craft-i18n.
Format-internal markers were renamed (urn:inkwell:..., inkwell:glossary.read, Inkwell_20_Arrow), so files saved by older builds may not round-trip those markers.
Secrets are now plain: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD (old INKWELL_*/WORDCRAFT_* names are no longer read).
