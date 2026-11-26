package com.willkez.inkwell.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.willkez.inkwell.data.DocumentStore
import java.io.File

/** Share, rename, copy and read for a document found on the device, whatever way Android gave us its address. */
object FileOps {

    fun read(ctx: Context, uri: String, limit: Int = 40 * 1024 * 1024): ByteArray? = runCatching {
        ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > limit) return@runCatching null
            }
            out.toByteArray()
        }
    }.getOrNull()

    fun copyText(ctx: Context, label: String, text: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /** A copy of the file in the app's cache, addressable through the FileProvider so any app can receive it. */
    private fun shareable(ctx: Context, uri: String, name: String): Uri? {
        val parsed = Uri.parse(uri)
        if (parsed.scheme == "file") parsed.path?.let { return FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(it)) }
        val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
        val f = File(dir, name)
        return runCatching {
            ctx.contentResolver.openInputStream(parsed)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } } ?: return null
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        }.getOrNull()
    }

    fun shareFile(ctx: Context, uri: String, name: String): Boolean {
        val u = shareable(ctx, uri, name) ?: return false
        return send(ctx, u, DocumentStore.mimeFor(name.substringAfterLast('.', "")), name)
    }

    /** A file written into the cache (an exported PDF, say) handed to the share sheet. */
    fun shareCacheFile(ctx: Context, file: File, mime: String): Boolean =
        runCatching { send(ctx, FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file), mime, file.name) }.getOrDefault(false)

    private fun send(ctx: Context, stream: Uri, mime: String, name: String): Boolean = runCatching {
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, stream)
            .putExtra(Intent.EXTRA_SUBJECT, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Share $name").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun shareText(ctx: Context, title: String, text: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title)
        ctx.startActivity(Intent.createChooser(i, "Share text").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openElsewhere(ctx: Context, uri: String, name: String): Boolean = runCatching {
        var u = Uri.parse(uri)
        if (u.scheme == "file") u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(u.path!!))
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(u, DocumentStore.mimeFor(name.substringAfterLast('.', "")))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /** The new address and name after a rename, or null when Android would not allow it. */
    data class Renamed(val uri: String, val name: String)

    fun rename(ctx: Context, uri: String, newName: String): Renamed? {
        val parsed = Uri.parse(uri)
        val safe = newName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (safe.isBlank()) return null

        // 1. A plain file path (the all-files scan).
        if (parsed.scheme == "file") {
            val from = File(parsed.path ?: return null)
            val to = File(from.parentFile, safe)
            if (to.exists()) return null
            return if (from.renameTo(to)) {
                MediaScannerConnection.scanFile(ctx, arrayOf(from.path, to.path), null, null)
                Renamed(Uri.fromFile(to).toString(), safe)
            } else null
        }

        // 2. A Storage Access Framework document (the permanent save folder).
        if (DocumentsContract.isDocumentUri(ctx, parsed)) {
            val renamed = runCatching { DocumentsContract.renameDocument(ctx.contentResolver, parsed, safe) }.getOrNull()
            if (renamed != null) return Renamed(renamed.toString(), safe)
        }

        // 3. A media-index row: with all-files access, rename the real file behind it; otherwise ask the index.
        if (parsed.authority == MediaStore.AUTHORITY) {
            val path = runCatching {
                ctx.contentResolver.query(parsed, arrayOf(MediaStore.Files.FileColumns.DATA), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            if (path != null) {
                val from = File(path)
                val to = File(from.parentFile, safe)
                if (from.exists() && !to.exists() && runCatching { from.renameTo(to) }.getOrDefault(false)) {
                    MediaScannerConnection.scanFile(ctx, arrayOf(from.path, to.path), null, null)
                    return Renamed(Uri.fromFile(to).toString(), safe)
                }
            }
            val ok = runCatching {
                ctx.contentResolver.update(parsed, ContentValues().apply { put(MediaStore.Files.FileColumns.DISPLAY_NAME, safe) }, null, null) > 0
            }.getOrDefault(false)
            if (ok) return Renamed(uri, safe)
        }
        return null
    }
}
