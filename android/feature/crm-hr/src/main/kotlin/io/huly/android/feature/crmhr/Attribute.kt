// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.patch
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeParseException

private val metadata =
    setOf(
        "space",
        "modifiedOn",
        "createdOn",
        "modifiedBy",
        "createdBy",
        "attachedTo",
        "attachedToClass",
        "collection",
        "rank",
        "members",
        "owners",
        "roles",
        "permissions",
        "private",
        "archived",
    )
private val scalar = setOf("TypeString", "TypeNumber", "TypeBoolean", "TypeDate", "TypeTimestamp")
private const val MAX_FIELD_SIZE = 65536

internal data class Attribute(
    val key: String,
    val label: String,
    val owner: String,
    val mixin: String?,
    val type: String,
    val required: Boolean,
    val editable: Boolean,
    val value: String,
    val restrictions: String,
) {
    val identity get() = mixin.orEmpty() + "/" + key

    fun update(
        record: Record,
        input: String,
    ): Change {
        require(editable && input.length <= MAX_FIELD_SIZE)
        val document = JSONObject(record.json)
        require(mixin == null || document.optJSONObject(mixin) != null)
        require(current(document, mixin, key, type) == value)
        val payload =
            if (input.isBlank() && !required && type != "TypeString") {
                JSONObject().put("\$unset", JSONObject().put(key, true))
            } else {
                JSONObject().put(key, normalize(input))
            }
        return record.patch(payload).copy(mixin = mixin)
    }

    private fun normalize(input: String): Any {
        require(!required || input.isNotBlank())
        return when (type) {
            "TypeString" -> input
            "TypeNumber" -> number(input, JSONObject(restrictions))
            "TypeBoolean" -> requireNotNull(input.toBooleanStrictOrNull())
            "TypeDate", "TypeTimestamp" -> timestamp(input)
            else -> throw IllegalArgumentException("Unsupported field")
        }
    }
}

private fun number(
    input: String,
    spec: JSONObject,
): Number {
    val decimal = requireNotNull(input.trim().toBigDecimalOrNull()).stripTrailingZeros()
    require(decimal.toDouble().isFinite() && (decimal.signum() == 0 || decimal.toDouble() != 0.0))
    if (!spec.isNull("min")) require(decimal >= spec.getStringOrNumber("min"))
    if (!spec.isNull("max")) require(decimal <= spec.getStringOrNumber("max"))
    if (!spec.isNull("digits")) require(decimal.scale() <= spec.getInt("digits"))
    return decimal
}

private fun JSONObject.getStringOrNumber(key: String) = get(key).toString().toBigDecimal()

private fun timestamp(input: String): Long =
    try {
        Instant.parse(input.trim()).toEpochMilli()
    } catch (cause: DateTimeParseException) {
        throw IllegalArgumentException("Enter an ISO date and time", cause)
    } catch (cause: ArithmeticException) {
        throw IllegalArgumentException("Date out of range", cause)
    }

private fun current(
    document: JSONObject,
    mixin: String?,
    key: String,
    type: String,
): String {
    val data = if (mixin == null) document else document.optJSONObject(mixin)
    val value = data?.opt(key)
    return when {
        value == null || value == JSONObject.NULL -> ""
        value is Number && type in setOf("TypeDate", "TypeTimestamp") -> Instant.ofEpochMilli(value.toLong()).toString()
        else -> value.toString()
    }
}

private fun JSONObject.descriptor(document: JSONObject): Attribute? {
    val key = getString("name")
    val mixin = opt("mixin") as? String
    val supported = !key.startsWith("_") && !key.startsWith("$") && !key.contains('.')
    val installed = mixin == null || document.optJSONObject(mixin) != null
    if (optBoolean("hidden") || !supported || !installed) return null
    val spec = optJSONObject("type") ?: JSONObject()
    val type = spec.optString("_class").removePrefix("core:class:")
    val editable = type in scalar && !optBoolean("readonly") && !optBoolean("automationOnly") && key !in metadata
    val label = (opt("label") as? String)?.substringAfterLast(':')?.takeIf(String::isNotBlank) ?: key
    return Attribute(
        key,
        displayLabel(label),
        getString("owner"),
        mixin,
        type,
        optBoolean("required"),
        editable,
        current(document, mixin, key, type),
        spec.toString(),
    )
}

internal fun displayLabel(input: String): String =
    input.replace('_', ' ').replace(Regex("([a-z])([A-Z])"), "$1 $2").replaceFirstChar { it.uppercase() }

internal fun attributes(
    item: Record,
    raw: String,
): PersistentList<Attribute> {
    val definitions = JSONArray(raw)
    val document = JSONObject(item.json)
    return (0 until definitions.length())
        .mapNotNull { definitions.getJSONObject(it).descriptor(document) }
        .distinctBy { it.identity }
        .sortedWith(compareBy<Attribute> { it.mixin.orEmpty() }.thenBy { it.label })
        .toPersistentList()
}
