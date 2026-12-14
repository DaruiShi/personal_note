package site.funshare.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import site.funshare.notes.AppViewModel
import site.funshare.notes.GalleryCard
import site.funshare.notes.GalleryStatus
import site.funshare.notes.NotesGallery

/** Card colours per palette key: (light bg, fg, dark bg, fg) pairs chosen
 *  for AA contrast, mirroring the web's style.css blocks. */
private val G_COLORS = mapOf(
    "amber" to Quadruple(0xFFFDECC8, 0xFF7A4100, 0xFF4A3812, 0xFFF5D998),
    "rose" to Quadruple(0xFFFBD5DC, 0xFF8A1F3A, 0xFF4D1A26, 0xFFF6C1CD),
    "violet" to Quadruple(0xFFE4D9FB, 0xFF55309A, 0xFF35276B, 0xFFD4C4FB),
    "indigo" to Quadruple(0xFFD9E0FB, 0xFF33419E, 0xFF27306E, 0xFFC3CDFB),
    "sky" to Quadruple(0xFFD4ECFB, 0xFF0B5A86, 0xFF123C57, 0xFFB7E0F8),
    "teal" to Quadruple(0xFFC9F0EC, 0xFF0D5F57, 0xFF0F4038, 0xFFB6ECE4),
    "emerald" to Quadruple(0xFFCDF3DD, 0xFF0D5F3A, 0xFF12402A, 0xFFB7ECD0),
    "lime" to Quadruple(0xFFE3F4C4, 0xFF4A5C0A, 0xFF37430F, 0xFFDCF2A8),
    "orange" to Quadruple(0xFFFDE0C8, 0xFF8A4300, 0xFF53300D, 0xFFF8D3A8),
    "fuchsia" to Quadruple(0xFFF7D4F6, 0xFF82177C, 0xFF551452, 0xFFF2C4F0),
    "slate" to Quadruple(0xFFE2E5EC, 0xFF333A4C, 0xFF2A3040, 0xFFC9D1E2),
    "sand" to Quadruple(0xFFEFE6D4, 0xFF6B5A37, 0xFF453A24, 0xFFECDCB8),
)

private data class Quadruple(val a: Long, val b: Long, val c: Long, val d: Long)

@Composable
private fun gPair(key: String): Pair<Color, Color> {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val q = G_COLORS[key] ?: G_COLORS["slate"]!!
    return if (dark) Color(q.c) to Color(q.d) else Color(q.a) to Color(q.b)
}

