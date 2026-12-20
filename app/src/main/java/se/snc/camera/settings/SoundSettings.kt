package se.snc.camera.settings

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.snc.camera.R
import se.snc.camera.data.SoundChoice
import se.snc.camera.ui.components.ChoiceGrid
import se.snc.camera.ui.components.FieldLabel
import se.snc.camera.ui.components.SecondaryButton
import se.snc.camera.ui.components.SquareIconButton
import se.snc.camera.ui.theme.BodyFont
import se.snc.camera.ui.theme.Ui
import se.snc.camera.util.CustomSoundPlayer
import se.snc.camera.util.CustomSounds
import java.util.Locale

private const val TAG = "SncCamera"

/** Namnet och längden på ett eget ljud, sparat som "namn|ms" i inställningarna. */
fun soundLabel(stored: String): Pair<String, Int?> {
    val i = stored.lastIndexOf('|')
    return if (i < 0) stored to null else stored.substring(0, i) to stored.substring(i + 1).toIntOrNull()
}

/**
 * Ett ljudval (Av, Telefonens, Eget ljud). Väljs Eget ljud utan att någon fil finns, eller trycker man
 * på Byt ljudfil, öppnas telefonens filväljare för ljudfiler; filen avkodas och spelas upp direkt.
 * [onChange] får det nya valet och, när en fil lästs in, "namn|ms".
 */
@Composable
fun SoundChoiceField(
    title: String,
    description: String,
    kind: String,
    choice: SoundChoice,
    customName: String,
    onChange: (SoundChoice, String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { CustomSoundPlayer(context.applicationContext) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    var busy by remember { mutableStateOf(false) }
    val failed = stringResource(R.string.sound_failed)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { CustomSounds.import(context.applicationContext, uri, kind) } }
            busy = false
            result.onSuccess { info ->
                onChange(SoundChoice.CUSTOM, "${info.name}|${info.durationMs}")
                player.play(kind)
            }.onFailure {
                Log.w(TAG, "Ljud: $kind kunde inte läsas: $it")
                Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    val pick = { picker.launch(arrayOf("audio/*")) }

    FieldLabel(title)
    ChoiceGrid(
        options = SoundChoice.entries,
        selected = choice,
        label = {
            stringResource(
                when (it) {
                    SoundChoice.OFF -> R.string.sound_off
                    SoundChoice.PHONE -> R.string.sound_phone
                    SoundChoice.CUSTOM -> R.string.sound_custom
                }
            )
        },
        onSelect = { v ->
            if (v == SoundChoice.CUSTOM && !CustomSounds.file(context, kind).exists()) pick() else onChange(v, null)
        },
        columns = 3
    )
    if (choice == SoundChoice.CUSTOM) {
        val (name, ms) = soundLabel(customName)
        val shape = RoundedCornerShape(18.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Ui.Card2)
                .border(1.dp, Ui.Line, shape)
                .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (busy) stringResource(R.string.sound_reading) else name.ifEmpty { stringResource(R.string.sound_custom) },
                    color = Ui.Text,
                    fontFamily = BodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (ms != null) {
                    Text(
                        stringResource(R.string.sound_length, String.format(Locale.getDefault(), "%.1f", ms / 1000f)),
                        color = Ui.Muted,
                        fontFamily = BodyFont,
                        fontSize = 12.sp
                    )
                }
            }
            SquareIconButton(
                icon = Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.sound_play),
                onClick = { player.play(kind) },
                enabled = !busy
            )
        }
        SecondaryButton(
            text = stringResource(R.string.sound_change),
            onClick = pick,
            icon = Icons.Rounded.FolderOpen,
            enabled = !busy
        )
    }
    Text(
        description,
        color = Ui.Muted,
        fontFamily = BodyFont,
        fontSize = 13.sp,
        lineHeight = 18.sp
    )
}
