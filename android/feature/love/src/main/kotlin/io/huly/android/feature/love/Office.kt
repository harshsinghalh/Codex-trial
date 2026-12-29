// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

internal const val ROOM = "love:class:Room"
internal const val FLOOR = "love:class:Floor"
internal const val OFFICE = "love:class:Office"
internal const val PERSON = "contact:class:Person"
internal const val PARTICIPANT = "love:class:ParticipantInfo"
internal const val SOCIAL = "contact:class:SocialIdentity"

// The model identifies the shared AI participant by this social key. It is never a service origin.
internal const val BOT_KEY = "email:huly.ai.bot@hc.engineering"

@Immutable
internal data class Visitor(
    val person: String,
    val name: String,
)

@Immutable
internal data class SpaceRoom(
    val source: Record,
    val floor: String,
    val mode: String,
    val access: String,
    val people: PersistentList<Visitor>?,
)

private fun Record.participant(): Visitor {
    val raw = attr("name")
    val formatted = if (',' in raw) raw.substringAfter(',') + " " + raw.substringBefore(',') else raw
    return Visitor(attr("person"), formatted.trim().ifBlank { "Participant" })
}

private fun Record.details(
    floor: String,
    visitors: List<Record>?,
): SpaceRoom {
    val data = JSONObject(json)
    val mode =
        when (data.optInt("type", -1)) {
            0 -> "Video"
            1 -> "Audio"
            2 -> "Reception"
            else -> "Room"
        }
    val access =
        when (data.optInt("access", -1)) {
            0 -> "Open"
            1 -> "Knock to enter"
            2 -> "Do not disturb"
            else -> "Access unknown"
        }
    return SpaceRoom(
        this,
        floor,
        mode,
        access,
        visitors
            ?.map {
                it.participant()
            }?.sortedBy { it.name }
            ?.toPersistentList(),
    )
}

internal fun office(
    floors: List<Record>,
    rooms: List<Record>,
    participants: List<Record>?,
    bot: String?,
): PersistentList<SpaceRoom> {
    val levels = floors.filter { it.type == FLOOR }.associate { it.id to it.title }
    val occupants =
        participants
            ?.asSequence()
            ?.filter { it.type == PARTICIPANT && it.attr("person").isNotBlank() }
            ?.sortedByDescending { JSONObject(it.json).optLong("modifiedOn") }
            ?.distinctBy { if (it.attr("person") == bot) "bot." + it.id else "person." + it.attr("person") }
            ?.groupBy { it.attr("room") }
    return rooms
        .filter { it.type == ROOM || it.type == OFFICE }
        .distinctBy { it.id }
        .map { room ->
            val floor = levels[room.attr("floor")] ?: "Other rooms"
            room.details(floor, occupants?.getOrDefault(room.id, emptyList()))
        }.sortedWith(compareBy<SpaceRoom> { it.floor }.thenBy { it.source.title })
        .toPersistentList()
}
