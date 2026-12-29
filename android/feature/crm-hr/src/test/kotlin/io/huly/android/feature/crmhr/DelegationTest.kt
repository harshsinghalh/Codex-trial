// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DelegationTest {
    private val head = Record(HEAD, DEPARTMENT, "", "{}")
    private val division = Record("division", DEPARTMENT, "", """{"parent":"$HEAD","managers":["supervisor"]}""")
    private val team = Record("team", DEPARTMENT, "", """{"parent":"division"}""")
    private val other = Record("other", DEPARTMENT, "", """{"parent":"$HEAD"}""")
    private val user = Membership("account", "actor", persistentSetOf("actor"), false)
    private val manager = person("supervisor", "account", "other")
    private val target = person("subject", "recipient", "team")
    private val category = Record("vacation", REQUEST_TYPE, "", "{}")
    private val today = LocalDate.of(2026, 5, 20)
    private val dates = LeaveDates(today.toEpochDay(), today.toEpochDay())
    private val draft = LeaveDraft(target, category, dates, "")
    private val groups = listOf(head, division, team, other)
    private val zone = ZoneOffset.UTC

    private fun person(
        id: String,
        account: String,
        dept: String,
    ): Record {
        val json =
            JSONObject()
                .put("personUuid", account)
                .put(EMPLOYEE, JSONObject().put("active", true))
                .put(STAFF, JSONObject().put("department", dept))
        return Record(id, PERSON, id, json.toString())
    }

    private fun fetch(
        query: Query,
        departments: List<Record> = groups,
    ): List<Record> {
        val where = JSONObject(query.filter)
        return when (query.type) {
            DEPARTMENT -> departments.filter { it.id == where.getString("_id") }
            PERSON -> if (where.has("personUuid")) listOf(manager) else listOf(target)
            REQUEST_TYPE -> listOf(category)
            REQUEST -> emptyList()
            else -> error(query.type)
        }
    }

    @Test fun authorityRunsDownwardAndRequiresAnActiveManager() {
        val grant = authority(manager, groups)
        assertTrue(grant.permits(target, user.account))
        assertFalse(grant.permits(person("otherPerson", "id", "other"), user.account))
        assertFalse(grant.permits(person("boss", "id", HEAD), user.account))
        assertFalse(grant.permits(target, "changed"))
        val inactive = manager.copy(json = manager.json.replace("true", "false"))
        assertFalse(authority(inactive, groups).permits(target, user.account))
        val lead = division.copy(json = """{"parent":"$HEAD","teamLead":"supervisor"}""")
        assertTrue(authority(manager, listOf(head, lead, team)).permits(target, user.account))
    }

    @Test fun orphansArchivesAndCyclesDoNotConferManagement() {
        val archived = division.copy(json = JSONObject(division.json).put("archived", true).toString())
        val cycle = division.copy(json = division.json.replace(HEAD, "team"))
        for (path in listOf(listOf(head, archived, team), listOf(division, team), listOf(head, cycle, team))) {
            assertFalse(authority(manager, path).permits(target, user.account))
            assertTrue(
                runBlocking {
                    runCatching {
                        draft.delegatedChange(user, "USER", today, zone) { fetch(it, path) }
                    }.isFailure
                },
            )
        }
    }

    @Test fun submittedRequestBelongsToTheRecipientWithTheManagerAsAuthor() =
        runBlocking {
            val change = draft.delegatedChange(user, "USER", today, zone) { fetch(it) }
            val tx = JSONObject(change.envelope(user.primary))
            assertEquals("actor", tx.getString("modifiedBy"))
            assertEquals(target.id, tx.getString("attachedTo"))
            assertEquals("team", tx.getJSONObject("attributes").getString("department"))
            assertEquals("requests", tx.getString("collection"))
        }

    @Test fun revokedManagerOrTransferredRecipientCannotReuseAnOldSelection() =
        runBlocking {
            val revoked = groups.map { it.copy(json = it.json.replace("supervisor", "someone")) }
            assertTrue(
                runCatching {
                    draft.delegatedChange(user, "USER", today, zone) { fetch(it, revoked) }
                }.isFailure,
            )
            assertTrue(
                runCatching {
                    draft.delegatedChange(user, "USER", today, zone) { request ->
                        fetch(request).map { if (it == target) person("subject", "recipient", "other") else it }
                    }
                }.isFailure,
            )
        }

    @Test fun priorMonthRequiresAnElevatedRoleAndAccessToTheDepartment() =
        runBlocking {
            val next = today.plusMonths(1)
            assertTrue(runCatching { draft.delegatedChange(user, "USER", next, zone) { fetch(it) } }.isFailure)
            val result = draft.delegatedChange(user, "OWNER", next, zone) { fetch(it) }
            assertEquals(REQUEST, result.type)
            assertTrue(
                runCatching {
                    draft.delegatedChange(user, "OWNER", next, zone) { fetch(it, emptyList()) }
                }.isFailure,
            )
        }

    @Test fun liveOverlapBlocksSubmissionEvenWhenTheCachedCalendarWasFree() =
        runBlocking {
            val prior =
                JSONObject(draft.change(user, zone, authority(manager, groups)).body)
                    .put("attachedTo", target.id)
            val error =
                runCatching {
                    draft.delegatedChange(user, "USER", today, zone) { request ->
                        if (request.type ==
                            REQUEST
                        ) {
                            listOf(Record("leave", REQUEST, "", prior.toString()))
                        } else {
                            fetch(request)
                        }
                    }
                }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        }
}
