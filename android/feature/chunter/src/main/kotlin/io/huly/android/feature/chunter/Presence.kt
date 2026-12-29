// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.LiveSignals
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.TypingSignal
import io.huly.android.core.enginebridge.signals

internal fun LiveSignals.subtitle(): String =
    when {
        typing == 1 -> "Someone is typing…"
        typing > 1 -> "$typing people are typing…"
        viewers == 1 -> "1 other person here"
        viewers > 1 -> "$viewers others here"
        else -> ""
    }

@Composable
internal fun Presence(
    client: Collaboration,
    room: Record,
    typing: TypingSignal,
) {
    val flow = remember(client, room.id, typing) { client.signals(room, typing) }
    val signals by flow.collectAsStateWithLifecycle(LiveSignals())
    val label = signals.subtitle()
    if (label.isNotEmpty())Text(label, style = MaterialTheme.typography.labelMedium)
}
