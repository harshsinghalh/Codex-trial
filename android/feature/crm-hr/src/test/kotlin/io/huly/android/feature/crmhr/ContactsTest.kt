// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun channel(
    provider: String,
    value: String,
    owner: String = "person",
): Record {
    val raw =
        JSONObject()
            .put("attachedTo", owner)
            .put("provider", "contact:channelProvider:$provider")
            .put("value", value)
    return Record("contact", CHANNEL, "", raw.toString())
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContactsTest {
    @get:Rule val compose = createComposeRule()
    private val person =
        Record(
            "person",
            PERSON,
            "Lovelace,Ada",
            """{"personUuid":"peer","contact:mixin:Employee":{"position":"Engineer","active":true}}""",
        )
    private val org = Record("org", ORGANIZATION, "Company, Ltd", "{}")
    private val phone = channel("Phone", "+91 (987) 654-3210")
    private val email = channel("Email", "ada+team@example.invalid")

    @Test fun onlyExplicitlySelectedChannelsOpenAndKeepTheRecipientIntact() {
        val actions = listOf(phone, phone, email).contactActions("person")
        assertEquals(2, actions.size)
        val dial = actions.first().intent()
        assertEquals(Intent.ACTION_DIAL, dial.action)
        assertEquals("tel", dial.data?.scheme)
        assertEquals("+919876543210", dial.data?.schemeSpecificPart)
        val mail = actions.last().intent()
        assertEquals(Intent.ACTION_SENDTO, mail.action)
        assertEquals("mailto", mail.data?.scheme)
        assertEquals("ada+team@example.invalid", mail.data?.schemeSpecificPart)
        assertNull(mail.extras)
    }

    @Test fun rejectsCrossContactRowsControlCharactersAndExtraRecipients() {
        val invalid =
            listOf(
                channel("Phone", "*123#"),
                channel("Phone", "123,456"),
                channel("Phone", "911", "someone"),
                channel("Email", "user@example.invalid?bcc=other@example.invalid"),
                channel("Email", "a@test.invalid\r\nBcc: other@test.invalid"),
                channel("Email", "a@test.invalid,b@test.invalid"),
                channel("Homepage", "https://example.invalid"),
                email.copy(type = MEMBER),
            )
        assertTrue(invalid.contactActions("person").isEmpty())
    }

    @Test fun activePeerAndDisplayNamesFollowThePersonMixin() {
        assertEquals("Ada Lovelace", person.displayName())
        assertEquals("Company, Ltd", org.displayName())
        assertNull(org.employee("self"))
        assertEquals(Employee(true, "Engineer", "peer"), person.employee("self"))
        assertNull(person.employee("peer")?.peer)
        assertNull(person.copy(json = person.json.replace("true", "false")).employee("self")?.peer)
    }

    @Test fun memberLinksAreBidirectionalDeduplicatedAndBoundToTheDisplayedRecord() {
        val link =
            Record(
                "link",
                MEMBER,
                "",
                """{"attachedTo":"org","attachedToClass":"contact:class:Organization","contact":"person"}""",
            )
        val other = link.copy(json = link.json.replace("org", "another").replace("person", "stranger"))
        val rows = listOf(link, other, link, link.copy(type = CHANNEL))
        val people = requireNotNull(org.linkedContacts(rows))
        val organizations = requireNotNull(person.linkedContacts(rows))
        assertEquals(PERSON, people.type)
        assertEquals(ORGANIZATION, organizations.type)
        for ((q, id) in listOf(people to "person", organizations to "org")) {
            val matches = JSONObject(q.filter).getJSONObject("_id").getJSONArray("\$in")
            assertEquals(1, matches.length())
            assertEquals(id, matches.getString(0))
        }
        assertEquals("person", JSONObject(person.membershipRequest(100).filter).getString("contact"))
        assertEquals("org", JSONObject(org.membershipRequest(100).filter).getString("attachedTo"))
        assertNull(person.linkedContacts(listOf(other)))
    }

    @Test fun contactControlsDispatchTheSelectedPersonOrChannel() {
        var peer: String? = null
        var method: ContactAction? = null
        val actions = listOf(phone, email).contactActions(person.id)
        compose.setContent {
            MaterialTheme { ContactButtons(person.employee("self"), actions, true, { method = it }) { peer = it } }
        }
        compose.onNodeWithText("Engineer").assertExists()
        compose.onNodeWithText("Direct message").performClick()
        compose.runOnIdle { assertEquals("peer", peer) }
        compose.onNodeWithText("Email ada+team@example.invalid").performClick()
        compose.runOnIdle { assertEquals(actions.last(), method) }
        compose.onNodeWithText("Call +91 (987) 654-3210").performClick()
        compose.runOnIdle { assertEquals(actions.first(), method) }
    }

    @Test fun readOnlyMembersCannotCreateDirectMessages() {
        compose.setContent {
            MaterialTheme { ContactButtons(person.employee("self"), persistentListOf(), false, {}, {}) }
        }
        compose.onNodeWithText("Direct message").assertIsNotEnabled()
    }
}
