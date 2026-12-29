// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.match
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectTest {
    private val room = Record("match", DIRECT, "", """{"members":["peer","self"]}""")
    private val group = room.copy(id = "group", json = """{"members":["self","peer","another"]}""")

    @Test fun doesNotMistakeAGroupOrPublicChannelForAPrivateConversation() =
        runBlocking {
            val result = existingDirect("self", "peer") { listOf(group, room.copy(type = CHANNEL)) }
            assertNull(result)
            assertEquals("match", existingDirect("self", "peer") { listOf(group, room) })
        }

    @Test fun walksPastTheFirstPageUsingThePreviousId() =
        runBlocking {
            var visits = 0
            val result =
                existingDirect("self", "peer") { query ->
                    visits++
                    assertEquals(DIRECT, query.type)
                    val filter = JSONObject(query.filter)
                    if (visits == 1) {
                        assertEquals(0, filter.length())
                        val count = JSONObject(query.options).getInt("limit")
                        List(count) { group.copy(id = "group" + it.toString().padStart(4, '0')) }
                    } else {
                        assertEquals("group0249", filter.getJSONObject("_id").getString("\$gt"))
                        listOf(room)
                    }
                }
            assertEquals(2, visits)
            assertEquals("match", result)
        }

    @Test fun invalidPeerDoesNotReadOrCreateRooms() =
        runBlocking {
            for (peer in listOf("", "self")) {
                val result = runCatching { existingDirect("self", peer) { error("unexpected query") } }
                assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            }
        }
}
