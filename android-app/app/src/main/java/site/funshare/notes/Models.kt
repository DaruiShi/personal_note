package site.funshare.notes

import org.json.JSONArray
import org.json.JSONObject

/**
 * One timeline item: plain text on a local YYYY-MM-DD date, an optional
 * HH:MM-HH:MM time range, optionally done. `order` is the per-date
 * sequence (drag writes it; time derives the default). Server-generated
 * UUID ids (client-side drafts use "tmp:" ids).
 */
data class TimelineItem(
    val id: String,
    val date: String,
    val text: String,
    val done: Boolean = false,
    val start: String? = null,
    val end: String? = null,
    val order: Int? = null,
    /** Optional 0-100 whole-percent progress on the item; null = no bar. */
    val progress: Int? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
) {
    /** "14:00–16:00" / "14:00" / "" for the row meta line. */
    val timeLabel: String
        get() = when {
            start != null && end != null -> "$start–$end"
            start != null -> start
            else -> ""
        }

    companion object {
        fun fromJson(o: JSONObject): TimelineItem = TimelineItem(
            id = o.optString("id"),
            date = o.optString("date"),
            text = o.optString("text"),
            done = o.optBoolean("done"),
            start = o.optString("start").ifEmpty { null },
            end = o.optString("end").ifEmpty { null },
            order = if (o.isNull("order")) null else o.optInt("order", -1).takeIf { it >= 0 },
            progress = o.optInt("progress", -1).takeIf { it in 0..100 },
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt"),
        )

        fun listFromJson(o: JSONObject?): List<TimelineItem> {
            val a = o?.optJSONArray("items") ?: return emptyList()
            return List(a.length()) { fromJson(a.optJSONObject(it) ?: return emptyList()) }
        }

        fun listToJson(items: List<TimelineItem>): JSONObject {
            val a = JSONArray()
            items.forEach {
                a.put(
                    JSONObject().put("id", it.id).put("date", it.date).put("text", it.text)
                        .put("done", it.done)
                        .put("start", it.start ?: JSONObject.NULL)
                        .put("end", it.end ?: JSONObject.NULL)
                        .put("order", it.order ?: JSONObject.NULL)
                        .put("progress", it.progress ?: JSONObject.NULL)
                        .put("createdAt", it.createdAt).put("updatedAt", it.updatedAt),
                )
            }
            return JSONObject().put("items", a)
        }
    }
}

/**
 * One user-defined card status of a gallery note: a label and the palette
 * key that colours every card assigned this status. Defined per gallery
 * (max 12), referenced from cards by id.
 */
data class GalleryStatus(
    val id: String,
    val label: String,
    val color: String,
) {
    companion object {
        fun fromJson(o: JSONObject): GalleryStatus = GalleryStatus(
            id = o.optString("id"),
            label = o.optString("label"),
            color = o.optString("color").ifEmpty { "slate" },
        )

        fun listFromJson(o: JSONObject?, key: String = "statuses"): List<GalleryStatus> {
            val a = o?.optJSONArray(key) ?: return emptyList()
            return List(a.length()) { fromJson(a.optJSONObject(it) ?: return emptyList()) }
        }

        fun listToJson(items: List<GalleryStatus>): JSONArray {
            val a = JSONArray()
            items.forEach {
                a.put(JSONObject().put("id", it.id).put("label", it.label).put("color", it.color))
            }
            return a
        }
    }
}

/**
 * One gallery card: a title, plain-text content, per-card tags, and a
 * palette colour key (never a raw hex — both themes stay readable).
 * Array position is the display order.
 */
