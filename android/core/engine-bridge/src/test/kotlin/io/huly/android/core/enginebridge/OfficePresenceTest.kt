// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OfficePresenceTest {
    @Test fun acceptsEnvelopedAndBarePagesAndFollowsTheCursor() {
        var count = 0
        val snapshot =
            participantSnapshot { request ->
                count++
                assertEquals("love:class:ParticipantInfo", request.type)
                if (count == 1) {
                    val page = JSONArray()
                    repeat(JSONObject(request.options).getInt("limit")) { index ->
                        page.put(JSONObject().put("_class", request.type).put("_id", "person-$index"))
                    }
                    JSONObject().put("value", page).toString()
                } else {
                    assertEquals("person-249", JSONObject(request.filter).getJSONObject("_id").getString("\$gt"))
                    """[{"_id":"visitor","_class":"love:class:ParticipantInfo"}]"""
                }
            }
        assertEquals(2, count)
        assertEquals(251, snapshot.size)
        assertEquals("visitor", snapshot.last().id)
    }

    @Test fun rejectsOtherClassesAndStopsOnARepeatedPage() {
        assertThrows(IllegalArgumentException::class.java) {
            participantSnapshot { """[{"_id":"other","_class":"contact:class:Person"}]""" }
        }
        assertThrows(IllegalStateException::class.java) {
            participantSnapshot { request ->
                val result = JSONArray()
                repeat(JSONObject(request.options).getInt("limit")) { index ->
                    result.put(JSONObject().put("_class", request.type).put("_id", "person-$index"))
                }
                result.toString()
            }
        }
    }
}
