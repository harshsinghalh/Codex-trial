// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ModelsTest {
    @Test
    fun profileBoundaryAndCodec() {
        val profile = Profile("https://a.invalid/", "A", "Alex", "https://a.invalid/auth")
        val items = persistentListOf(profile, profile.copy(front = "https://b.invalid/"))
        assertEquals(items, profiles(items.encoded()))
        assertFalse(items[0].id == items[1].id)
    }

    @Test
    fun preserveRoutingParameters() {
        val profile = Discovery("https://front.invalid/", """{"ACCOUNTS_URL":"/account"}""", pin = "abc")
        assertEquals(profile.encode(), Discovery.parse(profile.encode()).encode())
    }

    @Test
    fun workspaceListRequiresIdentity() {
        assertThrows(org.json.JSONException::class.java) { spaces("[{}]") }
        val data = """[{"uuid":"u","url":"team","name":"Team","mode":"active"}]"""
        assertEquals(Space("u", "team", "Team", "active"), spaces(data).single())
    }

    @Test
    fun rejectIncompatibleVersion() {
        assertFalse(Site("front", "service", "1.0.0", "cert").supported)
    }
}
