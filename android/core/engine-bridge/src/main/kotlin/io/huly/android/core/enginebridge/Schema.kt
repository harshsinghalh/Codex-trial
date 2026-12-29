// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import org.json.JSONObject

fun Collaboration.modelChanged() {
    modelRevision.update { it + 1 }
}

fun Collaboration.schema(record: Record): Flow<String> =
    engine
        .filterNotNull()
        .combine(modelRevision) { db, _ ->
            val fields = JSONObject(record.json).keys().asSequence().toList()
            db.describe(record.type, fields)
        }.distinctUntilChanged()
        .flowOn(Dispatchers.IO)
