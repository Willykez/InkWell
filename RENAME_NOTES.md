# Inkwell rename notes

Delete these old files from your repo (copying a zip over it does not remove them):
- android/app/src/main/kotlin/com/willkez/inkwell/WordcraftApp.kt
- android/app/src/main/res/drawable-nodpi/wordcraft_logo.png

Kept on purpose: the upstream `repository` link in Cargo.toml (attribution) and the external crates craft-proof, craft-libs, craft-i18n.
Format-internal markers were renamed (urn:inkwell:..., inkwell:glossary.read, Inkwell_20_Arrow), so files saved by older builds may not round-trip those markers.
Secrets are now plain: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD (old INKWELL_*/WORDCRAFT_* names are no longer read).

## ai16 clean-up
No files need deleting. Removed: the Mailings tab from the app, 12 unused Kotlin functions/values (openExternally, moveObject, toggleTheme, C_ORANGE, C_PURPLE, iconBtn, pillChip, OutlineBorder, ParamDialog, BordersDialog, PageBordersDialog, PALETTE), the helpers only they used, and two unused colours.
The engine's mail-merge code (crates/engine/src/cmd/mailings.rs) is still there, unreachable from the app: it is wired into session state, so removing it needs a compile to check.

## ai20 ribbon clean-up
Hidden from the ribbon (still reachable by search): see HIDDEN in ui/RibbonModel.kt. Tabs Developer, Zotero and Help removed.
Commands that only returned {"done":true}, a caret position or a switch value no longer open a dialog; Word Count and Check Accessibility now show readable text.
Styles: "New style" now asks for a name (it failed with "name is required"); "Manage" removed.
