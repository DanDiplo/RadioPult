package de.radiopult.app

import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Disposable files for downloaded logos. The system may delete them at any time. */
internal object LogoFiles {
    fun fresh(file: File, maxAge: Long) = file.isFile && System.currentTimeMillis() - file.lastModified() in 0..maxAge

    fun read(file: File, maxAge: Long): Bitmap? {
        if (!fresh(file, maxAge)) return null
        return try {
            file.inputStream().use { it.readBounded(1024 * 1024) }?.let { ArtworkStore.decode(it, 256) }
        } catch (_: IOException) {
            null
        }
    }

    fun write(file: File, image: Bitmap) = write(file, keep = 300) { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

    fun write(file: File, keep: Int, content: (OutputStream) -> Boolean) {
        val dir = file.parentFile ?: return
        val temp = File(dir, "${file.name}.tmp")
        try {
            dir.mkdirs()
            if (temp.outputStream().use(content)) temp.renameTo(file)
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.delete() }
        } catch (_: IOException) {
            // The directory may be evicted or full. Still display the result.
        } finally {
            temp.delete()
        }
    }
}
