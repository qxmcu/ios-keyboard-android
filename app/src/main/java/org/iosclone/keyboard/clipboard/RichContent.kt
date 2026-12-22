package org.iosclone.keyboard.clipboard

import android.content.ClipDescription
import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import java.io.File

/** Sending pictures (clipboard photos) into apps that take them from keyboards. */
object RichContent {
    /** The app's field takes [mime] (or any image) from keyboards. */
    fun accepts(editorInfo: EditorInfo?, mime: String): Boolean {
        val types = editorInfo?.let { EditorInfoCompat.getContentMimeTypes(it) } ?: return false
        return types.any { t -> t == mime || t == "image/*" || t == "*/*" || ClipDescription.compareMimeTypes(mime, t) }
    }

    fun uriFor(context: Context, file: File) = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** Sends [file] to the app as content. False when the app doesn't take it. */
    fun commitImage(context: Context, ic: InputConnection?, editorInfo: EditorInfo?, file: File, mime: String, label: String): Boolean {
        if (ic == null || editorInfo == null || !file.isFile || !accepts(editorInfo, mime)) return false
        return try {
            val info = InputContentInfoCompat(uriFor(context, file), ClipDescription(label, arrayOf(mime)), null)
            InputConnectionCompat.commitContent(ic, editorInfo, info, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        } catch (_: Exception) { false }
    }
}
