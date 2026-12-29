// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.isCandidatePdf
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.patch
import io.huly.android.feature.chunter.messageText
import io.huly.android.feature.drive.AttachmentPdf
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val ATTACHMENT = "attachment:class:Attachment"

internal fun Record.verdictChange(
    original: Record,
    verdict: String,
): Change {
    require(type == REVIEW && original.type == REVIEW && original.id == id)
    require(listOf("attachedTo", "application", "space", "verdict").all { attr(it) == original.attr(it) })
    require(verdict != attr("verdict"))
    return patch(JSONObject().put("verdict", verdict))
}

internal fun Record.belongsToApplication(application: Record): Boolean =
    type == REVIEW && application.type == APPLICANT && attr("application") == application.id &&
        attr("attachedTo").isNotBlank() && attr("attachedTo") == application.attr("attachedTo")

@Composable
fun RecruitingDetails(
    item: Record,
    client: Collaboration,
    writable: Boolean,
    open: (Query) -> Unit,
) {
    if (item.type !in setOf(APPLICANT, REVIEW, VACANCY)) return
    key(item.id, client) {
        val work = rememberOperations()
        work.Feedback()
        if (item.type == VACANCY) {
            item.attr("company").takeIf { it.isNotBlank() }?.let {
                TextButton(onClick = { open(match(ORGANIZATION, "_id", it)) }) { Text("View company") }
            }
        } else {
            val person = item.attr("attachedTo")
            if (person.isNotBlank()) {
                TextButton(onClick = { open(match(PERSON, "_id", person)) }) { Text("Candidate profile") }
                CandidateFiles(person, work, client)
            }
            if (item.type == APPLICANT) {
                ApplicationReviews(item, work, client, open)
            } else {
                InterviewReview(item, client, work, writable)
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun CandidateFiles(
    person: String,
    work: Operations,
    client: Collaboration,
) {
    val files =
        work.rows("attachments.$person", "Could not load candidate files") {
            client.watch(match(ATTACHMENT, "attachedTo", person))
        }
    val documents = remember(files, person) { files.filter { it.isCandidatePdf(person) } }
    var viewing by remember(person) { mutableStateOf<String?>(null) }
    documents.forEach { pdf -> TextButton(onClick = { viewing = pdf.id }) { Text("Open PDF · " + pdf.title) } }
    documents.firstOrNull { it.id == viewing }?.let { AttachmentPdf(it, person, client) { viewing = null } }
}

@Composable
private fun ApplicationReviews(
    item: Record,
    work: Operations,
    client: Collaboration,
    open: (Query) -> Unit,
) {
    val reviews =
        work.rows("reviews." + item.id, "Could not load interviews") {
            client.watch(match(REVIEW, "application", item.id))
        }
    TextButton(onClick = { open(match(VACANCY, "_id", item.attr("space"))) }) { Text("View vacancy") }
    Text("Interview reviews", style = MaterialTheme.typography.titleMedium)
    val related =
        reviews
            .filter {
                it.belongsToApplication(item)
            }.sortedByDescending { JSONObject(it.json).optLong("date") }
    if (related.isEmpty()) Text("No reviews loaded.")
    related.forEach { review ->
        val date = JSONObject(review.json).optLong("date")
        val label =
            if (date > 0) {
                val time = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault())
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(time)
            } else {
                "Unscheduled"
            }
        TextButton(onClick = { open(match(REVIEW, "_id", review.id)) }) { Text(review.title + " · " + label) }
        review.attr("verdict").takeIf { it.isNotBlank() }?.let { Text(it) }
    }
}

@Composable
private fun InterviewReview(
    review: Record,
    client: Collaboration,
    work: Operations,
    writable: Boolean,
) {
    val opinions =
        work.rows("opinions." + review.id, "Could not load reviewer opinions") {
            client.watch(match(OPINION, "attachedTo", review.id))
        }
    val current = review.attr("verdict")
    var text by remember(current) { mutableStateOf(current) }
    OutlinedTextField(text, { text = it }, readOnly = !writable || work.busy, label = { Text("Verdict") })
    if (writable) {
        TextButton(onClick = {
            val next = text
            work.run("Could not save. Check access and whether another reviewer changed the verdict.") {
                val latest = client.data.query(match(REVIEW, "_id", review.id)).single()
                client.data.write(latest.verdictChange(review, next))
            }
        }, enabled = !work.busy && text != current) { Text("Save verdict") }
    }
    if (opinions.isNotEmpty()) Text("Opinions", style = MaterialTheme.typography.titleMedium)
    opinions.filter { it.type == OPINION && it.attr("attachedTo") == review.id }.forEach { opinion ->
        Text(opinion.attr("value"), style = MaterialTheme.typography.labelLarge)
        Text(messageText(opinion.attr("description")))
    }
}
