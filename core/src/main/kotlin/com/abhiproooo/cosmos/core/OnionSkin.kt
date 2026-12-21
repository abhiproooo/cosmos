package com.abhiproooo.cosmos.core

/**
 * Viewport onion-skin settings: ghosts of the neighbouring drawing keys are
 * drawn behind the current drawing so motion between frames is easy to read.
 *
 * These are view preferences, not document data: they are never saved with
 * the artwork and never enter the undo stack.
 *
 * [before] and [after] count *drawing keys*, not frames: with 1/1 the previous
 * and next key are ghosted. [opacity] is the alpha of the nearest ghost; a
 * ghost two keys away is drawn at half of it, three keys at a third, and so on.
 */
data class OnionSkinSettings(
    val enabled: Boolean = false,
    val before: Int = 1,
    val after: Int = 1,
    val opacity: Float = 0.3f,
    val beforeColorArgb: Int = 0xFFE4574C.toInt(),
    val afterColorArgb: Int = 0xFF57C46A.toInt(),
) {
    companion object {
        /** Upper bound for [before] and [after]. */
        const val MAX_KEYS = 8
    }
}

/** One ghost drawing key and its signed key offset from the shown drawing. */
data class OnionSkinKey(val key: DrawingKey, val offset: Int)

/**
 * Drawing keys to ghost around the key shown at [frame] on this layer.
 *
 * Offsets are negative for keys before the shown one and positive for keys
 * after it. The shown key itself is never included, and the result is ordered
 * furthest first so nearer ghosts draw on top.
 */
fun Layer.onionSkins(
    frame: Int,
    before: Int = 1,
    after: Int = 1,
): List<OnionSkinKey> {
    if (drawings.isEmpty()) return emptyList()
    val sorted = drawings.sortedBy { it.frame }
    val shown = shownKey(frame) ?: return emptyList()
    val index = sorted.indexOfFirst { it.frame == shown.frame }
    if (index < 0) return emptyList()
    val out = ArrayList<OnionSkinKey>()
    for (k in before.coerceIn(0, OnionSkinSettings.MAX_KEYS) downTo 1) {
        val j = index - k
        if (j >= 0) out.add(OnionSkinKey(sorted[j], -k))
    }
    for (k in after.coerceIn(0, OnionSkinSettings.MAX_KEYS) downTo 1) {
        val j = index + k
        if (j < sorted.size) out.add(OnionSkinKey(sorted[j], k))
    }
    return out
}
