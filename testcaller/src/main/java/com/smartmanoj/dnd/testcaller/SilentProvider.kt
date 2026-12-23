package com.smartmanoj.dnd.testcaller

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Gives Android one audio file that has no sound. The test command ringtone_silent sets it as
 * the ringtone. It is read-only, and it goes away when the test tool is removed.
 */
class SilentProvider : ContentProvider() {

    override fun onCreate() = true

    override fun getType(uri: Uri) = "audio/x-wav"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("read-only")
        return ParcelFileDescriptor.open(file(context!!), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor {
        val columns = projection ?: arrayOf(
            OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, MediaStore.MediaColumns.TITLE
        )
        val row = columns.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> "silent.wav"
                OpenableColumns.SIZE -> file(context!!).length()
                MediaStore.MediaColumns.TITLE -> "Silent (test)"
                else -> null
            }
        }
        return MatrixCursor(columns).apply { addRow(row) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0

    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0

    companion object {
        val URI: Uri = Uri.parse("content://com.smartmanoj.dnd.testcaller.silent/silent.wav")

        // An unusual sample rate, so that a test can see in "dumpsys audio" that this file plays.
        const val SAMPLE_RATE = 22050
        private const val DATA_BYTES = SAMPLE_RATE * 2 // 1 second, mono, 16 bits

        /** One second of silence as a WAV file. */
        fun file(ctx: Context): File {
            val f = File(ctx.filesDir, "silent.wav")
            if (f.length() != (44 + DATA_BYTES).toLong()) {
                val b = ByteBuffer.allocate(44 + DATA_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                b.put("RIFF".toByteArray()).putInt(36 + DATA_BYTES).put("WAVE".toByteArray())
                b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                b.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
                b.put("data".toByteArray()).putInt(DATA_BYTES)
                f.writeBytes(b.array())
            }
            return f
        }
    }
}
