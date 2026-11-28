package com.willkez.inkwell

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.willkez.inkwell.data.DeviceDocs
import com.willkez.inkwell.data.DocumentStore
import com.willkez.inkwell.ui.AppTheme
import com.willkez.inkwell.ui.ExplorerScreen
import com.willkez.inkwell.viewer.ViewerScreen
import androidx.compose.ui.graphics.Color
import com.willkez.inkwell.ui.Danger
import com.willkez.inkwell.ui.Hairline
import com.willkez.inkwell.ui.Outline
import com.willkez.inkwell.ui.Soft
import com.willkez.inkwell.ui.Muted
import com.willkez.inkwell.ui.Surf
import com.willkez.inkwell.ui.Ink
import com.willkez.inkwell.ui.Backdrop
import com.willkez.inkwell.ui.tint
import com.willkez.inkwell.ui.PalettePink
import com.willkez.inkwell.ui.PaletteTeal
import com.willkez.inkwell.ui.WordBlueDark
import com.willkez.inkwell.ui.WordBlue
import com.willkez.inkwell.ui.Pal
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import com.willkez.inkwell.data.DeviceDoc
import com.willkez.inkwell.ui.SaveFolderDialog
import com.willkez.inkwell.ui.ThemeDialog
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.platform.LocalContext
import com.willkez.inkwell.editor.EditorViewModel
import com.willkez.inkwell.ui.EditorActions
import com.willkez.inkwell.ui.EditorScreen
import com.willkez.inkwell.ui.HomeScreen

