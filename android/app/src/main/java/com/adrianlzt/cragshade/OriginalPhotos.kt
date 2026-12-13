package com.adrianlzt.cragshade

import android.content.ContentResolver
import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import java.io.File

/**
 * Copia una foto a la caché de la app con su ubicación original.
 *
 * Desde Android 10, al abrir una foto de MediaStore el sistema borra el GPS del EXIF salvo que la app tenga
 * ACCESS_MEDIA_LOCATION y pida el original con MediaStore.setRequireOriginal. Es lo que le pasa al navegador:
 * por eso la web no ve la ubicación y esta app sí.
 */
object OriginalPhotos {
    private const val TAG = "CragShade"

    data class Copy(val file: File, val hasLocation: Boolean)

    fun dir(context: Context): File = File(context.cacheDir, "photos").apply { mkdirs() }

    /** Borra las copias anteriores (solo hace falta la última). */
    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }

    fun copy(context: Context, uri: Uri, name: String): Copy? {
        val resolver = context.contentResolver
        val dest = File(dir(context), name)
        var best: Copy? = null
        for (candidate in candidates(context, uri)) {
            val ok = try {
                resolver.openInputStream(candidate)?.use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                } != null
            } catch (e: Exception) {
                // Sin permiso de ubicación setRequireOriginal lanza UnsupportedOperationException/SecurityException.
                Log.w(TAG, "No se pudo leer $candidate: $e")
                false
            }
            if (!ok) continue
            val copy = Copy(dest, hasLocation(dest))
            if (copy.hasLocation) return copy
            if (best == null) {
                val keep = File(dir(context), "fallback-$name")
                dest.copyTo(keep, overwrite = true)
                best = Copy(keep, false)
            }
        }
        best?.let { b ->
            b.file.copyTo(dest, overwrite = true)
            b.file.delete()
            return Copy(dest, false)
        }
        return null
    }

    /** URIs a probar, de la que más probablemente trae la ubicación a la que menos. */
    private fun candidates(context: Context, uri: Uri): List<Uri> {
        val out = mutableListOf<Uri>()
        mediaStoreUri(context, uri)?.let { out += originalOf(it) }
        out += uri
        return out.distinct()
    }

    private fun originalOf(uri: Uri): List<Uri> =
        listOfNotNull(runCatching { MediaStore.setRequireOriginal(uri) }.getOrNull(), uri)

    /** La URI de MediaStore que hay detrás (selector de documentos, Google Fotos…), si se puede saber. */
    private fun mediaStoreUri(context: Context, uri: Uri): Uri? {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        if (uri.authority == MediaStore.AUTHORITY) return uri
        runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()?.let { return it }
        // Google Fotos comparte content://com.google.android.apps.photos.contentprovider/…/content%3A%2F%2Fmedia%2F…
        val decoded = Uri.decode(uri.toString())
        val i = decoded.indexOf("content://media/")
        if (i > 0) {
            val inner = decoded.substring(i).split("/").take(6).joinToString("/")
            return Uri.parse(inner).takeIf { it.lastPathSegment?.all(Char::isDigit) == true }
        }
        return null
    }

    /** Resumen legible de la ubicación que trae el fichero (y los valores EXIF en bruto), para comprobarla. */
    fun describe(file: File): String = try {
        val exif = ExifInterface(file.absolutePath)
        val ll = FloatArray(2)
        val raw = "EXIF " + exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE) + " " +
            exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF) + ", " +
            exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE) + " " + exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF) +
            (if (hasXmpLocation(file)) "; con GPS en XMP" else "")
        if (exif.getLatLong(ll)) String.format(java.util.Locale.ROOT, "%.5f, %.5f [%s]", ll[0], ll[1], raw) else raw
    } catch (e: Exception) {
        "no se pudo leer: $e"
    }

    fun hasLocation(file: File): Boolean = try {
        val exif = ExifInterface(file.absolutePath)
        exif.getLatLong(FloatArray(2)) || hasXmpLocation(file)
    } catch (e: Exception) {
        false
    }

    /** Algunas apps de panorámicas guardan exif:GPSLatitude solo en el XMP (la web también lo lee). */
    private fun hasXmpLocation(file: File): Boolean {
        val head = file.inputStream().use { s -> ByteArray(256 * 1024).let { b -> String(b, 0, maxOf(0, s.read(b)), Charsets.ISO_8859_1) } }
        return head.contains("GPSLatitude") && head.contains("ns.adobe.com/xap")
    }
}
