package org.iosclone.keyboard.clipboard

data class ClipboardEntry(
    val id: Long = 0,
    /** The copied text ("" for a photo: the column can't be empty). */
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isPinned: Boolean = false,
    /** "text" or "image". */
    val kind: String = "text",
    /** A photo's file in filesDir/clips. */
    val imagePath: String? = null,
    val mime: String? = null,
    /** A name the user gave the clip. */
    val label: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    /** Pinned clips: higher comes first (Move to Top). */
    val sortOrder: Int = 0,
) {
    val isImage: Boolean get() = kind == "image"
}
