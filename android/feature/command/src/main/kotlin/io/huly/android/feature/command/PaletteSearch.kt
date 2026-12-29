// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow

/** A workspace-scoped operation with stable identity. Results live in Compose state. */
@Stable
internal fun interface Search {
    suspend operator fun invoke(text: String): PersistentList<Record>
}

private const val DEBOUNCE = 240L

internal fun mergeHits(
    local: List<Record>,
    remote: List<Record>,
): PersistentList<Record> = (local + remote).distinctBy { it.id }.toPersistentList()

@Immutable
internal data class SourcePage(
    val hits: PersistentList<Record> = persistentListOf(),
    val pending: Boolean = false,
    val failed: Boolean = false,
)

@Immutable
internal data class SearchResults(
    val local: SourcePage,
    val remote: SourcePage,
    val offline: Boolean,
) {
    val hits = mergeHits(local.hits, remote.hits)

    private fun failureMessage(): Int =
        when {
            remote.failed && local.failed -> R.string.palette_failed
            remote.failed -> R.string.palette_server_failed
            offline -> R.string.palette_local_failed
            else -> R.string.palette_server_only
        }

    fun message(hasActions: Boolean): Int? =
        when {
            local.failed || remote.failed -> failureMessage()
            local.pending && remote.pending -> R.string.palette_both_pending
            local.pending -> R.string.palette_local_pending
            remote.pending -> R.string.palette_server_pending
            hits.isEmpty() && !hasActions -> if (offline) R.string.palette_empty_local else R.string.palette_empty
            offline -> R.string.palette_offline
            else -> null
        }
}

/** Both sources can finish in either order. Each query owns separate state. */
@Composable
internal fun searchResults(
    query: String,
    offline: Boolean,
    local: Search,
    remote: Search,
): SearchResults {
    val active = query.isNotEmpty()
    var device by remember(query) { mutableStateOf(SourcePage(pending = active)) }
    var server by remember(query, offline) { mutableStateOf(SourcePage(pending = active && !offline)) }
    LaunchedEffect(query) {
        if (active) {
            flow { emit(local(query)) }
                .catch { device = SourcePage(failed = true) }
                .collect { device = SourcePage(hits = it) }
        }
    }
    LaunchedEffect(query, offline) {
        if (active && !offline) {
            delay(DEBOUNCE)
            flow { emit(remote(query)) }
                .catch { server = SourcePage(failed = true) }
                .collect { server = SourcePage(hits = it) }
        }
    }
    return remember(device, server, offline) { SearchResults(device, server, offline) }
}
