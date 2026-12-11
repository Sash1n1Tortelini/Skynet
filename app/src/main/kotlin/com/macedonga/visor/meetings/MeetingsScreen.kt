package com.macedonga.visor.meetings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macedonga.visor.R
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.core.assistant.Dictaphone
import com.macedonga.visor.core.assistant.MeetingMic
import com.macedonga.visor.core.assistant.MeetingRecord
import com.macedonga.visor.core.assistant.MeetingStage
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.core.skynet.Meeting
import com.macedonga.visor.settings.ActionPill
import com.macedonga.visor.settings.ConfirmSheet
import com.macedonga.visor.settings.Footnote
import com.macedonga.visor.settings.Pills
import com.macedonga.visor.settings.PillsRow
import com.macedonga.visor.settings.ProgressBar
import com.macedonga.visor.settings.Rows
import com.macedonga.visor.settings.SIDE
import com.macedonga.visor.settings.SectionLabel
import com.macedonga.visor.settings.SettingsPage
import com.macedonga.visor.settings.SheetBody
import com.macedonga.visor.settings.SheetTitle
import com.macedonga.visor.settings.ValueRow
import com.macedonga.visor.settings.VisorSheet
import com.macedonga.visor.settings.WidePill
import com.macedonga.visor.settings.cardItems
import com.macedonga.visor.settings.row
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@HiltViewModel
class MeetingsViewModel @Inject constructor(val dictaphone: Dictaphone) : ViewModel()

