// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import org.json.JSONObject

internal const val PERSON = "contact:class:Person"
internal const val ORGANIZATION = "contact:class:Organization"
internal const val EMPLOYEE = "contact:mixin:Employee"
internal const val MEMBER = "contact:class:Member"
internal const val CHANNEL = "contact:class:Channel"
internal const val DIRECT = "chunter:class:DirectMessage"
private const val EMAIL = "contact:channelProvider:Email"
private const val PHONE = "contact:channelProvider:Phone"
private val phone = Regex("""\+?[0-9][0-9 ()\.\-]*|\([0-9]+\)[0-9 ()\.\-]+""")
private val address = Regex("""[a-zA-Z0-9_+.'-]+@[a-zA-Z0-9-]+(\.[a-zA-Z0-9-]+)+""")
private const val MAX_ADDRESS = 254
private const val MAX_NUMBER = 40
private const val MIN_DIGITS = 3

@Immutable
internal data class ContactAction(
    val dial: Boolean,
    val value: String,
) {
    fun intent(): Intent =
        if (dial) {
            Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", value.filter { it.isDigit() || it == '+' }, null))
        } else {
            Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", value, null))
        }
}

internal fun List<Record>.contactActions(id: String): PersistentList<ContactAction> =
    mapNotNull { row ->
        if (row.type != CHANNEL || row.attr("attachedTo") != id) return@mapNotNull null
        val value = row.attr("value").trim()
        when (row.attr("provider")) {
            PHONE ->
                value
                    .takeIf {
                        it.length <= MAX_NUMBER && phone.matches(it) && it.count(Char::isDigit) >= MIN_DIGITS
                    }?.let { ContactAction(true, it) }
            EMAIL -> value.takeIf { it.length <= MAX_ADDRESS && address.matches(it) }?.let { ContactAction(false, it) }
            else -> null
        }
    }.distinct().toPersistentList()

@Immutable
internal data class Employee(
    val active: Boolean,
    val position: String,
    val peer: String?,
)

internal fun Record.employee(account: String): Employee? {
    val props = JSONObject(json).optJSONObject(EMPLOYEE) ?: return null
    val active = props.opt("active") == true
    val position = props.opt("position") as? String
    val peer = attr("personUuid").takeIf { active && it.isNotBlank() && it != account }
    return Employee(active, position.orEmpty(), peer)
}

fun Record.displayName(): String {
    val name = title.trim()
    return if (type == PERSON && name.contains(',')) {
        (name.substringAfter(',').trim() + " " + name.substringBefore(',').trim()).trim().ifEmpty { id }
    } else {
        name
    }
}

internal fun Record.membershipRequest(limit: Int): Query {
    val key = if (type == ORGANIZATION) "attachedTo" else "contact"
    val filter = JSONObject().put(key, id).put("attachedToClass", ORGANIZATION)
    return Query(MEMBER, filter.toString(), """{"sort":{"_id":1},"limit":$limit}""")
}

internal fun linkedQuery(
    type: String,
    ids: List<String>,
): Query? {
    val valid = ids.filter(String::isNotBlank).distinct()
    if (valid.isEmpty()) return null
    val filter = JSONObject().put("_id", JSONObject().put("\$in", JSONArray(valid)))
    return Query(type, filter.toString(), """{"limit":${valid.size}}""")
}

internal fun Record.linkedContacts(rows: List<Record>): Query? {
    val organization = type == ORGANIZATION
    val source = if (organization) "attachedTo" else "contact"
    val target = if (organization) "contact" else "attachedTo"
    val ids =
        rows
            .asSequence()
            .filter { it.type == MEMBER && it.attr(source) == id && it.attr("attachedToClass") == ORGANIZATION }
            .map { it.attr(target) }
            .toList()
    return linkedQuery(if (organization) PERSON else ORGANIZATION, ids)
}
