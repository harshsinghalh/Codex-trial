// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MemberSessionTest {
    private fun response(role: String) = """{"uuid":"a","primarySocialId":"p","socialIds":[],"role":"$role"}"""

    @Test fun activeWorkspaceRolesMustMatchTheAccount() {
        for (role in listOf("OWNER", "USER", "ADMIN", "MAINTAINER")) {
            val member = liveMember("a", response(role))
            assertEquals("p", member.primary)
            assertEquals(setOf("p"), member.identities)
        }
        assertThrows(SecurityException::class.java) { liveMember("b", response("ADMIN")) }
    }

    @Test fun guestAndUnknownRolesCannotExerciseStaffAuthority() {
        for (role in listOf("GUEST", "DocGuest", "READONLYGUEST", "Other")) {
            assertThrows(IllegalArgumentException::class.java) { liveMember("a", response(role)) }
        }
    }
}
