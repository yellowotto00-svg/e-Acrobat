package com.epdf.reader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.widget.Toast
import java.io.File

class OpenDocumentActivity : Activity() {
    companion object {
        const val EXTRA_DIRECT_LOCAL_PATH = "extra_direct_local_path"
        const val EXTRA_DIRECT_DISPLAY_NAME = "extra_direct_display_name"
        const val EXTRA_DIRECT_MIME = "extra_direct_mime"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncoming(intent)
        finish()
    }

    private fun collectCandidateUris(incoming: Intent): List<Uri> {
        val list = LinkedHashSet<Uri>()
        incoming.data?.let { list.add(it) }
        incoming.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { list.add(it) }
            }
        }
        @Suppress("DEPRECATION")
        val extraStream = if (Build.VERSION.SDK_INT >= 33) {
            incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            incoming.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        extraStream?.let { list.add(it) }
        @Suppress("DEPRECATION")
        val nested = if (Build.VERSION.SDK_INT >= 33) {
            incoming.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            incoming.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        nested?.data?.let { list.add(it) }
        return list.toList()
    }

    private fun handleIncoming(incoming: Intent?) {
        if (incoming == null) {
            launchMain(null, null, null)
            return
        }
        val candidates = collectCandidateUris(incoming)
        if (candidates.isEmpty()) {
            launchMain(null, null, null)
            return
        }

        val docsDir = File(cacheDir, "docs").apply { mkdirs() }
        // Eski artık .tmp dosyalarını temizle (telefon belleğini düşük tut)
        runCatching {
            val cutoff = System.currentTimeMillis() - 60L * 60L * 1000L
            docsDir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".tmp") && f.lastModified() < cutoff) f.delete()
            }
        }

        val seq = System.nanoTime()
        var firstError: Throwable? = null

        for (uri in candidates) {
            // 1. file:// URI ise doğrudan oku
            if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
                val rawFile = File(uri.path!!)
                val f = if (rawFile.exists()) rawFile else File(Uri.decode(uri.path))
                if (f.exists() && f.canRead() && f.length() > 0L) {
                    val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: incoming.type
                    launchMain(f.absolutePath, f.name, mime)
                    return
                }
            }

            // 2. ÖNCE akışı kopyala (query/getType çağrısından ÖNCE — MIUI tek seferlik izin koruması!)
            val tmpFile = File(docsDir, "open_${seq}.tmp")
            var copied = false
            val attempts: List<() -> java.io.InputStream?> = listOf(
                { contentResolver.openInputStream(uri) },
                { contentResolver.openAssetFileDescriptor(uri, "r")?.createInputStream() },
                { contentResolver.openFileDescriptor(uri, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it) } },
                { contentResolver.openTypedAssetFileDescriptor(uri, "*/*", null)?.createInputStream() }
            )
            for (opener in attempts) {
                val ok = runCatching {
                    val stream = opener() ?: return@runCatching false
                    stream.use { input ->
                        tmpFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    tmpFile.exists() && tmpFile.length() > 0L
                }.onFailure { if (firstError == null) firstError = it }.getOrDefault(false)
                if (ok) {
                    copied = true
                    break
                } else {
                    runCatching { tmpFile.delete() }
                }
            }

            if (copied) {
                // 3. Dosya güvenle önbelleğe alındıktan SONRA isim ve MIME bilgisini oku
                var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Belge"
                runCatching {
                    contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (c.moveToFirst() && nIdx >= 0) {
                            c.getString(nIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                    }
                }
                val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: incoming.type
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9._\\-ğüşöçıİĞÜŞÖÇ ]"), "_").take(80)
                val finalFile = File(docsDir, "${seq}_$safeName")
                val target = if (runCatching { tmpFile.renameTo(finalFile) }.getOrDefault(false)) finalFile else tmpFile
                launchMain(target.absolutePath, displayName, mime)
                return
            }
        }

        val detail = firstError?.let { " (${it.javaClass.simpleName}: ${it.message?.take(60) ?: ""})" } ?: ""
        Toast.makeText(this, "Belge okunamadı$detail", Toast.LENGTH_LONG).show()
        launchMain(null, null, null)
    }

    private fun launchMain(localPath: String?, displayName: String?, mime: String?) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (localPath != null) {
                putExtra(EXTRA_DIRECT_LOCAL_PATH, localPath)
                putExtra(EXTRA_DIRECT_DISPLAY_NAME, displayName ?: File(localPath).name)
                if (mime != null) putExtra(EXTRA_DIRECT_MIME, mime)
            }
        }
        startActivity(mainIntent)
    }
}
