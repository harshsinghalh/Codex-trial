// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.enginebridge.Record
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecruitmentTest {
    @get:Rule val compose = createComposeRule()
    private val opening = Record("vacancy", VACANCY, "Operations", """{"type":"workflow","archived":false}""")
    private val kind =
        Record(
            "workflow-kind",
            TYPE,
            "Interview",
            """{"ofClass":"recruit:class:Applicant","statusClass":"core:class:Status","parent":"workflow",
           "statuses":["screen","call","call","unknown"]}""",
        )
    private val status = Record("call", STATUS, "Interview", "{}")
    private val states = listOf(status, Record("screen", STATUS, "Screening", "{}"))
    private val application =
        Record(
            "app",
            APPLICANT,
            "Application",
            """{"attachedTo":"talent","kind":"workflow-kind","space":"vacancy","identifier":"APP-7",
            "status":"screen","rank":"a2"}""",
        )
    private val people = listOf(Record("talent", PERSON, "Lovelace,Ada", "{}"))
    private val review =
        Record(
            "feedback",
            REVIEW,
            "First round",
            """{"attachedTo":"talent","application":"app","space":"shared","verdict":"Follow up"}""",
        )

    private fun board(rows: List<Record> = listOf(application)) = funnel(opening, rows, listOf(kind), states, people)

    @Test fun usesTypeOrderAndRankAndPreservesUnknownStagesWithoutCrossingVacancies() {
        val other = application.copy(id = "stale", json = application.json.replace("vacancy", "archived"))
        val legacy = application.copy(id = "older", json = application.json.replace("screen", "legacy"))
        val first = application.copy(id = "first", json = application.json.replace("a2", "a1"))
        val columns = board(listOf(other, legacy, application, first))
        assertEquals(listOf("screen", "call", "unknown", "legacy"), columns.map { it.stage.id })
        assertEquals(listOf("first", "app"), columns.first().applications.map { it.row.id })
        assertEquals(
            "older",
            columns
                .last()
                .applications
                .single()
                .row.id,
        )
        val card = columns.first().applications.first()
        assertEquals("Ada Lovelace", card.name)
        assertEquals(listOf(Stage("call", "Interview")), card.choices)
        assertTrue(kind.stages(opening.copy(json = """{"type":"another"}""")).isEmpty())
    }

    @Test fun changesOnlyTheVerifiedStageWithoutRewritingOtherApplicantFields() {
        val tx = JSONObject(application.stageChange(application, opening, kind, status).envelope("social"))
        assertEquals("core:class:TxUpdateDoc", tx.getString("_class"))
        assertEquals(APPLICANT, tx.getString("objectClass"))
        assertEquals("vacancy", tx.getString("objectSpace"))
        assertEquals("app", tx.getString("objectId"))
        val ops = tx.getJSONObject("operations")
        assertEquals(1, ops.length())
        assertEquals("call", ops.getString("status"))
    }

    @Test fun refusesStalePrivateOrRetiredDestinations() {
        val archived = opening.copy(json = opening.json.replace("false", "true"))
        val stale = application.copy(json = application.json.replace("screen", "called"))
        assertThrows(IllegalArgumentException::class.java) { stale.stageChange(application, opening, kind, status) }
        assertThrows(
            IllegalArgumentException::class.java,
        ) { application.stageChange(application, archived, kind, status) }
        for (denied in listOf(status.copy(id = "other"), states.last(), status.copy(type = PERSON))) {
            assertThrows(
                IllegalArgumentException::class.java,
            ) { application.stageChange(application, opening, kind, denied) }
        }
    }

    @Test fun dragTargetsOnlyAcceptVisibleAllowedStagesAndConsumeTheDropOnce() {
        val card = board().first().applications.single()
        val targets = DropTargets()
        val drops = mutableListOf<String>()
        targets.bounds["screen"] = Rect(0f, 0f, 60f, 60f)
        targets.bounds["call"] = Rect(60f, 0f, 120f, 60f)
        targets.point(card, Offset(50f, 30f))
        assertNull(targets.highlighted)
        targets.point(card, Offset(80f, 30f))
        assertEquals("call", targets.highlighted)
        targets.bounds.remove("call")
        targets.drop(card) { _, target -> drops.add(target) }
        assertTrue(drops.isEmpty())
        targets.bounds["call"] = Rect(60f, 0f, 120f, 60f)
        targets.point(card, Offset(80f, 30f))
        repeat(2) { targets.drop(card) { _, target -> drops.add(target) } }
        assertEquals(listOf("call"), drops)
    }

    @Test fun reviewMatchesCandidateAndApplicationAndDetectsAConcurrentVerdict() {
        assertTrue(review.belongsToApplication(application))
        assertFalse(review.belongsToApplication(application.copy(id = "another")))
        assertFalse(review.copy(json = review.json.replace("talent", "other")).belongsToApplication(application))
        val updated = review.copy(json = review.json.replace("Follow up", "Final"))
        assertThrows(IllegalArgumentException::class.java) { updated.verdictChange(review, "Mine") }
        val change = review.verdictChange(review, "Discuss offer")
        assertEquals("Discuss offer", JSONObject(change.body).getString("verdict"))
        assertEquals("feedback", change.id)
    }

    @Test fun openingAnApplicationAndMovingItUseSeparateActions() {
        var selected: Record? = null
        var moved: String? = null
        val columns = board()
        compose.setContent {
            MaterialTheme { ApplicantBoard(columns, true, { selected = it }) { _, target -> moved = target } }
        }
        compose.onNodeWithText("Ada Lovelace").performClick()
        compose.runOnIdle { assertEquals(application, selected) }
        compose.onNodeWithText("Move").performClick()
        compose.onNodeWithText("Interview").performClick()
        compose.runOnIdle { assertEquals("call", moved) }
    }

    @Test fun readOnlyBoardDisablesStageChanges() {
        val columns = board()
        compose.setContent { MaterialTheme { ApplicantBoard(columns, false, {}) { _, _ -> } } }
        compose.onNodeWithText("Move").assertIsNotEnabled()
    }
}