data class GalleryCard(
    val id: String,
    val title: String,
    val content: String,
    val tags: List<String> = emptyList(),
    val color: String = "slate",
    /** Optional 0-100 whole-percent progress on the card; null = no bar. */
    val progress: Int? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** The assigned status definition's id; null = unassigned. Must name
     *  a defined status to survive a server save. Kept last so positional
     *  constructions pre-dating statuses keep their meaning. */
    val statusId: String? = null,
    /** The assigned priority definition's id; null = none. Same survival
     *  rule as statusId. */
    val priorityId: String? = null,
    /** The assigned department definition's id; null = none. Same survival
     *  rule as statusId. */
    val departmentId: String? = null,
) {
    companion object {
        fun fromJson(o: JSONObject): GalleryCard = GalleryCard(
            id = o.optString("id"),
            title = o.optString("title"),
            content = o.optString("content"),
            tags = run {
                val a = o.optJSONArray("tags") ?: return@run emptyList()
                List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() }
            },
            color = o.optString("color").ifEmpty { "slate" },
            progress = o.optInt("progress", -1).takeIf { it in 0..100 },
            statusId = if (o.isNull("statusId")) null else o.optString("statusId").ifEmpty { null },
            priorityId = if (o.isNull("priorityId")) null else o.optString("priorityId").ifEmpty { null },
            departmentId = if (o.isNull("departmentId")) null else o.optString("departmentId").ifEmpty { null },
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt"),
        )

        fun listFromJson(o: JSONObject?): List<GalleryCard> {
            val a = o?.optJSONArray("items") ?: return emptyList()
            return List(a.length()) { fromJson(a.optJSONObject(it) ?: return emptyList()) }
        }

        /** The gallery payload: `{ items, statuses, priorities }` — the web
         *  client's shape; an explicit definitions list replaces the note's
         *  on the server, so callers always send what they hold. */
        fun listToJson(
            items: List<GalleryCard>,
            statuses: List<GalleryStatus> = emptyList(),
            priorities: List<GalleryStatus> = emptyList(),
            departments: List<GalleryStatus> = emptyList(),
        ): JSONObject {
            val a = JSONArray()
            items.forEach {
                a.put(
                    JSONObject().put("id", it.id).put("title", it.title).put("content", it.content)
                        .put("tags", JSONArray(it.tags))
                        .put("color", it.color)
                        .put("progress", it.progress ?: JSONObject.NULL)
                        .put("statusId", it.statusId ?: JSONObject.NULL)
                        .put("priorityId", it.priorityId ?: JSONObject.NULL)
                        .put("departmentId", it.departmentId ?: JSONObject.NULL)
                        .put("createdAt", it.createdAt).put("updatedAt", it.updatedAt),
                )
            }
            return JSONObject()
                .put("items", a)
                .put("statuses", GalleryStatus.listToJson(statuses))
                .put("priorities", GalleryStatus.listToJson(priorities))
                .put("departments", GalleryStatus.listToJson(departments))
        }
    }
}

