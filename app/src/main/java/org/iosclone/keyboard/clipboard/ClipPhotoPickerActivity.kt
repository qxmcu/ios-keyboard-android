package org.iosclone.keyboard.clipboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Adds a photo to the clipboard history by hand (the photo button on the clipboard page).
 * Uses the system photo picker, which needs no storage permission, then closes.
 */
class ClipPhotoPickerActivity : ComponentActivity() {
    private val pick = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) { finish(); return@registerForActivityResult }
        val app = applicationContext
        Thread {
            val saved = try { ClipboardManagerHelper(app).saveImage(uri, contentResolver.getType(uri)) } catch (_: Exception) { false }
            runOnUiThread {
                if (saved) ClipboardManagerHelper.onPhotoPicked?.invoke()
                finish()
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            try {
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            } catch (_: Exception) { finish() }
        }
    }
}
