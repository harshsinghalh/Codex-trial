// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

@Stable
class Operations internal constructor(
    private val start: (suspend () -> Unit) -> Unit,
) {
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun run(
        problem: String,
        action: suspend () -> Unit,
    ) {
        if (!busy) {
            busy = true
            error = null
            start {
                try {
                    flow { emit(action()) }.catch { error = problem }.collect {}
                } finally {
                    busy = false
                }
            }
        }
    }

    fun dismiss() {
        error = null
    }

    fun failed(message: String) {
        error = message
    }
}

@Composable
fun rememberOperations(): Operations {
    val scope = rememberCoroutineScope()
    return remember(scope) { Operations { block -> scope.launch { block() } } }
}

@Composable
fun Operations.Feedback() {
    val message = error
    if (message != null) {
        TextButton(onClick = ::dismiss) { Text(message, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
fun <T> Operations.rows(
    key: String,
    message: String,
    source: () -> Flow<PersistentList<T>>,
): PersistentList<T> {
    var values by remember(this, key) { mutableStateOf(persistentListOf<T>()) }
    LaunchedEffect(this, key) { source().catch { failed(message) }.collect { values = it } }
    return values
}
