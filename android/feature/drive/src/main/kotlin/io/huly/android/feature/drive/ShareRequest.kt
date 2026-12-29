// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import android.content.Intent
import android.net.Uri
import android.os.BadParcelableException
import androidx.core.content.IntentCompat
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

internal const val MAX_STREAMS = 32
private const val MAX_TEXT = 64000

data class ShareRequest(
    val text: String,
    val streams: PersistentList<String>,
)

fun Intent.isShare() = action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE

fun sharedContent(intent: Intent): ShareRequest? =
    try {
        if (intent.isShare()) intent.readShare() else null
    } catch (_: BadParcelableException) {
        null
    } catch (_: ClassCastException) {
        null
    }

private fun Intent.streams(): Set<Uri> {
    val streams = linkedSetOf<Uri>()
    if (action == Intent.ACTION_SEND_MULTIPLE) {
        IntentCompat.getParcelableArrayListExtra(this, Intent.EXTRA_STREAM, Uri::class.java)?.let { streams.addAll(it) }
    } else {
        IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)?.let { streams.add(it) }
    }
    val clips = clipData
    if (clips != null) {
        for (i in 0 until minOf(clips.itemCount, MAX_STREAMS + 1)) {
            clips.getItemAt(i).uri?.let { streams.add(it) }
        }
    }
    return streams
}

private fun Intent.readShare(): ShareRequest? {
    val streams = streams()
    val clips = clipData
    val text = getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
    val validCount = streams.size <= MAX_STREAMS && (clips?.itemCount ?: 0) <= MAX_STREAMS
    val validText = text.length <= MAX_TEXT && (text.isNotBlank() || streams.isNotEmpty())
    val validUris = streams.all { it.scheme == "content" && !it.authority.isNullOrBlank() }
    val complete = !hasExtra(Intent.EXTRA_STREAM) || streams.isNotEmpty()
    val contentAllowed = validText && validUris
    return if (validCount && contentAllowed && complete) {
        ShareRequest(text, streams.map { it.toString() }.toPersistentList())
    } else {
        null
    }
}
