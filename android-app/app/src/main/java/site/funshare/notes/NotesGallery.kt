package site.funshare.notes

import java.util.UUID

/**
 * Pure gallery-note logic — Kotlin port of the web client's
 * public/gallery.js (which itself mirrors lib/gallery.js). No Android
 * dependencies; unit tests run on the JVM. The colour palette and
 * fallbackTitle must stay compatible with the server copy so cards and
 * mirrors agree across platforms.
 */
object NotesGallery {

    /** The 12 palette keys, same order as lib/gallery.js and public/gallery.js. */
    val PALETTE = listOf(
        "amber", "rose", "violet", "indigo", "sky", "teal",
        "emerald", "lime", "orange", "fuchsia", "slate", "sand",
    )

    private val PALETTE_SET = PALETTE.toHashSet()

    fun isPaletteKey(k: String?): Boolean = k != null && PALETTE_SET.contains(k)

    /**
     * Deterministic title from content — same behaviour as the server copy:
     * first sentence, first maxWords words (first 24 characters when the
     * sentence has no spaces), an ellipsis only when something was cut,
     * never empty.
     */
    fun fallbackTitle(content: String?, maxWords: Int = 9): String {
        val s = (content ?: "").replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty()) return "Untitled card"
        val sm = Regex("^[^.。!?！？]*[.。!?！？]?").find(s)
        val sentence = sm?.value ?: s
        val cutSentence = sentence.length < s.length
        fun stripTail(t: String) = t.replace(Regex("[.。!?！？…、,，;；:\\s]+$"), "").trim()
        if (' ' !in sentence) {
            // no whitespace: CJK-style, count characters (surrogate-safe:
            // code points, not UTF-16 units)
            val chars = sentence.codePoints().toArray()
            val cut = cutSentence || chars.size > 24
            val t = stripTail(chars.take(24).joinToString("") { String(Character.toChars(it)) })
            if (t.isEmpty()) return "Untitled card"
            return if (cut) "$t…" else t
        }
        val words = sentence.split(" ")
        val cut = cutSentence || words.size > maxWords
        val t = stripTail(words.take(maxWords).joinToString(" "))
        if (t.isEmpty()) return "Untitled card"
        return if (cut) "$t…" else t
    }

    /**
     * One-line preview: whitespace collapsed, cut on a word boundary when
     * one sits in the last ~40% of the budget, ellipsis only when
     * truncated, never inside a surrogate pair (characters, not UTF-16
     * units, are counted).
     */
    fun previewText(content: String?, maxChars: Int = 180): String {
        val s = (content ?: "").replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty()) return ""
        val chars = s.codePoints().toArray()
        if (chars.size <= maxChars) return s
        var cut = chars.take(maxChars).joinToString("") { String(Character.toChars(it)) }
        val lastSpace = cut.lastIndexOf(' ')
        if (lastSpace > maxChars * 0.6) cut = cut.substring(0, lastSpace)
        return cut.replace(Regex("[\\s…]+$"), "") + "…"
    }

    private const val MAX_TAGS = 10
    private const val MAX_TAG_LEN = 32

    /** Array or comma/space/#-separated string -> clean tag array. */
    fun normalizeTags(input: Any?): List<String> {
        val raw: List<String> = when (input) {
            is List<*> -> input.mapNotNull { it as? String }
            is String -> input.split(Regex("[,，#\\s]+"))
            else -> emptyList()
        }
        val seen = HashSet<String>()
        val out = mutableListOf<String>()
        for (t0 in raw) {
            var t = t0.replace(Regex("^#+"), "").trim().take(MAX_TAG_LEN)
            if (t.isEmpty()) continue
            val key = t.lowercase()
            if (!seen.add(key)) continue
            out.add(t)
            if (out.size >= MAX_TAGS) break
        }
        return out
    }

    private var tmpSeq = 0

    /** New card with a temporary id (the server assigns a UUID on save). */
    fun newCard(
        title: String = "",
        content: String = "",
        tags: List<String> = emptyList(),
        color: String? = null,
        now: Long = System.currentTimeMillis(),
        id: String? = null,
        progress: Int? = null,
    ): GalleryCard {
        tmpSeq += 1
        return GalleryCard(
            id = id ?: "g:$tmpSeq:${UUID.randomUUID()}",
            title = title.trim(),
            content = content.trim(),
            tags = normalizeTags(tags),
            color = if (isPaletteKey(color)) color!! else PALETTE[tmpSeq % PALETTE.size],
            progress = clampProgress(progress),
            createdAt = now,
            updatedAt = now,
        )
    }

    /** Optional 0-100 whole percent, else null — same rule as the server. */
    fun clampProgress(v: Int?): Int? = v?.takeIf { it in 0..100 }

    /* -------------------------------------------------------- statuses */

    /** A gallery defines at most this many statuses (server parity). */
    const val MAX_STATUSES = 12

    /** Longest allowed status label, in characters (server parity). */
    const val MAX_STATUS_LEN = 32

    /** A gallery defines at most this many priorities (server parity). */
    const val MAX_PRIORITIES = 12

    /** A gallery defines at most this many departments (server parity). */
    const val MAX_DEPARTMENTS = 12

    /** Whitespace-collapse, trim and cap a status label (server parity). */
    fun normalizeStatusLabel(raw: String): String =
        raw.replace(Regex("\\s+"), " ").trim().take(MAX_STATUS_LEN)

    /**
     * The palette key used least among `list`, first in palette order on
     * ties — new statuses (and new cards) spread across the hues.
     */
    fun leastUsedColor(list: List<String>): String {
        val counts = PALETTE.associateWith { 0 }.toMutableMap()
        for (c in list) if (counts.containsKey(c)) counts[c] = counts[c]!! + 1
        val min = counts.values.min()
        return PALETTE.first { counts[it] == min }
    }

    /**
     * New status with a temporary id — well-shaped (`[\w:-]`, like the
     * web client's), so the server keeps it on save. The colour defaults
     * to the palette key used least among the existing statuses.
     */
    fun newStatus(label: String, statuses: List<GalleryStatus>): GalleryStatus {
        tmpSeq += 1
        return GalleryStatus(
            id = "s:$tmpSeq:${UUID.randomUUID()}",
            label = normalizeStatusLabel(label),
            color = leastUsedColor(statuses.map { it.color }),
        )
    }

    /**
     * New priority definition — same shape and rules as a status (the
     * server's normalizePriorities is literally normalizeStatuses); the
     * `p:` prefix keeps priority ids distinguishable in dumps.
     */
    fun newPriority(label: String, priorities: List<GalleryStatus>): GalleryStatus {
        tmpSeq += 1
        return GalleryStatus(
            id = "p:$tmpSeq:${UUID.randomUUID()}",
            label = normalizeStatusLabel(label),
            color = leastUsedColor(priorities.map { it.color }),
        )
    }

    /**
     * New department definition — same shape and rules again (the web's
     * normalizeDepartments is also normalizeStatuses); `d:` prefix.
     */
    fun newDepartment(label: String, departments: List<GalleryStatus>): GalleryStatus {
        tmpSeq += 1
        return GalleryStatus(
            id = "d:$tmpSeq:${UUID.randomUUID()}",
            label = normalizeStatusLabel(label),
            color = leastUsedColor(departments.map { it.color }),
        )
    }

    /** The status definition a card's statusId points at, or null. */
    fun statusOf(statuses: List<GalleryStatus>, statusId: String?): GalleryStatus? =
        statusId?.let { id -> statuses.firstOrNull { it.id == id } }

    /**
     * Patch one status; returns a new list. Labels are collapsed/trimmed
     * (an empty result keeps the old label); colours must be palette keys.
     */
    fun updateStatus(
        statuses: List<GalleryStatus>,
        id: String,
        label: String? = null,
        color: String? = null,
    ): List<GalleryStatus> =
        statuses.map { s ->
            if (s.id != id) s
            else s.copy(
                label = label?.let { normalizeStatusLabel(it).ifEmpty { s.label } } ?: s.label,
                color = color?.takeIf { isPaletteKey(it) } ?: s.color,
            )
        }

    /** Drop one status definition; returns a new list. */
    fun removeStatus(statuses: List<GalleryStatus>, id: String): List<GalleryStatus> =
        statuses.filterNot { it.id == id }

    /** Move one status to an index (clamped); returns a new list. */
    fun reorderStatuses(statuses: List<GalleryStatus>, id: String, toIndex: Int): List<GalleryStatus> {
        val list = statuses.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return statuses
        val status = list.removeAt(from)
        val to = toIndex.coerceIn(0, list.size)
        list.add(to, status)
        return list
    }

    /** Move one status delta positions in the definition order (clamped) —
     *  the order the card editor's status picker follows. */
    fun moveStatus(statuses: List<GalleryStatus>, id: String, delta: Int): List<GalleryStatus> {
        val from = statuses.indexOfFirst { it.id == id }
        if (from < 0 || delta == 0) return statuses
        val to = (from + delta).coerceIn(0, statuses.size - 1)
        if (to == from) return statuses
        return reorderStatuses(statuses, id, to)
    }

    /** Clear one status from every card that had it; returns a new list. */
    fun detachStatus(items: List<GalleryCard>, statusId: String, now: Long = System.currentTimeMillis()): List<GalleryCard> =
        items.map { c -> if (c.statusId == statusId) c.copy(statusId = null, updatedAt = now) else c }

    /** Assign a status to one card; an unknown statusId clears it. */
    fun setCardStatus(
        items: List<GalleryCard>,
        statuses: List<GalleryStatus>,
        id: String,
        statusId: String?,
        now: Long = System.currentTimeMillis(),
    ): List<GalleryCard> {
        val valid = statusOf(statuses, statusId) != null
        return items.map {
            if (it.id != id) it
            else it.copy(statusId = if (valid) statusId else null, updatedAt = now)
        }
    }

    /** Set one card's progress (null removes the bar); returns a new list. */
    fun setProgress(items: List<GalleryCard>, id: String, progress: Int?, now: Long = System.currentTimeMillis()): List<GalleryCard> =
        items.map {
            if (it.id != id) it else it.copy(progress = clampProgress(progress), updatedAt = now)
        }

    /** Patch one card (bumping updatedAt); returns a new list. */
    fun updateCard(items: List<GalleryCard>, id: String, patch: Map<String, Any?>, now: Long = System.currentTimeMillis()): List<GalleryCard> =
        items.map {
            if (it.id != id) it
            else it.copy(
                title = (patch["title"] as? String)?.trim() ?: it.title,
                content = (patch["content"] as? String)?.trim() ?: it.content,
                tags = (patch["tags"] as? List<String>)?.let { t -> normalizeTags(t) } ?: it.tags,
                color = (patch["color"] as? String)?.takeIf { c -> isPaletteKey(c) } ?: it.color,
                progress = if (patch.containsKey("progress")) clampProgress(patch["progress"] as? Int) else it.progress,
                statusId = if (patch.containsKey("statusId")) patch["statusId"] as? String else it.statusId,
                priorityId = if (patch.containsKey("priorityId")) patch["priorityId"] as? String else it.priorityId,
                departmentId = if (patch.containsKey("departmentId")) patch["departmentId"] as? String else it.departmentId,
                updatedAt = now,
            )
        }

    fun removeCard(items: List<GalleryCard>, id: String): List<GalleryCard> =
        items.filterNot { it.id == id }

    /** Move one card to an index (clamped); returns a new list. */
    fun reorder(items: List<GalleryCard>, fromId: String, toIndex: Int): List<GalleryCard> {
        val list = items.toMutableList()
        val from = list.indexOfFirst { it.id == fromId }
        if (from < 0) return items
        val card = list.removeAt(from)
        val to = toIndex.coerceIn(0, list.size)
        list.add(to, card)
        return list
    }

    /** Button path: move a card delta positions (clamped). */
    fun moveBy(items: List<GalleryCard>, id: String, delta: Int): List<GalleryCard> {
        val from = items.indexOfFirst { it.id == id }
        if (from < 0 || delta == 0) return items
        return reorder(items, id, from + delta)
    }

    /**
     * Merge an AI suggestion into a card: only fields that were requested
     * and are still empty are filled — a title the user typed is never
     * overwritten.
     */
    fun applySuggestion(items: List<GalleryCard>, id: String, title: String?, tags: List<String>?): List<GalleryCard> =
        items.map { c ->
            if (c.id != id) c
            else {
                val patch = HashMap<String, Any?>()
                if (!title.isNullOrEmpty() && c.title.isBlank()) patch["title"] = title
                if (!tags.isNullOrEmpty() && c.tags.isEmpty()) patch["tags"] = tags
                if (patch.isEmpty()) c
                else updateCard(listOf(c), id, patch).first()
            }
        }

    /** { total, tagCount, colors } for the gallery toolbar. */
    data class Summary(val total: Int, val tagCount: Int, val colors: Int)

    fun summary(items: List<GalleryCard>): Summary {
        val tags = HashSet<String>()
        val colors = HashSet<String>()
        for (c in items) {
            colors.add(c.color)
            tags.addAll(c.tags.map { it.lowercase() })
        }
        return Summary(items.size, tags.size, colors.size)
    }
}
