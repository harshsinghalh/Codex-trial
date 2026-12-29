// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import io.huly.android.core.enginebridge.Record
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class OfficeReferenceTest {
    private val reference =
        requireNotNull(javaClass.getResourceAsStream("/love.json")).bufferedReader().use { JSONObject(it.readText()) }

    private fun values(name: String): List<JSONObject> {
        val rows = reference.getJSONArray(name)
        return (0 until rows.length()).map(rows::getJSONObject)
    }

    private fun room(
        id: String,
        type: Int,
        access: Int,
    ) = Record(id, ROOM, id, JSONObject().put("type", type).put("access", access).toString())

    @Test fun everyCombinationOfRoomAndAccessEnumsUsesTheCorrespondingLabel() {
        val labels = mapOf("Open" to "Open", "Knock" to "Knock to enter", "DND" to "Do not disturb")
        var count = 0
        for (mode in values("rooms")) {
            for (access in values("access")) {
                val item = room("room", mode.getInt("id"), access.getInt("id"))
                val result = office(emptyList(), listOf(item), null, null).single()
                assertEquals(mode.getString("name"), result.mode)
                assertEquals(labels.getValue(access.getString("name")), result.access)
                count++
            }
        }
        assertEquals(9, count)
    }

    @Test fun rosterMatchesHulyWithAPersonMovingAndTheSharedBotInTwoRooms() {
        val rooms = listOf(room("blue", 0, 0), room("yellow", 1, 1))
        val events = values("participants")
        val participants =
            events.map { row -> Record(row.getString("_id"), PARTICIPANT, "", row.toString()) }
        val visible: JSONArray = reference.getJSONArray("visible")
        val expected = (0 until visible.length()).map(visible::getString)
        val roster = office(emptyList(), rooms, participants, "assistant")
        for (room in roster) {
            val members = events.filter { it.getString("room") == room.source.id && it.getString("_id") in expected }
            assertEquals(members.map { it.getString("person") }.sorted(), room.people?.map { it.person }?.sorted())
        }
    }
}