data class Note(
    val id: String,
    val title: String,
    val content: String,
    val tags: List<String>,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    /** Folder this note lives in (server folder id); null = unfiled. */
    val folderId: String? = null,
    /** Concurrency token: the server rejects saves carrying a stale rev. */
    val rev: Int = 0,
    /** Non-null while the note sits in the server-side trash. */
    val deletedAt: Long? = null,
    /** "timeline" / "gallery" for structured notes; null = plain markdown. */
    val kind: String? = null,
    /** Items, present only on kind == "timeline". Content is the derived mirror. */
    val timeline: List<TimelineItem>? = null,
    /** Cards, present only on kind == "gallery". Content is the derived mirror. */
    val gallery: List<GalleryCard>? = null,
    /** Status definitions, present only on kind == "gallery". */
    val galleryStatuses: List<GalleryStatus>? = null,
    /** Priority definitions, present only on kind == "gallery". Same
     *  shape as statuses — the web's normalizePriorities is identical. */
    val galleryPriorities: List<GalleryStatus>? = null,
    /** Department definitions, present only on kind == "gallery". Same
     *  shape as statuses — the web's normalizeDepartments is identical. */
    val galleryDepartments: List<GalleryStatus>? = null,
    /** Previous titles (server-managed rename aliases); citations written
     *  before a rename keep resolving through them. Never client-writable. */
    val aliases: List<String>? = null,
) {
    val isLocal: Boolean get() = id.startsWith("local:")
    val isTimeline: Boolean get() = kind == "timeline"
    val isGallery: Boolean get() = kind == "gallery"

    fun toJson(): JSONObject {
        val o = JSONObject()
            .put("id", id)
            .put("title", title)
            .put("content", content)
            .put("tags", JSONArray(tags))
            .put("pinned", pinned)
            .put("createdAt", createdAt)
            .put("updatedAt", updatedAt)
            .put("folderId", folderId ?: JSONObject.NULL)
            .put("rev", rev)
        if (kind != null) o.put("kind", kind)
        if (kind == "timeline") o.put("timeline", TimelineItem.listToJson(timeline ?: emptyList()))
        if (kind == "gallery") {
            o.put(
                "gallery",
                GalleryCard.listToJson(
                    gallery ?: emptyList(),
                    galleryStatuses ?: emptyList(),
                    galleryPriorities ?: emptyList(),
                    galleryDepartments ?: emptyList(),
                ),
            )
        }
        if (!aliases.isNullOrEmpty()) o.put("aliases", JSONArray(aliases))
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): Note {
            val kind = o.optString("kind").ifEmpty { null }
            return Note(
                id = o.optString("id"),
                title = o.optString("title"),
                content = o.optString("content"),
                tags = run {
                    val a = o.optJSONArray("tags") ?: return@run emptyList()
                    List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() }
                },
                pinned = o.optBoolean("pinned"),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
                folderId = o.optString("folderId").ifEmpty { null },
                rev = o.optInt("rev", 0),
                deletedAt = if (o.has("deletedAt") && !o.isNull("deletedAt")) o.optLong("deletedAt") else null,
                kind = kind,
                timeline = if (kind == "timeline") TimelineItem.listFromJson(o.optJSONObject("timeline")) else null,
                gallery = if (kind == "gallery") GalleryCard.listFromJson(o.optJSONObject("gallery")) else null,
                galleryStatuses = if (kind == "gallery") GalleryStatus.listFromJson(o.optJSONObject("gallery")) else null,
                galleryPriorities = if (kind == "gallery") GalleryStatus.listFromJson(o.optJSONObject("gallery"), key = "priorities") else null,
                galleryDepartments = if (kind == "gallery") GalleryStatus.listFromJson(o.optJSONObject("gallery"), key = "departments") else null,
                aliases = run {
                    val a = o.optJSONArray("aliases") ?: return@run null
                    List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() }.ifEmpty { null }
                },
            )
        }
    }
}

data class Folder(
    val id: String,
    val name: String,
    val noteCount: Int,
    /** Pinned folders are listed above the unpinned ones in the app. */
    val pinned: Boolean = false,
)

data class User(val id: String, val name: String, val isAdmin: Boolean, val createdAt: Long)

data class SessionInfo(
    val needsSetup: Boolean,
    val authenticated: Boolean,
    val user: User?,
    val registrationOpen: Boolean,
    /** Server has the QR module and serves /share/<token>/qr.svg. */
    val featuresQr: Boolean = false,
    /** Server has an LLM config for timeline "Paste & parse". */
    val featuresTimelineParse: Boolean = false,
    /** Server has an LLM config for gallery title/tag suggestions. */
    val featuresGallerySuggest: Boolean = false,
    /**
     * Canonical public origin the server wants in share links (its
     * PUBLIC_BASE_URL); null when the server did not advertise one.
     */
    val publicBaseUrl: String? = null,
) {
    companion object {
        fun fromJson(o: JSONObject): SessionInfo = SessionInfo(
            needsSetup = o.optBoolean("needsSetup"),
            authenticated = o.optBoolean("authenticated"),
            user = o.optJSONObject("user")?.let {
                User(
                    id = it.optString("id"),
                    name = it.optString("name"),
                    isAdmin = it.optBoolean("isAdmin"),
                    createdAt = it.optLong("createdAt"),
                )
            },
            registrationOpen = o.optBoolean("registrationOpen"),
            featuresQr = o.optJSONObject("features")?.optBoolean("qr") == true,
            featuresTimelineParse = o.optJSONObject("features")?.optBoolean("timelineParse") == true,
            featuresGallerySuggest = o.optJSONObject("features")?.optBoolean("gallerySuggest") == true,
            publicBaseUrl = o.optString("publicBaseUrl").ifEmpty { null },
        )
    }
}

data class AdminUser(
    val id: String,
    val name: String,
    val isAdmin: Boolean,
    val createdAt: Long,
    val noteCount: Int,
)

data class AdminData(val users: List<AdminUser>, val registrationOpen: Boolean)
