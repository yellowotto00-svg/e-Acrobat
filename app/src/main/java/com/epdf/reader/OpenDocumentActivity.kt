package com.epdf.reader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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

    private fun handleIncoming(incoming: Intent?) {
        if (incoming == null) return
        @Suppress("DEPRECATION")
        val extraStream = if (Build.VERSION.SDK_INT >= 33) {
            incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            incoming.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val uri: Uri? = incoming.data
            ?: incoming.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: extraStream

        if (uri == null) {
            launchMain(null, null, null)
            return
        }

        val seq = System.nanoTime()
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Belge"
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: incoming.type

        runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && nIdx >= 0) {
                    c.getString(nIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
            }
        }

        if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
            val f = File(uri.path!!)
            if (f.exists() && f.canRead()) {
                launchMain(f.absolutePath, displayName, mime)
                return
            }
        }

        val docsDir = File(cacheDir, "docs").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._\\-ğüşöçıİĞÜŞÖÇ ]"), "_").take(80)
        val outFile = File(docsDir, "${seq}_$safeName")

        val copied = runCatching {
            val stream = runCatching { contentResolver.openInputStream(uri) }.getOrNull()
                ?: runCatching { contentResolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()
                ?: runCatching { contentResolver.openFileDescriptor(uri, "r")?.let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it) } }.getOrNull()
            if (stream != null) {
                stream.use { input -> outFile.outputStream().use { output -> input.copyTo(output) } }
                outFile.exists() && outFile.length() > 0L
            } else {
                false
            }
        }.getOrDefault(false)

        if (copied) {
            launchMain(outFile.absolutePath, displayName, mime)
        } else {
            runCatching { outFile.delete() }
            Toast.makeText(this, "Belge okunamadı", Toast.LENGTH_SHORT).show()
            launchMain(null, null, null)
        }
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
