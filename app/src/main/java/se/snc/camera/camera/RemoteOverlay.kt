package se.snc.camera.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.snc.camera.R
import se.snc.camera.ui.theme.GlassLine
import se.snc.camera.ui.theme.GlassStrong
import se.snc.camera.ui.theme.Usb
import se.snc.camera.util.BtState
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fjärrutlösaren i sökaren: bildrutan (det som kommer med i bilden; utanför blir mörkare), en uppmaning
 * överst, och under blinkandet en ring kring fjärrkontrollens lampa.
 */
@Composable
fun RemoteOverlay(
    state: CameraUiState,
    frameShown: Boolean,
    topPadding: Dp,
    btNames: List<String> = emptyList(),
    btState: BtState = BtState.OFF,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val f = state.remoteFrame
        if (frameShown) {
            val frameDesc = stringResource(R.string.cd_remote_frame)
            Canvas(
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = frameDesc }
            ) {
                val l = f.left * size.width
                val t = f.top * size.height
                val r = f.right * size.width
                val b = f.bottom * size.height
                val dim = Color.Black.copy(alpha = 0.45f)
                drawRect(dim, Offset(0f, 0f), Size(size.width, t))
                drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
                drawRect(dim, Offset(0f, t), Size(l, b - t))
                drawRect(dim, Offset(r, t), Size(size.width - r, b - t))
                drawRect(Usb.Gold.copy(alpha = 0.55f), Offset(l, t), Size(r - l, b - t), style = Stroke(1.dp.toPx()))
                // Guldhörn
                val c = min(28.dp.toPx(), (r - l) / 3f)
                val w = 3.dp.toPx()
                val gold = Usb.Gold
                for ((x, dx) in listOf(l to 1f, r to -1f)) for ((y, dy) in listOf(t to 1f, b to -1f)) {
                    drawLine(gold, Offset(x, y), Offset(x + dx * c, y), w)
                    drawLine(gold, Offset(x, y), Offset(x, y + dy * c), w)
                }
            }
            // Storleken: andel och megapixlar
            val percent = (f.scale * 100).roundToInt()
            val label = if (state.remotePhotoPixels > 0) {
                val mp = RemoteMath.frameMegapixels(state.remotePhotoPixels, f)
                stringResource(R.string.remote_frame_label, percent, String.format(Locale.getDefault(), "%.1f", mp))
            } else stringResource(R.string.remote_frame_label_short, percent)
            Text(
                label,
                color = Usb.GoldL,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .offset(x = maxWidth * f.left + 8.dp, y = maxHeight * f.bottom - 34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GlassStrong)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        // Ringen kring lampan medan kameran blinkar
        val spot = state.remoteSpot
        if (spot != null && state.remoteBlink > 0) {
            Box(
                Modifier
                    .offset(x = maxWidth * spot.first - 26.dp, y = maxHeight * spot.second - 26.dp)
                    .size(52.dp)
                    .border(2.5.dp, Usb.Gold, CircleShape)
            )
        }

        // Uppmaningen överst (eller blinket som pågår)
        val title: String
        val text: String
        val video = state.mode.isVideo || (state.mode == CameraMode.DUAL && state.dualVideo)
        if (state.remoteBlink > 0 || state.remoteCountdown > 0) {
            title = state.remoteByName
                ?: stringResource(
                    when {
                        state.remoteByRemote -> R.string.remote_detected
                        video -> R.string.remote_by_shutter_video
                        else -> R.string.remote_by_shutter
                    }
                )
            text = if (state.remoteBlink > 0) {
                stringResource(R.string.remote_blink, state.remoteBlink)
            } else {
                stringResource(if (video) R.string.remote_countdown_video else R.string.remote_countdown, state.remoteCountdown)
            }
        } else {
            title = stringResource(R.string.remote_on)
            text = when {
                state.remoteNoIr -> stringResource(R.string.remote_hint_no_ir)
                state.remoteBt && btState == BtState.CONNECTED && btNames.isNotEmpty() ->
                    stringResource(R.string.remote_hint_bt, btNames.joinToString())
                state.remoteBt && btState == BtState.OFF -> stringResource(R.string.remote_hint_bt_off)
                state.remoteBt -> stringResource(R.string.remote_hint_bt_none)
                state.remoteFrontWatch -> stringResource(R.string.remote_hint_front)
                else -> stringResource(R.string.remote_hint)
            }
        }
        val shape = RoundedCornerShape(18.dp)
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = topPadding + 12.dp, start = 16.dp, end = 16.dp)
                .widthIn(max = 360.dp)
                .clip(shape)
                .background(GlassStrong)
                .border(1.dp, if (state.remoteBlink > 0 || state.remoteCountdown > 0) Usb.Gold else GlassLine, shape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                if (state.remoteBt) Icons.Rounded.Bluetooth else Icons.Rounded.SettingsRemote,
                contentDescription = null,
                tint = Usb.GoldL,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Usb.GoldL, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(text, color = Usb.Text, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
    }
}
