// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class AccessTest {
    private fun fields(method: Method): JSONObject {
        val request = Credentials(method, " a@example.invalid ", "private", "First", "Last")
        assertFalse(request.toString().contains("private"))
        return JSONObject(request.body())
    }

    @Test
    fun credentialsAreSentOnlyToTheirOwnRpc() {
        assertEquals("a@example.invalid", fields(Method.Password).getString("email"))
        assertEquals("private", fields(Method.Password).getString("password"))
        assertEquals("Last", fields(Method.Join).getString("lastName"))
        assertEquals("private", fields(Method.Code).getString("code"))
        assertEquals(1, fields(Method.Reset).length())
        assertEquals(1, fields(Method.RequestCode).length())
    }

    @Test
    fun externalTokenEndpointRejected() {
        val host = "https://id.invalid/accounts"
        assertEquals(host, oauthEndpoint(host, host))
        for (url in listOf("https://other.invalid", "https://id.invalid:81", "https://user@id.invalid")) {
            assertThrows(IllegalArgumentException::class.java) { oauthEndpoint(url, host) }
        }
    }
}