/**
 * The gallery editor: a responsive grid of colour cards opening into a
 * detail view (title, content, tags, 12 colour swatches, move buttons).
 * Add asks the server for a title/tags when they are empty and the server
 * has an LLM configured; on failure the local title heuristic is used and
 * the card is still added.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryEditor(vm: AppViewModel, modifier: Modifier = Modifier) {
    val cards = vm.editGallery
    var openId by remember(vm.editingKey) { mutableStateOf<String?>(null) } // null = grid, "new" = creating
    var manageSheet by remember(vm.editingKey) { mutableStateOf<String?>(null) } // "statuses" | "priorities" | "departments"

    // the definition manager replaces the grid entirely
    manageSheet?.let { kind ->
        LabelsManagerPage(
            tabs = listOf(
                LabelsTab(
                    key = "statuses", title = "Statuses", word = "status",
                    defs = vm.editGalleryStatuses, max = NotesGallery.MAX_STATUSES,
                    onAdd = vm::sAdd, onUpdate = vm::sUpdate,
                    onDelete = vm::sDelete, onMove = vm::sMove,
                ),
                LabelsTab(
                    key = "priorities", title = "Priorities", word = "priority",
                    defs = vm.editGalleryPriorities, max = NotesGallery.MAX_PRIORITIES,
                    onAdd = vm::pAdd, onUpdate = vm::pUpdate,
                    onDelete = vm::pDelete, onMove = vm::pMove,
                ),
                LabelsTab(
                    key = "departments", title = "Departments", word = "department",
                    defs = vm.editGalleryDepartments, max = NotesGallery.MAX_DEPARTMENTS,
                    onAdd = vm::dAdd, onUpdate = vm::dUpdate,
                    onDelete = vm::dDelete, onMove = vm::dMove,
                ),
            ),
            selected = kind,
            onSelect = { manageSheet = it },
            onClose = { manageSheet = null },
        )
        return
    }

    if (openId == null) {
        Column(modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(onClick = { openId = "new" }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.size(4.dp))
                    Text("New card")
                }
                TextButton(onClick = { manageSheet = "statuses" }) {
                    Icon(Icons.Filled.Style, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Labels")
                }
            }
            if (cards.isEmpty()) {
                Text(
                    "No cards yet — press “New card” to add one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(cards, key = { it.id }) { card ->
                        GalleryCardView(card = card, vm = vm, onClick = { openId = card.id })
                    }
                }
            }
        }
    } else {
        GalleryCardDetail(
            vm = vm,
            creating = openId == "new",
            card = cards.firstOrNull { it.id == openId },
            onDone = { openId = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryCardView(card: GalleryCard, vm: AppViewModel, onClick: () -> Unit) {
    // an assigned status owns the card's colour; the card colour shows
    // only while no status is set (web parity)
    val status = NotesGallery.statusOf(vm.editGalleryStatuses, card.statusId)
    val priority = NotesGallery.statusOf(vm.editGalleryPriorities, card.priorityId)
    val department = NotesGallery.statusOf(vm.editGalleryDepartments, card.departmentId)
    val (bg, fg) = gPair(status?.color ?: card.color)
    Surface(
        color = bg,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .heightIn(min = 120.dp)
            .combinedClickable(onClick = onClick)
            .semantics {
                contentDescription = "Card ${card.title}" +
                    (status?.let { " (${it.label})" } ?: "") +
                    (priority?.let { " priority ${it.label}" } ?: "") +
                    (department?.let { " department ${it.label}" } ?: "")
            },
    ) {
        Box {
            Column(
                Modifier.padding(
                    // make room for the corner badges
                    top = if (priority != null) 32.dp else 12.dp,
                    bottom = if (department != null) 30.dp else 12.dp,
                    start = 12.dp, end = 12.dp,
                ),
            ) {
            Text(
                card.title.ifBlank { "Untitled card" },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                NotesGallery.previewText(card.content),
                style = MaterialTheme.typography.bodySmall,
                color = fg.copy(alpha = 0.85f),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            // the palette colour above drives the bar (web .g-progress)
            if (card.progress != null) {
                Spacer(Modifier.height(6.dp))
                ProgressBarRow(
                    progress = card.progress,
                    onChange = { vm.gSetProgress(card.id, it) },
                    modifier = Modifier.fillMaxWidth(),
                    fill = fg,
                    track = fg.copy(alpha = 0.14f),
                    labelColor = fg.copy(alpha = 0.85f),
                )
            }
            if (status != null || card.tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    status?.let { st ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(fg, CircleShape),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                st.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    card.tags.forEach { tag ->
                        Text(
                            tag,
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            modifier = Modifier
                                .background(fg.copy(alpha = 0.12f), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            }
            // the priority badge: a coloured star + label pinned to the
            // card's top-left corner (web .g-priority-badge)
            priority?.let { pr ->
                val (pbg, pfg) = gPair(pr.color)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 8.dp)
                        .background(pbg, MaterialTheme.shapes.large)
                        .padding(start = 6.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        tint = pfg,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        pr.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = pfg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // the department badge: a coloured rectangle with the label
            // pinned to the card's bottom-right corner (web .g-department-badge)
            department?.let { dp ->
                val (dbg, dfg) = gPair(dp.color)
                Text(
                    dp.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = dfg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 8.dp, bottom = 8.dp)
                        .background(dbg, MaterialTheme.shapes.small)
                        .border(0.5.dp, dfg.copy(alpha = 0.3f), MaterialTheme.shapes.small)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryCardDetail(
    vm: AppViewModel,
    creating: Boolean,
    card: GalleryCard?,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by remember(card?.id ?: "new") { mutableStateOf(card?.title ?: "") }
    var content by remember(card?.id ?: "new") { mutableStateOf(card?.content ?: "") }
    var tags by remember(card?.id ?: "new") { mutableStateOf(card?.tags ?: emptyList()) }
    var color by remember(card?.id ?: "new") {
        mutableStateOf(card?.color ?: NotesGallery.PALETTE[0])
    }
    var tagInput by remember { mutableStateOf("") }
    var progressText by remember(card?.id ?: "new") { mutableStateOf(card?.progress?.toString() ?: "") }
    var draftStatusId by remember(card?.id ?: "new") { mutableStateOf(card?.statusId) }
    var draftPriorityId by remember(card?.id ?: "new") { mutableStateOf(card?.priorityId) }
    var draftDepartmentId by remember(card?.id ?: "new") { mutableStateOf(card?.departmentId) }
    var busy by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }

    /** Editing an existing card: push one field into the VM (no-op while
     *  creating — the Add button commits the whole card at once). */
    fun pushIfEditing(key: String, value: Any?) {
        val c = card ?: return
        if (!creating) vm.gUpdate(c.id, mapOf(key to value))
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDone) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to grid")
            }
            Text(
                if (creating) "New card" else "Card",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (!creating && card != null) {
                IconButton(onClick = { deleteConfirm = true }) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete card",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it; pushIfEditing("title", it.trim()) },
            label = { Text("Title (empty = AI or first words)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = content,
            onValueChange = { content = it; pushIfEditing("content", it) },
            label = { Text("Content") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            minLines = 4,
            maxLines = 12,
        )

        /* tags */
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            tags.forEach { tag ->
                InputChip(
                    selected = false,
                    onClick = {
                        tags = tags.filterNot { it == tag }
                        pushIfEditing("tags", tags)
                    },
                    label = { Text("$tag ×") },
                )
            }
        }
        OutlinedTextField(
            value = tagInput,
            onValueChange = { tagInput = it },
            label = { Text("Add tag (empty = AI)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (tagInput.isNotBlank()) {
                    tags = NotesGallery.normalizeTags(tags + tagInput.split(',', '，'))
                    tagInput = ""
                    pushIfEditing("tags", tags)
                }
            }),
        )

        /* progress — the card's palette colour drives the fill (web .g-progress-edit) */
        Text(
            "Progress",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val shown = parseProgressInput(progressText)
            ProgressBarTrack(
                progress = shown ?: 0,
                onChange = {
                    progressText = it.toString()
                    pushIfEditing("progress", it)
                },
                modifier = Modifier.weight(1f),
                fill = gPair(color).second,
                height = 8.dp,
                bordered = true,
                label = "Progress bar",
            )
            OutlinedTextField(
                value = progressText,
                onValueChange = {
                    progressText = it.filter(Char::isDigit).take(3)
                    pushIfEditing("progress", parseProgressInput(progressText))
                },
                placeholder = {
                    Text("—", style = MaterialTheme.typography.labelMedium)
                },
                modifier = Modifier.width(88.dp),
                singleLine = true,
                textStyle = MaterialTheme.typography.labelMedium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Text(
                "%",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (shown != null) {
                IconButton(onClick = {
                    progressText = ""
                    pushIfEditing("progress", null)
                }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Clear progress",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        /* status picker — hidden until the gallery defines a status (web parity) */
        if (vm.editGalleryStatuses.isNotEmpty()) {
            val activeStatus = if (creating) draftStatusId else card?.statusId
            DefinitionPickerSection(
                title = "Status",
                defs = vm.editGalleryStatuses,
                activeId = activeStatus,
                onPick = {
                    draftStatusId = it
                    pushIfEditing("statusId", it)
                },
            )
        }

        /* priority picker — same shape as statuses */
        if (vm.editGalleryPriorities.isNotEmpty()) {
            val activePriority = if (creating) draftPriorityId else card?.priorityId
            DefinitionPickerSection(
                title = "Priority",
                defs = vm.editGalleryPriorities,
                activeId = activePriority,
                onPick = {
                    draftPriorityId = it
                    pushIfEditing("priorityId", it)
                },
            )
        }

        /* department picker — same shape as statuses/priorities */
        if (vm.editGalleryDepartments.isNotEmpty()) {
            val activeDepartment = if (creating) draftDepartmentId else card?.departmentId
            DefinitionPickerSection(
                title = "Department",
                defs = vm.editGalleryDepartments,
                activeId = activeDepartment,
                onPick = {
                    draftDepartmentId = it
                    pushIfEditing("departmentId", it)
                },
            )
        }

        /* colour swatches */
        Text(
            if (creating) "Colour"
            else if (card?.statusId != null) "Colour (shown while no status)"
            else "Colour",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            NotesGallery.PALETTE.forEach { key ->
                val (bg, fg) = gPair(key)
                val active = key == color
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(bg, CircleShape)
                        .then(
                            if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            else Modifier
                        )
                        .combinedClickable(onClick = {
                            color = key
                            pushIfEditing("color", key)
                        })
                        .semantics { contentDescription = "Colour $key" },
                    contentAlignment = Alignment.Center,
                ) {
                    if (active) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        if (creating) {
            Button(
                onClick = {
                    if (content.isBlank()) {
                        vm.postMessage("Card content is empty")
                        return@Button
                    }
                    scope.launch {
                        busy = true
                        val needTitle = title.isBlank()
                        val needTags = tags.isEmpty()
                        var suggestedTitle: String? = null
                        var suggestedTags: List<String>? = null
                        if (needTitle || needTags) {
                            val (t, g, notice) = vm.suggestForCard(content.trim(), needTitle, needTags)
                            suggestedTitle = t
                            suggestedTags = g
                            notice?.let { vm.postMessage(it) }
                        }
                        val finalTitle = title.trim().ifBlank {
                            suggestedTitle ?: NotesGallery.fallbackTitle(content)
                        }
                        val finalTags = tags.ifEmpty { suggestedTags ?: emptyList() }
                        vm.gAdd(
                            NotesGallery.newCard(
                                title = finalTitle,
                                content = content,
                                tags = finalTags,
                                color = color,
                                progress = parseProgressInput(progressText),
                            ).copy(
                                statusId = draftStatusId,
                                priorityId = draftPriorityId,
                                departmentId = draftDepartmentId,
                            ),
                        )
                        busy = false
                        onDone()
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                    Text("Adding…")
                } else {
                    Text("Add")
                }
            }
        } else if (card != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                TextButton(onClick = { vm.gMove(card.id, -1) }) { Text("Move earlier") }
                TextButton(onClick = { vm.gMove(card.id, 1) }) { Text("Move later") }
                TextButton(onClick = onDone) { Text("Done") }
            }
        }
    }

    if (deleteConfirm && card != null) {
        AlertDialog(
            onDismissRequest = { deleteConfirm = false },
            title = { Text("Delete this card?") },
            text = { Text("“${card.title.ifBlank { "Untitled card" }}” will be removed from the gallery.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.gDelete(card.id)
                    deleteConfirm = false
                    onDone()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

/* ------------------------------------------------------------- statuses */

/**
 * One definition-picker section in the card detail: the section label and
 * a chip row of None + every definition (the web's g-status-edit and
 * g-priority-edit share this shape). Tapping the active chip clears it.
 */
@Composable
private fun DefinitionPickerSection(
    title: String,
    defs: List<GalleryStatus>,
    activeId: String?,
    onPick: (String?) -> Unit,
) {
    Text(
        title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) {
        StatusPickerChip(label = "None", color = null, active = activeId == null) { onPick(null) }
        defs.forEach { s ->
            StatusPickerChip(label = s.label, color = s.color, active = s.id == activeId) {
                onPick(if (s.id == activeId) null else s.id)
            }
        }
    }
}

/** One assignable chip in the card detail: a dot in the status's palette
 *  colour plus its label; "None" renders without a dot. */
@Composable
private fun StatusPickerChip(label: String, color: String?, active: Boolean, onClick: () -> Unit) {
    val (bg, _) = color?.let { gPair(it) } ?: (MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            if (color != null) {
                Box(
                    Modifier
                        .size(9.dp)
                        .background(bg, CircleShape),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * Definition manager (statuses or priorities), as a full page in place of
 * the grid: define, rename, recolour, reorder and delete. Deleting
 * detaches the definition from all its cards. Renames/recolors apply on
 * Save. Both kinds share one shape and one manager (web parity).
 */
/** One manageable definition kind in the labels manager. */
private class LabelsTab(
    val key: String,
    val title: String,
    val word: String,
    val defs: List<GalleryStatus>,
    val max: Int,
    val onAdd: (String) -> GalleryStatus?,
    val onUpdate: (String, String?, String?) -> Unit,
    val onDelete: (String) -> Unit,
    val onMove: (String, Int) -> Unit,
)

@Composable
private fun LabelsManagerPage(
    tabs: List<LabelsTab>,
    selected: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
) {
    val tab = tabs.firstOrNull { it.key == selected } ?: tabs.first()
    val word = tab.word
    val max = tab.max
    val statuses = tab.defs
    var editId by remember { mutableStateOf<String?>(null) }
    var editLabel by remember { mutableStateOf("") }
    var editColor by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    androidx.activity.compose.BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to gallery")
            }
            Text(
                tab.title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) { Text("Close") }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
        ) {
            tabs.forEach { t ->
                StatusPickerChip(
                    label = t.title,
                    color = null,
                    active = t.key == tab.key,
                    onClick = { onSelect(t.key) },
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            if (statuses.isEmpty()) {
                Text(
                    "No ${word}s yet — define the labels your cards can carry. " +
                        "A card's status colours it; its priority shows as a star.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            statuses.forEachIndexed { index, s ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    val (bg, fg) = gPair(s.color)
                    Box(
                        Modifier
                            .size(22.dp)
                            .background(bg, CircleShape)
                            .border(1.dp, fg.copy(alpha = 0.4f), CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        s.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = { tab.onMove(s.id, -1) },
                        enabled = index > 0,
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowUp,
                            contentDescription = "Move ${word} up",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { tab.onMove(s.id, 1) },
                        enabled = index < statuses.size - 1,
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Move ${word} down",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = {
                        if (editId == s.id) {
                            editId = null
                        } else {
                            editId = s.id
                            editLabel = s.label
                            editColor = s.color
                        }
                    }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit ${word}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = {
                        tab.onDelete(s.id)
                        if (editId == s.id) editId = null
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete ${word}", tint = MaterialTheme.colorScheme.error)
                    }
                }
                if (editId == s.id) {
                    Column(
                        Modifier.padding(start = 32.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = editLabel,
                            onValueChange = { editLabel = it },
                            label = { Text("Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            NotesGallery.PALETTE.forEach { key ->
                                StatusSwatch(key = key, active = key == editColor) { editColor = key }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                tab.onUpdate(s.id, editLabel, editColor)
                                editId = null
                            }) { Text("Save") }
                            TextButton(onClick = { editId = null }) { Text("Cancel") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("New ${word}") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = name.isNotBlank() && statuses.size < max,
                    onClick = {
                        if (tab.onAdd(name) != null) name = ""
                    },
                ) { Text("Add") }
            }
            if (statuses.size >= NotesGallery.MAX_STATUSES) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "A gallery holds at most $max ${word}s.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** One palette swatch in the status editor. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StatusSwatch(key: String, active: Boolean, onPick: () -> Unit) {
    val (bg, fg) = gPair(key)
    Box(
        modifier = Modifier
            .size(30.dp)
            .background(bg, CircleShape)
            .then(
                if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                else Modifier
            )
            .combinedClickable(onClick = onPick)
            .semantics { contentDescription = "Colour $key" },
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

