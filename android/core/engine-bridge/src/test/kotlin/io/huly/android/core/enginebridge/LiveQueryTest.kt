// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LiveQueryTest {
    private val first = """{"_id":"a","_class":"contact:class:Person","name":"Alex"}"""
    private val second = """{"_id":"b","_class":"contact:class:Person","name":"Bina"}"""

    @Test
    fun orderedPatchesPreservePreviousSnapshot() {
        val original = records("[$first,$second]")
        val changes =
            """
            [
              {"kind":"Moved","from":1,"to":0},
              {"kind":"Removed","index":1,"id":"a"},
              {"kind":"Added","index":0,"row":$first},
              {"kind":"Updated","index":1,"row":${second.replace("Bina", "Tan")}}
            ]
            """.trimIndent()
        assertEquals(listOf("Alex", "Tan"), original.patch(changes).map { it.title })
        assertEquals("Bina", original[1].title)
    }

    @Test
    fun rejectsIncorrectPatchIdentity() {
        assertThrows(IllegalStateException::class.java) {
            records("[$first]").patch("""[{"kind":"Removed","index":0,"id":"b"}]""")
        }
    }

    @Test
    fun acceptsBothPageEnvelopes() {
        val array = responseArray("[$first]", "value")
        assertEquals(array.toString(), responseArray("""{"value":[$first],"total":1}""", "value").toString())
    }
}
