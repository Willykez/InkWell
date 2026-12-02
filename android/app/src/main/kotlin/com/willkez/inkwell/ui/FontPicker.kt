package com.willkez.inkwell.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.inkwell.InkwellApp
import com.willkez.inkwell.bridge.addFont
import com.willkez.inkwell.bridge.fontFamilies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The font box on the ribbon and the quick toolbar: shows the current font and opens the full list. */
@Composable
fun FontCombo(value: String, width: Int, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.width(width.dp).height(30.dp).clip(RoundedCornerShape(4.dp)).background(Surf).clickable { open = true }.padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = RibbonInk)
        Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(16.dp), tint = RibbonInk)
    }
    if (open) FontPickerDialog(value, { open = false }) { open = false; onPick(it) }
}

/**
 * Every font the document can use, with search. Fonts installed on the phone are all here, and "Add font file" brings in
 * any .ttf, .otf or .woff (a school's required typeface, say). Added fonts are kept and load again on the next start.
 */
@Composable
fun FontPickerDialog(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            all = withContext(Dispatchers.Default) {
                InkwellApp.fontsReady?.join()
                runCatching { fontFamilies() }.getOrDefault(emptyList())
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { reload() }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            note = withContext(Dispatchers.IO) {
                runCatching {
                    val file = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "font.ttf"
                    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    if (addFont(bytes, file.substringBeforeLast('.')) == 0u) "That file is not a usable font."
                    else {
                        File(ctx.filesDir, "fonts").apply { mkdirs() }.resolve(file).writeBytes(bytes)
                        "Added ${file.substringBeforeLast('.')}. Search for it below."
                    }
                }.getOrElse { "Could not read that file." }
            }
            reload()
        }
    }

    val shown = remember(all, query) {
        val q = query.trim()
        if (q.isEmpty()) FONTS + all.filter { f -> FONTS.none { it.equals(f, true) } } else all.filter { it.contains(q, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Font") },
        text = {
            Column {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search fonts") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(14.dp),
                )
                note?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = Muted) }
                Spacer(Modifier.height(6.dp))
                if (loading) Text("Loading fonts…", Modifier.padding(vertical = 16.dp), color = Muted)
                else if (shown.isEmpty()) Text("No font called \"${query.trim()}\". Use Add font file if you have it.", Modifier.padding(vertical = 16.dp), color = Muted)
                else LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(shown, key = { it }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(f) }.padding(horizontal = 8.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(f, Modifier.weight(1f), fontSize = 15.sp, fontWeight = if (f.equals(current, true)) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (f.equals(current, true)) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = WordBlue)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ pick.launch(arrayOf("*/*")) }) { Text("Add font file") } },
        dismissButton = { TextButton(onDismiss) { Text("Close") } },
    )
}
