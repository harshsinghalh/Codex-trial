// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentSetOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ReadCursorTest {
    private val member = Membership("me", "me1", persistentSetOf("me1", "me2"), false)
    private val room = Record("room", CHANNEL, "Design", "{}")
    private val context =
        Record("ctx", CONTEXT, "", """{"user":"me","space":"mine","objectId":"room","lastViewedTimestamp":50}""")

    private fun alert(
        id: String,
        owner: String = "me",
    ) = Record(
        id,
        ACTIVITY,
        "",
        """{"space":"mine","user":"$owner","docNotifyContext":"ctx","createdOn":20,"isViewed":false}""",
    )

    private fun message(
        whenSent: Int,
        by: String,
        parent: String = "room",
    ) = Record("m$whenSent", CHAT, "", """{"createdOn":$whenSent,"createdBy":"$by","attachedTo":"$parent"}""")

    @Test fun earliestAlertAndAllAccountAliasesAffectReverseListJump() {
        val cursor = ReadCursor(room.id, context, member, alert("notice"))
        val messages =
            listOf(
                message(70, "other"),
                message(40, "other"),
                message(30, "me2"),
                message(25, "other", "different"),
                message(20, "other"),
            )
        assertEquals(1, cursor.firstUnread(messages))
        assertEquals(0, cursor.copy(firstAlert = null).firstUnread(messages))
        assertEquals(-1, cursor.firstUnread(listOf(message(71, "me1"))))
        assertEquals(400, JSONObject(room.conversation(400).options).getInt("limit"))
    }

    @Test fun cursorIsOnlyAdvancedAfterEveryAlertHasBeenIncluded() {
        val cursor = ReadCursor(room.id, context, member, null)
        val alerts = (1..512).map { alert("alert$it") }
        val batches = cursor.markRead(alerts + alerts.first(), 60)
        assertEquals(listOf(511, 2), batches.map { it.size })
        val edits = batches.flatten()
        assertEquals(513, edits.map { it.id }.distinct().size)
        assertEquals("ctx", edits.last().id)
        assertEquals(60L, JSONObject(edits.last().body).getLong("lastViewedTimestamp"))
        assertEquals(true, JSONObject(edits.first().body).getBoolean("isViewed"))
        val prior = cursor.markRead(emptyList(), 10).single().single()
        assertEquals(50L, JSONObject(prior.body).getLong("lastViewedTimestamp"))
    }

    @Test fun readOnlyOrCrossAccountActivityCannotBeMarked() {
        val cursor = ReadCursor(room.id, context, member, null)
        assertThrows(IllegalArgumentException::class.java) { cursor.copy(room = "other") }
        assertThrows(IllegalArgumentException::class.java) { cursor.markRead(listOf(alert("a", "other")), 1) }
        assertThrows(IllegalArgumentException::class.java) {
            cursor.copy(user = member.copy(readOnly = true)).markRead(emptyList(), 1)
        }
        assertEquals("me", JSONObject(contexts(room.id, "me").filter).getString("user"))
        assertFalse(JSONObject(context.unread(false).options).has("limit"))
        assertEquals("ctx", JSONObject(context.unread(true).filter).getString("docNotifyContext"))
    }
}