/** Skynet's dictaphone: record a meeting, then read its notes and transcript. */
@Composable
fun MeetingsScreen(model: MeetingsViewModel = hiltViewModel()) {
    val dictaphone = model.dictaphone
    val now by dictaphone.now.collectAsStateWithLifecycle()
    val meetings by dictaphone.meetings.collectAsStateWithLifecycle()
    val mic by dictaphone.mic.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var shown by remember { mutableStateOf<Long?>(null) }
    var deleting by remember { mutableStateOf<Long?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun start() {
        // The glasses' service holds the microphone while Skynet is in the background; with Skynet in front it can take it.
        GlassesService.hearInBackground(context)
        problem = dictaphone.start()
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else problem = context.getString(R.string.meeting_mic_denied)
    }

    SettingsPage(stringResource(R.string.meetings_title), sheet = {
        shown?.let { id ->
            MeetingSheet(dictaphone, id, onDelete = { deleting = id }, onDismiss = { shown = null })
        }
        deleting?.let { id ->
            ConfirmSheet(
                stringResource(R.string.meeting_delete_title), stringResource(R.string.meeting_delete_text), stringResource(R.string.meeting_delete),
                onConfirm = {
                    shown = null
                    dictaphone.delete(id)
                },
                onDismiss = { deleting = null },
            )
        }
    }) {
        item(key = "recorder") {
            Column {
                val recording = now
                if (recording == null) {
                    WidePill(
                        stringResource(R.string.meeting_record),
                        {
                            problem = null
                            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
                            else askMic.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        Modifier.fillMaxWidth().padding(horizontal = SIDE),
                    )
                } else {
                    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(recording.id) {
                        while (true) {
                            clock = System.currentTimeMillis()
                            delay(500)
                        }
                    }
                    Column(Modifier.padding(horizontal = SIDE)) {
                        Text(
                            Meeting.clock((clock - recording.since).coerceAtLeast(0) / 1000.0),
                            style = Visor.type.display, color = Visor.colors.textPrimary,
                        )
                        Text(
                            stringResource(
                                when {
                                    !recording.heard -> R.string.meeting_waiting
                                    recording.mic == MeetingMic.PHONE -> R.string.meeting_on_phone_mic
                                    else -> R.string.meeting_on_glasses_mic
                                },
                            ),
                            style = Visor.type.body, color = Visor.colors.textSecondary, modifier = Modifier.padding(top = 4.dp),
                        )
                        ProgressBar(recording.level * LEVEL_GAIN, Modifier.padding(top = 14.dp))
                        WidePill(stringResource(R.string.meeting_stop), { dictaphone.stop() }, Modifier.fillMaxWidth().padding(top = 18.dp))
                    }
                }
                problem?.let { Footnote(it, Visor.colors.signal) }
                Box(Modifier.padding(top = 20.dp)) {
                    Rows(
                        row {
                            PillsRow(
                                stringResource(R.string.meeting_mic),
                                listOf(MeetingMic.GLASSES to stringResource(R.string.meeting_mic_glasses), MeetingMic.PHONE to stringResource(R.string.meeting_mic_phone)),
                                mic, dictaphone::setMic, locked = now != null,
                            )
                        },
                    )
                }
                Footnote(stringResource(R.string.meeting_about))
            }
        }
        item(key = "recorded") { SectionLabel(stringResource(R.string.meetings_recorded)) }
        if (meetings.isEmpty()) {
            item(key = "none") { Footnote(stringResource(R.string.meetings_none)) }
        } else {
            cardItems(meetings, key = { it.id }) { m -> MeetingRow(context, m) { shown = m.id } }
        }
    }
}

@Composable
private fun MeetingRow(context: Context, m: MeetingRecord, onClick: () -> Unit) {
    val time = whenOf(context, m.id)
    val length = Meeting.clock(m.durationMs / 1000.0)
    ValueRow(
        m.title.ifEmpty { time },
        stageWords(m),
        onClick = onClick,
        sub = if (m.title.isEmpty()) length else "$time · $length",
        busy = m.stage == MeetingStage.RECORDING || m.stage == MeetingStage.TRANSCRIBING || m.stage == MeetingStage.WRITING,
        problem = m.problem,
    )
}

@Composable
private fun stageWords(m: MeetingRecord): String? = when (m.stage) {
    MeetingStage.RECORDING -> stringResource(R.string.meeting_stage_recording)
    MeetingStage.TRANSCRIBING -> stringResource(R.string.meeting_stage_transcribing)
    MeetingStage.WRITING -> stringResource(R.string.meeting_stage_writing)
    MeetingStage.FAILED -> stringResource(R.string.meeting_stage_failed)
    MeetingStage.DONE -> null
}

/** One meeting: its notes or its transcript, and what can be done with it. */
@Composable
private fun MeetingSheet(dictaphone: Dictaphone, id: Long, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val meetings by dictaphone.meetings.collectAsStateWithLifecycle()
    val m = meetings.firstOrNull { it.id == id }
    if (m == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf("") }
    LaunchedEffect(id, m.hasNotes, m.hasTranscript) {
        notes = dictaphone.notesOf(id)
        transcript = dictaphone.transcript(id)
    }
    var tab by remember { mutableStateOf(0) }
    val time = whenOf(context, m.id)
    VisorSheet(onDismiss) {
        SheetTitle(m.title.ifEmpty { time }, "$time · ${Meeting.clock(m.durationMs / 1000.0)}")
        SheetBody {
            Box(Modifier.padding(horizontal = SIDE).padding(bottom = 8.dp)) {
                Pills(listOf(0 to stringResource(R.string.meeting_notes), 1 to stringResource(R.string.meeting_transcript)), tab) { tab = it }
            }
            m.problem?.let { Footnote(it, Visor.colors.signal) }
            val text = if (tab == 0) Meeting.bodyOf(notes).ifEmpty { stringResource(R.string.meeting_no_notes) }
            else transcript.ifEmpty { stringResource(R.string.meeting_no_transcript) }
            SelectionContainer {
                Text(text, style = Visor.type.body, color = Visor.colors.textPrimary, modifier = Modifier.padding(horizontal = SIDE, vertical = 12.dp))
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = SIDE).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (m.hasTranscript) {
                ActionPill(stringResource(R.string.meeting_share), {
                    scope.launch {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, m.title.ifEmpty { time })
                            .putExtra(Intent.EXTRA_TEXT, dictaphone.document(id))
                        context.startActivity(Intent.createChooser(send, null))
                    }
                })
            }
            if (m.stage != MeetingStage.RECORDING) {
                ActionPill(stringResource(R.string.meeting_save), {
                    scope.launch {
                        val said = runCatching { dictaphone.saveAll(id) }
                            .fold({ context.getString(R.string.meeting_saved, it) }, { it.message ?: it.toString() })
                        Toast.makeText(context, said, Toast.LENGTH_LONG).show()
                    }
                }, quiet = true)
            }
            if (m.canRetry) ActionPill(stringResource(R.string.meeting_retry), { dictaphone.retry(id) }, quiet = true)
            if (m.stage != MeetingStage.RECORDING) ActionPill(stringResource(R.string.meeting_delete), onDelete, quiet = true)
        }
    }
}

private fun whenOf(context: Context, ms: Long): String =
    DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)

// Speech seldom peaks near full scale: the bar shows it larger.
private const val LEVEL_GAIN = 2.5f
