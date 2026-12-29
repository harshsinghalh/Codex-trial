// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class BlockedEdit(
    val id: String,
    val title: String,
    val change: String,
)

@Immutable
data class SyncConflict(
    val transaction: String,
    val edits: PersistentList<BlockedEdit>,
)

private fun JSONObject.blockedEdit(): BlockedEdit {
    val action =
        when (required("_class")) {
            "core:class:TxCreateDoc" -> "Create"
            "core:class:TxUpdateDoc" -> "Update"
            "core:class:TxMixin" -> "Change ${required("mixin")} on"
            "core:class:TxRemoveDoc" -> "Delete"
            else -> throw IllegalArgumentException("Unexpected queued operation")
        }
    val kind = required("objectClass").substringAfterLast(':')
    val values = optJSONObject("operations") ?: optJSONObject("attributes")
    val details =
        values
            ?.keys()
            ?.asSequence()
            ?.joinToString("\n") { field -> "$field = ${values.get(field)}" }
            .orEmpty()
    return BlockedEdit(required("objectId"), "$action $kind", details)
}

fun syncConflict(raw: String): SyncConflict {
    val tx = JSONObject(raw)
    val edits = if (tx.required("_class") == "core:class:TxApplyIf") tx.getJSONArray("txes") else JSONArray().put(tx)
    require(edits.length() > 0)
    return SyncConflict(
        tx.required("_id"),
        (0 until edits.length()).map { edits.getJSONObject(it).blockedEdit() }.toPersistentList(),
    )
}
