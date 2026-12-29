// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceTest {
    private val point = InsertPoint("line", 3, "/image")
    private val file = """{"title":"Plan","version":7,"type":"image/png","file":"blob"}"""

    @Test
    fun imageUsesTheBlobAndNeverTheVersionRecordId() {
        val record = Record("version", Resource.Image.type, "Plan", file)
        val selected = requireNotNull(Resource.Image.item(record))
        assertEquals("7", selected.subtitle)
        val action = selected.insertion(point)
        val data = JSONObject(action.command)
        assertEquals("image", data.getString("type"))
        assertEquals("blob", data.getString("file-id"))
        assertEquals("Plan", data.getString("text"))
        assertEquals(4, data.getInt("index"))
        assertEquals("/image", action.clear?.before)
        assertNull(Resource.Image.item(record.copy(json = file.replace("image/png", "application/pdf"))))
        assertNull(Resource.Image.item(record.copy(json = file.replace("blob", ""))))
        assertNull(Resource.Image.item(record.copy(type = Resource.Document.type)))
    }

    @Test
    fun queryEscapesUserInputAndLooksUpIssueByTitleOrIdentifier() {
        val term = "APP-\"9"
        val request = Resource.Issue.query(term, 30)
        val choices = JSONObject(request.filter).getJSONArray("\$or")
        assertEquals("%$term%", choices.getJSONObject(0).getStringFromLike("title"))
        assertEquals("%$term%", choices.getJSONObject(1).getStringFromLike("identifier"))
        assertEquals(31, JSONObject(request.options).getInt("limit"))
        assertEquals("image/%", JSONObject(Resource.Attachment.query("", 30).filter).getStringFromLike("type"))
    }

    @Test
    fun mediaResultsDeduplicateBlobReferencesAndKeepTheNextPage() =
        runBlocking {
            val rows = (0..3).map { Record("v$it", Resource.Image.type, "Plan", file) }.toPersistentList()
            val page = Resource.Image.pages("", 3) { flowOf(rows) }.first()
            assertTrue(page.more)
            assertEquals("v0", page.rows.single().id)
        }

    @Test
    fun resourceLinkCarriesTypeAndReferenceLabel() {
        val raw = """{"title":"Publish","identifier":"APP-14"}"""
        val link = requireNotNull(Resource.Issue.item(Record("id1", Resource.Issue.type, "Publish", raw)))
        val command = JSONObject(link.insertion(InsertPoint(null, null, null)).command)
        assertEquals("reference", command.getString("type"))
        assertEquals("tracker:class:Issue", command.getString("objectclass"))
        assertEquals("APP-14", command.getString("label"))
        assertEquals("id1", command.getString("id"))
        assertTrue(!command.has("index"))
    }

    private fun JSONObject.getStringFromLike(key: String) = getJSONObject(key).getString("\$like")
}