/** "Save as" picker whose MIME type matches the format, so the system never renames `file.pdf` to `file.pdf (1)`. */
private class CreateTyped : ActivityResultContracts.CreateDocument("application/octet-stream") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).setType(DocumentStore.mimeFor(input.substringAfterLast('.', "")))
}

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()
    /** Bumped whenever the app returns to the front (after the "All files access" settings page, say). */
    private val resumeTick = MutableStateFlow(0)

    override fun onResume() {
        super.onResume()
        resumeTick.value++
    }

    private fun displayNameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent?.data?.let { vm.openDocument(it) }
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        AppTheme.index = prefs.getInt("theme", 0)
        Pal.mode = prefs.getInt("themeMode", Pal.SYSTEM)
        setContent {
            Pal.systemDark = isSystemInDarkTheme()
            val dark = Pal.dark
            val ctx = LocalContext.current
            // Bars: the top bars are always coloured, so their icons stay light; the bottom bar follows the mode.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                )
                onDispose {}
            }
            // One branded palette everywhere (wallpaper colours made dialogs and chips clash with the Word-blue UI).
            val accent = WordBlue
            val scheme = if (dark) darkColorScheme(
                primary = accent, onPrimary = Color.White, secondary = PaletteTeal, tertiary = PalettePink,
                primaryContainer = tint(accent, 0.18f), onPrimaryContainer = Color(0xFFE6E9EE),
                secondaryContainer = tint(accent, 0.16f), onSecondaryContainer = Color(0xFFE6E9EE),
                tertiaryContainer = tint(PalettePink, 0.16f), onTertiaryContainer = Color(0xFFE6E9EE),
                background = Backdrop, onBackground = Ink, surface = Surf, onSurface = Ink,
                surfaceVariant = Soft, onSurfaceVariant = Muted, surfaceTint = accent,
                outline = Outline, outlineVariant = Hairline,
                inverseSurface = Color(0xFFE6E9EE), inverseOnSurface = Color(0xFF1B1B1B), error = Danger,
                surfaceContainerLowest = Color(0xFF101216), surfaceContainerLow = Color(0xFF1A1D22), surfaceContainer = Color(0xFF1F2329),
                surfaceContainerHigh = Color(0xFF262A31), surfaceContainerHighest = Color(0xFF2D323A),
            ) else lightColorScheme(
                primary = accent, onPrimary = Color.White,
                secondary = PaletteTeal, tertiary = PalettePink,
                primaryContainer = tint(accent, 0.18f), onPrimaryContainer = WordBlueDark,
                secondaryContainer = tint(accent, 0.16f), onSecondaryContainer = WordBlueDark,
                tertiaryContainer = tint(PalettePink, 0.16f),
                background = Color(0xFFFFFFFF), onBackground = Ink, surface = Color(0xFFFFFFFF), onSurface = Ink,
            )
            // Material's default text colour is black; the Surface supplies the right one for the mode.
            // The animated splash plays on a cold start only, and not when the app was opened from a file.
            var splash by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(savedInstanceState == null && intent?.data == null) }
            MaterialTheme(colorScheme = scheme) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = scheme.background, contentColor = scheme.onBackground) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                        Root()
                        if (splash) com.willkez.inkwell.ui.InkwellSplash { splash = false }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { vm.openDocument(it) }
    }

    /** Leaving the app saves a document that came from a file, so typing is never lost. */
    override fun onStop() {
        vm.autosaveNow()
        vm.saveIfDirty()
        super.onStop()
    }

    @androidx.compose.runtime.Composable
    private fun Root() {
        val ui by vm.ui.collectAsState()
        var pendingFormat by remember { mutableStateOf<String?>(null) }
        var password by remember { mutableStateOf("") }

        // The built-in reader: any document from Device documents, the recent list or the file picker that the editor can't take.
        var viewing by remember { mutableStateOf<DeviceDoc?>(null) }
        val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let {
                runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                val picked = displayNameOf(it)
                if (picked.substringAfterLast('.', "").lowercase() == "pdf") viewing = DeviceDoc(it.toString(), picked, "", 0L, 0L)
                else vm.openDocument(it)
            }
        }
        // One launcher; the mime type only seeds the picker, the extension we pass decides the format.
        var pendingFolderAction by remember { mutableStateOf<((Uri) -> Unit)?>(null) }
        var folderDialog by remember { mutableStateOf(false) }
        var themeDialog by remember { mutableStateOf(false) }
        var explorer by remember { mutableStateOf(false) }
        val saveFolder by vm.saveFolder.collectAsState()
        val askEveryTime by vm.askEveryTime.collectAsState()
        val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val then = pendingFolderAction; pendingFolderAction = null
            if (uri != null) {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                vm.setSaveTree(uri)
                then?.invoke(uri)
            }
        }
        val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.scanDevice() }
        val createDoc = rememberLauncherForActivityResult(remember { CreateTyped() }) { uri ->
            val fmt = pendingFormat
            if (uri != null && fmt != null) {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                // Save-as to docx/odt becomes the document's new home; pdf/txt/html are copies.
                vm.saveAs(uri, fmt, copyOnly = fmt !in setOf("docx", "odt"))
            }
            pendingFormat = null
        }
        val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
            uri?.let { contentResolver.openInputStream(it)?.use { s -> vm.insertPicture(s.readBytes()) } }
        }

        val actions = object : EditorActions {
            override fun save() = vm.save { askLocation("docx") }
            override fun saveCopy(format: String) = askLocation(format)
            /** The permanent folder when one is chosen; otherwise pick it once now; or the system picker if "ask every time" is on. */
            private fun askLocation(fmt: String) {
                val copyOnly = fmt !in setOf("docx", "odt")
                val tree = if (askEveryTime) null else vm.saveTree()
                when {
                    tree != null -> vm.saveToFolder(tree, fmt, copyOnly)
                    askEveryTime -> { pendingFormat = fmt; createDoc.launch(vm.suggestedName(fmt)) }
                    else -> { pendingFolderAction = { t -> vm.saveToFolder(t, fmt, copyOnly) }; pickFolder.launch(null) }
                }
            }
            override fun chooseSaveFolder() { folderDialog = true }
            override fun chooseTheme() { themeDialog = true }
            override fun openFile() = openDoc.launch(arrayOf("*/*"))
            override fun pickPicture() = pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            override fun copy(cut: Boolean) = vm.copy(cut) { text ->
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Inkwell", text))
            }
            override fun paste() {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()?.let(vm::paste)
            }
            override fun clipboardText(): String {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty()
            }
            override fun close() = vm.requestClose()
        }

        val settings = remember { getSharedPreferences("settings", MODE_PRIVATE) }
        var welcome by remember { mutableStateOf(!settings.getBoolean("onboarded", false) && !ui.open && intent?.data == null) }
        if (welcome) {
            com.willkez.inkwell.ui.OnboardingScreen {
                val first = !settings.getBoolean("onboarded", false)
                settings.edit().putBoolean("onboarded", true).apply()
                welcome = false
                // A first-time user lands in a blank page with the tour running, not on an empty list.
                if (first) vm.newDocument("blank")
            }
        } else if (ui.open) {
            BackHandler { vm.requestClose() }
            EditorScreen(vm, actions)
        } else if (viewing != null) {
            val shown = viewing!!
            ViewerScreen(
                doc = shown,
                onBack = { viewing = null },
                onEdit = if (shown.editable) ({ viewing = null; explorer = false; vm.openDocument(Uri.parse(shown.uri)) }) else null,
                onChanged = { viewing = it; vm.scanDevice() },
            )
        } else if (explorer) {
            val device by vm.device.collectAsState()
            val scanning by vm.scanning.collectAsState()
            val resume by resumeTick.collectAsState()
            val fullAccess = remember(resume) { DeviceDocs.hasFullAccess(this@MainActivity) }
            BackHandler { explorer = false }
            LaunchedEffect(resume) { vm.scanDevice() }
            ExplorerScreen(
                docs = device, scanning = scanning, fullAccess = fullAccess,
                onBack = { explorer = false }, onRefresh = vm::scanDevice,
                onGrantAccess = {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
                            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
                    } else storagePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                },
                onOpen = { d -> viewing = d },
                onBrowse = { openDoc.launch(arrayOf("*/*")) },
            )
        } else {
            val recents by vm.recents.collectAsState()
            val recovery by vm.recovery.collectAsState()
            HomeScreen(
                recents = recents,
                recovery = recovery,
                onRecover = vm::recoverDocument,
                onDiscardRecovery = vm::discardRecovery,
                onNew = vm::newDocument,
                onOpenFile = { openDoc.launch(arrayOf("*/*")) },
                onOpenRecent = { r ->
                    if (r.editable) vm.openDocument(Uri.parse(r.uri)) else viewing = DeviceDoc(r.uri, r.name, "", 0L, 0L)
                },
                onPin = { vm.pinRecent(it.uri) },
                onRemove = { vm.forgetRecent(it.uri) },
                onClear = vm::clearRecents,
                thumbFor = vm::thumbnail,
                onExplore = { explorer = true },
                onSaveFolder = { folderDialog = true },
                onTheme = { themeDialog = true },
                onTour = { settings.edit().putBoolean("tour_done", false).apply(); vm.newDocument("blank") },
                onWelcome = { welcome = true },
                saveFolderName = saveFolder,
            )
        }

        if (folderDialog) {
            SaveFolderDialog(
                folder = saveFolder, askEveryTime = askEveryTime,
                onChoose = { pendingFolderAction = null; pickFolder.launch(null) },
                onAskEveryTime = vm::setAskEveryTime, onDismiss = { folderDialog = false },
            )
        }
        if (themeDialog) {
            ThemeDialog(
                selected = AppTheme.index,
                onPick = { AppTheme.index = it; getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("theme", it).apply() },
                mode = Pal.mode,
                onMode = { Pal.mode = it; getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("themeMode", it).apply() },
                onDismiss = { themeDialog = false },
            )
        }

        // Last launch ended in a crash: offer the report, which only leaves the device if the user shares it.
        var crash by remember { mutableStateOf(java.io.File(filesDir, "crash.log").takeIf { it.exists() }?.readText()) }
        crash?.let { report ->
            AlertDialog(
                onDismissRequest = { java.io.File(filesDir, "crash.log").delete(); crash = null },
                title = { Text("Inkwell closed unexpectedly") },
                text = { Text("Your work is safe: it is autosaved while you type. You can share the crash report to help get it fixed.") },
                confirmButton = {
                    TextButton({
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), "Share crash report"))
                        java.io.File(filesDir, "crash.log").delete(); crash = null
                    }) { Text("Share report") }
                },
                dismissButton = { TextButton({ java.io.File(filesDir, "crash.log").delete(); crash = null }) { Text("Dismiss") } },
            )
        }

        if (ui.needsPassword) {
            AlertDialog(
                onDismissRequest = { vm.dismissPassword() },
                title = { Text("Password required") },
                text = { OutlinedTextField(password, { password = it }, singleLine = true, label = { Text("Password") }) },
                confirmButton = { TextButton({ val u = pendingOpenUri; vm.dismissPassword(); u?.let { vm.openDocument(it, password) } }) { Text("Open") } },
                dismissButton = { TextButton({ vm.dismissPassword() }) { Text("Cancel") } },
            )
        }
    }

    private val pendingOpenUri: Uri? get() = vm.pendingPasswordUri
}
