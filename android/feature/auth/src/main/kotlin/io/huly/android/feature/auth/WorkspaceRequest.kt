// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update

/** Reference identity distinguishes separate visits to the same account. */
@Immutable
class WorkspaceRequest(
    val profile: Profile,
)

fun MutableStateFlow<Access>.beginAction(): Boolean {
    while (true) {
        val previous = value
        if (previous.busy) return false
        val next = previous.copy(busy = true, message = null, refresh = null)
        if (compareAndSet(previous, next)) return true
    }
}

fun Access.validSelection(
    owner: Profile,
    space: Space,
): Space? {
    if (busy || profile != owner) return null
    return spaces.firstOrNull { it.id == space.id && it.slug == space.slug }
}

suspend fun MutableStateFlow<Access>.refreshWorkspaces(
    request: WorkspaceRequest,
    failure: (Throwable) -> String,
    list: suspend () -> PersistentList<Space>,
) {
    flow { emit(list()) }
        .catch { error -> complete(request) { it.copy(message = failure(error)) } }
        .collect { spaces -> complete(request) { it.copy(spaces = spaces) } }
}

private fun MutableStateFlow<Access>.complete(
    request: WorkspaceRequest,
    apply: (Access) -> Access,
) {
    update {
        if (it.refresh === request && it.profile == request.profile) apply(it).copy(refresh = null) else it
    }
}
