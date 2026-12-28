package app.nudge.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import app.nudge.R
import app.nudge.notify.Tones
import kotlinx.coroutines.delay

/**
 * Pick a tone. [perReminder] adds "Use default" on top (picking it returns null).
 * Tap a row to select it, ▶ to hear it; "Use tone" confirms.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToneSheet(current: String?, defaultTone: String, perReminder: Boolean, subtitle: String, onClose: () -> Unit, onPick: (String?) -> Unit) {
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf(current) }
    var playing by remember { mutableStateOf<String?>(null) }
    var phoneKey by remember { mutableStateOf(current?.takeIf(Tones::isPhone) ?: defaultTone.takeIf(Tones::isPhone)) }
    val silent = remember { Tones.phoneSilent(ctx) }

    fun toggle(key: String) {
        if (playing == key) { Tones.stop(); playing = null } else { Tones.play(ctx, key); playing = key }
    }
    LaunchedEffect(playing) { while (playing != null) { delay(250); if (!Tones.isPlaying()) playing = null } }
    DisposableEffect(Unit) { onDispose { Tones.stop() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            IntentCompat.getParcelableExtra(res.data ?: return@rememberLauncherForActivityResult, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                ?.let { val k = Tones.phoneKey(it); phoneKey = k; pick = k }
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = if (P.dark) Color(0xFF1B1B1E) else P.sf, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(if (perReminder) "Tone for this reminder" else "Reminder tone", color = P.tx, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = P.mu, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

            if (silent) Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(P.warnBg)
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_volume_off), null, tint = P.warnTx, modifier = Modifier.size(18.dp))
                Text("Phone is on silent. Tones won't play.", color = P.warnTx, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                TextButton(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) } }) {
                    Text("Settings", color = P.warnTx, fontWeight = FontWeight.SemiBold)
                }
            }

            if (perReminder) Group(Modifier.padding(top = 14.dp)) {
                ToneRow("Use default", Tones.label(ctx, defaultTone), pick == null, onSelect = { pick = null })
            }

            GroupLabel("Nudge tones")
            Group {
                Tones.BUILT_IN.forEachIndexed { i, t ->
                    if (i > 0) HorizontalDivider(color = P.ln.copy(alpha = .5f))
                    ToneRow(t.name, t.note, pick == t.key, onSelect = { pick = t.key },
                        playing = playing == t.key, onPlay = { toggle(t.key) })
                }
            }

            GroupLabel("More")
            Group {
                val pk = phoneKey
                ToneRow("Phone tones", if (pk != null) "Now: ${Tones.label(ctx, pk)}" else "Pick any tone on your phone",
                    selected = pick != null && pick == pk, iconRes = R.drawable.ic_phone_android,
                    onSelect = {
                        picker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Reminder tone")
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, pk?.let { Tones.uri(ctx, it) }))
                    },
                    trailingChevron = pk == null || pick != pk)
                HorizontalDivider(color = P.ln.copy(alpha = .5f))
                ToneRow("Silent", "Vibrate only", pick == Tones.SILENT, iconRes = R.drawable.ic_volume_off, onSelect = { pick = Tones.SILENT })
            }

            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("Cancel", outlined = true, onClick = onClose)
                Spacer(Modifier.weight(1f))
                MainButton("Use tone", leading = Icons.Default.Check) { Tones.stop(); onPick(pick) }
            }
        }
    }
}

@Composable
private fun GroupLabel(t: String) = Text(if (P.dark) t.uppercase() else t, color = P.mu,
    fontSize = if (P.dark) 11.sp else 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = if (P.dark) 1.2.sp else 0.sp,
    modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp))

@Composable
private fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (P.dark) P.s2 else P.bg), content = content)

@Composable
private fun ToneRow(
    title: String, note: String, selected: Boolean, onSelect: () -> Unit,
    playing: Boolean = false, onPlay: (() -> Unit)? = null, iconRes: Int? = null, trailingChevron: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) Icon(painterResource(iconRes), null, tint = P.tx, modifier = Modifier.size(22.dp))
        else RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = P.acc, unselectedColor = P.mu))
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Text(title, color = P.tx, fontSize = 15.sp)
            Text(note, color = P.mu, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            onPlay != null -> Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onPlay)
                .semantics { contentDescription = if (playing) "Stop $title" else "Play $title" }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(if (playing) P.hl else Color.Transparent), contentAlignment = Alignment.Center) {
                    if (playing) Icon(painterResource(R.drawable.ic_stop), null, tint = P.acc, modifier = Modifier.size(18.dp))
                    else Icon(Icons.Default.PlayArrow, null, tint = P.mu, modifier = Modifier.size(22.dp))
                }
            }
            iconRes != null && !trailingChevron -> RadioButton(selected, onClick = null, modifier = Modifier.padding(end = 6.dp),
                colors = RadioButtonDefaults.colors(selectedColor = P.acc, unselectedColor = P.mu))
            trailingChevron -> Icon(Icons.Default.KeyboardArrowRight, null, tint = P.mu, modifier = Modifier.padding(end = 10.dp))
        }
    }
}
