package com.lumen.downloader.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.lumen.downloader.library.MediaEntry

private fun MediaEntry.mimeOrDefault() = mime ?: if (isAudio) "audio/*" else "video/*"

fun openWithOtherApp(context: Context, entry: MediaEntry) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(entry.uri), entry.mimeOrDefault())
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "No hay una app para abrir este archivo", Toast.LENGTH_SHORT).show()
    }
}

fun shareMedia(context: Context, entry: MediaEntry) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType(entry.mimeOrDefault())
        .putExtra(Intent.EXTRA_STREAM, Uri.parse(entry.uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Comparte el enlace (no el archivo), por ejemplo antes de descargarlo. */
fun shareLink(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    context.startActivity(Intent.createChooser(intent, "Compartir enlace").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Abre el enlace en la app oficial (YouTube, TikTok…) o en el navegador. */
fun openInOfficialApp(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(context, "No hay una app para abrir este enlace", Toast.LENGTH_SHORT).show()
    }
}
