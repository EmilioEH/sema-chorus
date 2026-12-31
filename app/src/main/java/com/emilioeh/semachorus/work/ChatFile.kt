package com.emilioeh.semachorus.work

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore

/** A chat as a file in the phone's Downloads. It goes nowhere else, unless you share it. */
object ChatFile {
    private const val KIND = "text/markdown"
    /** Where it went, and what Android really called it: it adds a number when the name is taken. */
    data class Saved(val uri: Uri, val name: String)

    /** Null when it didn't work, for example because the phone is full. Then nothing half-written is left behind. */
    fun save(context: Context, name: String, text: String): Saved? {
        val all = context.contentResolver
        val uri = runCatching { all.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, KIND)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS); put(MediaStore.Downloads.IS_PENDING, 1)
        }) }.getOrNull() ?: return null
        return runCatching {
            all.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
            all.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            Saved(uri, all.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name)
        }.getOrElse { runCatching { all.delete(uri, null, null) }; null }
    }

    /** You may have deleted it in the meantime. */
    fun there(context: Context, saved: Saved) = runCatching { context.contentResolver.openInputStream(saved.uri)?.use { it.read() >= 0 } }.getOrNull() == true

    fun share(context: Context, saved: Saved) = runCatching {
        val send = Intent(Intent.ACTION_SEND).setType(KIND).putExtra(Intent.EXTRA_STREAM, saved.uri).putExtra(Intent.EXTRA_SUBJECT, saved.name.removeSuffix(".md")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newUri(context.contentResolver, saved.name, saved.uri)
        context.startActivity(Intent.createChooser(send, saved.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.isSuccess
}
