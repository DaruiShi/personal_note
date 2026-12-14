package site.funshare.notes

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Gallery card statuses: the pure logic port of the web client's
 * NotesGallery status functions and the { items, statuses } JSON payload
 * round-trip (Robolectric provides a real org.json on the JVM).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GalleryStatusTest {

    private fun status(id: String, label: String, color: String) =
        GalleryStatus(id = id, label = label, color = color)

    private fun card(id: String, statusId: String? = null) =
        GalleryCard(id = id, title = id, content = "x", statusId = statusId)

    @Test
    fun labelsAreCollapsedTrimmedAndCapped() {
        // labels keep their case; only whitespace collapses
        assertEquals("in review", NotesGallery.normalizeStatusLabel("  in   review "))
        assertEquals(32, NotesGallery.normalizeStatusLabel("x".repeat(40)).length)
        assertEquals("", NotesGallery.normalizeStatusLabel("   "))
    }

    @Test
    fun leastUsedColorSpreadsAcrossThePalette() {
        assertEquals("amber", NotesGallery.leastUsedColor(emptyList()))
        assertEquals("rose", NotesGallery.leastUsedColor(listOf("amber")))
        assertEquals("rose", NotesGallery.leastUsedColor(listOf("amber", "amber")))
        // ties pick the earliest palette key
        assertEquals("amber", NotesGallery.leastUsedColor(listOf("sky", "sand")))
    }

    @Test
    fun newStatusGetsAServerShapedIdAndTheLeastUsedColour() {
        val s = NotesGallery.newStatus("  doing  ", emptyList())
        assertTrue(s.id.matches(Regex("[\\w:-]+")))
        assertTrue(s.id.length <= 64)
        assertEquals("doing", s.label)
        assertEquals("amber", s.color)
        val second = NotesGallery.newStatus("done", listOf(s))
        assertEquals("rose", second.color)
    }

    @Test
    fun statusOfResolvesDefinitions() {
        val statuses = listOf(status("a", "Todo", "amber"), status("b", "Done", "teal"))
        assertEquals("Todo", NotesGallery.statusOf(statuses, "a")?.label)
        assertNull(NotesGallery.statusOf(statuses, "zz"))
        assertNull(NotesGallery.statusOf(statuses, null))
    }

    @Test
    fun updateStatusKeepsTheOldLabelWhenTheNewOneIsEmpty() {
        val statuses = listOf(status("a", "Todo", "amber"))
        assertEquals("doing", NotesGallery.updateStatus(statuses, "a", label = "  doing ")[0].label)
        assertEquals("Todo", NotesGallery.updateStatus(statuses, "a", label = "   ")[0].label)
        assertEquals("teal", NotesGallery.updateStatus(statuses, "a", color = "teal")[0].color)
        // non-palette colours are ignored
        assertEquals("amber", NotesGallery.updateStatus(statuses, "a", color = "#ff0000")[0].color)
    }

    @Test
    fun removeAndDetachGoTogether() {
        val statuses = listOf(status("a", "Todo", "amber"))
        val items = listOf(card("c1", "a"), card("c2", null))
        val detached = NotesGallery.detachStatus(items, "a")
        assertNull(detached[0].statusId)
        assertNull(detached[1].statusId)
        assertEquals(0, NotesGallery.removeStatus(statuses, "a").size)
    }

    @Test
    fun statusesReorderWithinBounds() {
        val statuses = listOf(
            status("a", "Todo", "amber"),
            status("b", "Doing", "violet"),
            status("c", "Done", "teal"),
        )
        // move down by one
        assertEquals(
            listOf("b", "a", "c"),
            NotesGallery.moveStatus(statuses, "a", 1).map { it.id },
        )
        // move up by one: b goes from index 1 to the top
        assertEquals(
            listOf("b", "a", "c"),
            NotesGallery.moveStatus(statuses, "b", -1).map { it.id },
        )
        // clamped at both ends
        assertEquals(listOf("a", "b", "c"), NotesGallery.moveStatus(statuses, "a", -5).map { it.id })
        assertEquals(listOf("a", "b", "c"), NotesGallery.moveStatus(statuses, "c", 5).map { it.id })
        // zero delta and unknown ids are no-ops
        assertEquals(listOf("a", "b", "c"), NotesGallery.moveStatus(statuses, "b", 0).map { it.id })
        assertEquals(listOf("a", "b", "c"), NotesGallery.moveStatus(statuses, "zz", 1).map { it.id })
        // reorder to an explicit index matches the web's reorder()
        assertEquals(listOf("c", "a", "b"), NotesGallery.reorderStatuses(statuses, "c", 0).map { it.id })
        // labels travel with their definitions
        assertEquals("Done", NotesGallery.moveStatus(statuses, "c", -1)[1].label)
    }

    @Test
    fun setCardStatusClearsUnknownIds() {
        val statuses = listOf(status("a", "Todo", "amber"))
        assertEquals("a", NotesGallery.setCardStatus(listOf(card("c1")), statuses, "c1", "a")[0].statusId)
        assertNull(NotesGallery.setCardStatus(listOf(card("c1", "a")), statuses, "c1", "zz")[0].statusId)
        assertNull(NotesGallery.setCardStatus(listOf(card("c1", "a")), statuses, "c1", null)[0].statusId)
    }

    @Test
    fun galleryPayloadRoundTripsStatusesAndStatusIds() {
        val statuses = listOf(status("a", "Todo", "amber"), status("b", "Done", "teal"))
        val items = listOf(card("c1", "a"), card("c2"))
        val json = GalleryCard.listToJson(items, statuses)
        val parsedStatuses = GalleryStatus.listFromJson(json)
        assertEquals(2, parsedStatuses.size)
        assertEquals("Done", parsedStatuses[1].label)
        assertEquals("teal", parsedStatuses[1].color)
        val parsedItems = GalleryCard.listFromJson(json)
        assertEquals("a", parsedItems[0].statusId)
        assertNull(parsedItems[1].statusId)
    }

    @Test
    fun noteJsonCarriesTheGalleryStatuses() {
        val note = Note(
            id = "n1", title = "Board", content = "", tags = emptyList(), pinned = false,
            createdAt = 1, updatedAt = 2, kind = "gallery",
            gallery = listOf(card("c1", "a")),
            galleryStatuses = listOf(status("a", "Todo", "amber")),
        )
        val parsed = Note.fromJson(note.toJson())
        assertEquals("Todo", parsed.galleryStatuses?.firstOrNull()?.label)
        assertEquals("amber", parsed.galleryStatuses?.firstOrNull()?.color)
        assertEquals("a", parsed.gallery?.firstOrNull()?.statusId)
    }

    @Test
    fun missingStatusFieldsParseAsNull() {
        val note = Note.fromJson(
            JSONObject(
                """{"id":"n1","title":"t","tags":[],"pinned":false,"createdAt":1,"updatedAt":2,
                    "kind":"gallery","gallery":{"items":[{"id":"c1","title":"x","content":"y"}]}}""",
            ),
        )
        assertEquals(0, note.galleryStatuses?.size)
        assertNull(note.gallery?.firstOrNull()?.statusId)
    }

    /* ------------------------------------------------------ priorities */

    @Test
    fun newPriorityMirrorsStatusRules() {
        val p = NotesGallery.newPriority("  high  ", emptyList())
        assertTrue(p.id.startsWith("p:"))
        assertTrue(p.id.matches(Regex("[\\w:-]+")))
        assertEquals("high", p.label)
        assertEquals("amber", p.color)
        assertEquals(12, NotesGallery.MAX_PRIORITIES)
    }

    @Test
    fun prioritiesReuseTheStatusPureFunctions() {
        val priorities = listOf(status("p1", "High", "rose"), status("p2", "Low", "slate"))
        assertEquals("High", NotesGallery.statusOf(priorities, "p1")?.label)
        assertNull(NotesGallery.statusOf(priorities, "zz"))
        assertEquals(listOf("p2", "p1"), NotesGallery.moveStatus(priorities, "p1", 1).map { it.id })
        assertEquals(1, NotesGallery.removeStatus(priorities, "p1").size)
        val items = listOf(card("c1", "p1"))
        assertNull(NotesGallery.detachStatus(items, "p1")[0].statusId)
        assertNull(NotesGallery.setCardStatus(items, priorities, "c1", "zz")[0].statusId)
    }

    @Test
    fun galleryPayloadRoundTripsPriorities() {
        val priorities = listOf(status("p1", "High", "rose"))
        val items = listOf(
            GalleryCard(id = "c1", title = "a", content = "x", priorityId = "p1"),
            GalleryCard(id = "c2", title = "b", content = "y"),
        )
        val json = GalleryCard.listToJson(items, emptyList(), priorities)
        val parsed = GalleryStatus.listFromJson(json, key = "priorities")
        assertEquals(1, parsed.size)
        assertEquals("High", parsed[0].label)
        val parsedItems = GalleryCard.listFromJson(json)
        assertEquals("p1", parsedItems[0].priorityId)
        assertNull(parsedItems[1].priorityId)
    }

    @Test
    fun noteJsonCarriesTheGalleryPriorities() {
        val note = Note(
            id = "n1", title = "Board", content = "", tags = emptyList(), pinned = false,
            createdAt = 1, updatedAt = 2, kind = "gallery",
            gallery = listOf(GalleryCard(id = "c1", title = "a", content = "x", priorityId = "p1")),
            galleryPriorities = listOf(status("p1", "High", "rose")),
        )
        val parsed = Note.fromJson(note.toJson())
        assertEquals("High", parsed.galleryPriorities?.firstOrNull()?.label)
        assertEquals("rose", parsed.galleryPriorities?.firstOrNull()?.color)
        assertEquals("p1", parsed.gallery?.firstOrNull()?.priorityId)
    }

    @Test
    fun serverPriorityNullsParseAsNull() {
        val card = GalleryCard.fromJson(
            JSONObject("""{"id":"c1","title":"x","content":"y","priorityId":null,"statusId":null}"""),
        )
        assertNull(card.priorityId)
        assertNull(card.statusId)
    }

    /* ----------------------------------------------------- departments */

    @Test
    fun newDepartmentMirrorsStatusRules() {
        val d = NotesGallery.newDepartment("  ops  ", emptyList())
        assertTrue(d.id.startsWith("d:"))
        assertTrue(d.id.matches(Regex("[\\w:-]+")))
        assertEquals("ops", d.label)
        assertEquals("amber", d.color)
        assertEquals(12, NotesGallery.MAX_DEPARTMENTS)
    }

    @Test
    fun galleryPayloadRoundTripsDepartments() {
        val departments = listOf(status("dep1", "Ops", "teal"))
        val items = listOf(
            GalleryCard(id = "c1", title = "a", content = "x", departmentId = "dep1"),
            GalleryCard(id = "c2", title = "b", content = "y"),
        )
        val json = GalleryCard.listToJson(items, emptyList(), emptyList(), departments)
        val parsed = GalleryStatus.listFromJson(json, key = "departments")
        assertEquals(1, parsed.size)
        assertEquals("Ops", parsed[0].label)
        val parsedItems = GalleryCard.listFromJson(json)
        assertEquals("dep1", parsedItems[0].departmentId)
        assertNull(parsedItems[1].departmentId)
    }

    @Test
    fun noteJsonCarriesTheGalleryDepartments() {
        val note = Note(
            id = "n1", title = "Board", content = "", tags = emptyList(), pinned = false,
            createdAt = 1, updatedAt = 2, kind = "gallery",
            gallery = listOf(GalleryCard(id = "c1", title = "a", content = "x", departmentId = "dep1")),
            galleryDepartments = listOf(status("dep1", "Ops", "teal")),
        )
        val parsed = Note.fromJson(note.toJson())
        assertEquals("Ops", parsed.galleryDepartments?.firstOrNull()?.label)
        assertEquals("teal", parsed.galleryDepartments?.firstOrNull()?.color)
        assertEquals("dep1", parsed.gallery?.firstOrNull()?.departmentId)
    }

    @Test
    fun serverDepartmentNullsParseAsNull() {
        val card = GalleryCard.fromJson(
            JSONObject("""{"id":"c1","title":"x","content":"y","departmentId":null}"""),
        )
        assertNull(card.departmentId)
    }
}
