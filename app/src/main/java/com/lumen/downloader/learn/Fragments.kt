package com.lumen.downloader.learn

import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/**
 * Baja solo el trozo de un video de YouTube que hace falta para un clip.
 *
 * Los videos de YouTube vienen en fragmentos (MP4 fragmentado) con un índice ("sidx") que dice
 * dónde empieza cada fragmento y cuánto dura. FFmpeg no lo usa y lee el video desde el principio
 * hasta llegar a la frase; además YouTube frena las descargas abiertas, así que un clip del minuto
 * 30 tardaría muchísimo. Aquí se lee el índice, se piden solo los fragmentos de la frase y se
 * guardan junto con la cabecera: queda un MP4 pequeño y válido que FFmpeg recorta al instante.
 */
internal object Fragments {
    private const val TAG = "LumenFragments"

    /** La cabecera y el índice caben de sobra aquí. */
    private const val HEAD_BYTES = 128 * 1024

    internal class Segment(val startMs: Long, val endMs: Long, val from: Long, val to: Long)

    /** true si dejó en [out] los fragmentos que cubren [startMs]..[endMs]; false si no se pudo. */
    fun fetch(url: String, headers: Map<String, String>, startMs: Long, endMs: Long, out: File): Boolean = try {
        val head = get(url, headers, 0, HEAD_BYTES - 1L)
        val index = parse(head)
        if (index == null) {
            false
        } else {
            val (initEnd, segments) = index
            val chosen = segments.filter { it.endMs > startMs && it.startMs < endMs }
            if (chosen.isEmpty()) {
                false
            } else {
                out.outputStream().use { o ->
                    o.write(head, 0, initEnd)
                    o.write(get(url, headers, chosen.first().from, chosen.last().to))
                }
                true
            }
        }
    } catch (e: IOException) {
        Log.w(TAG, "fragments failed", e)
        false
    } catch (e: RuntimeException) {
        Log.w(TAG, "unexpected fragment index", e)
        false
    }

    private fun get(url: String, headers: Map<String, String>, from: Long, to: Long): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            // Rango con final: YouTube lo entrega rápido (los rangos abiertos los frena)
            setRequestProperty("Range", "bytes=$from-$to")
        }
        try {
            if (connection.responseCode != 206 && connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    /** Fin de la cabecera (ftyp + moov) y los fragmentos según el índice; null si no es MP4 fragmentado. */
    internal fun parse(data: ByteArray): Pair<Int, List<Segment>>? {
        val buf = ByteBuffer.wrap(data)
        var pos = 0
        var initEnd = -1
        while (pos + 8 <= data.size) {
            var size = buf.getInt(pos).toLong() and 0xFFFFFFFFL
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) {
                size = buf.getLong(pos + 8)
                header = 16
            }
            if (size < header) return null
            when (type) {
                "moov" -> initEnd = (pos + size).toInt()
                "sidx" -> {
                    if (initEnd < 0 || pos + size > data.size) return null
                    return initEnd to sidx(buf, pos + header, pos + size)
                }
            }
            pos += size.toInt()
            if (type == "moof" || type == "mdat") return null // sin índice antes de los fragmentos
        }
        return null
    }

    private fun sidx(buf: ByteBuffer, body: Int, boxEnd: Long): List<Segment> {
        val version = buf.get(body).toInt()
        val timescale = buf.getInt(body + 8).toLong() and 0xFFFFFFFFL
        var p: Int
        var time: Long
        var offset: Long
        if (version == 0) {
            time = buf.getInt(body + 12).toLong() and 0xFFFFFFFFL
            offset = buf.getInt(body + 16).toLong() and 0xFFFFFFFFL
            p = body + 20
        } else {
            time = buf.getLong(body + 12)
            offset = buf.getLong(body + 20)
            p = body + 28
        }
        val count = buf.getShort(p + 2).toInt() and 0xFFFF
        p += 4
        // Los desplazamientos cuentan desde el final de la caja sidx
        var from = boxEnd + offset
        return List(count) {
            val refSize = (buf.getInt(p).toLong() and 0x7FFFFFFFL)
            val duration = buf.getInt(p + 4).toLong() and 0xFFFFFFFFL
            p += 12
            val segment = Segment(
                startMs = time * 1000 / timescale,
                endMs = (time + duration) * 1000 / timescale,
                from = from,
                to = from + refSize - 1,
            )
            time += duration
            from += refSize
            segment
        }
    }
}
