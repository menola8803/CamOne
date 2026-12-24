package se.snc.camera.camera

import se.snc.camera.scan.ScanOverlayFrom
import se.snc.camera.scan.PdfSavedCard
import se.snc.camera.scan.DocumentEditor
import se.snc.camera.scan.DocPagesBar
import se.snc.camera.scan.CodeCard
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalDensity
import android.Manifest
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HdrOff
import androidx.compose.material.icons.rounded.HdrOn
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import se.snc.camera.R
import se.snc.camera.data.FlashOption
import se.snc.camera.data.GridOption
import se.snc.camera.data.PhotoFormat
import se.snc.camera.data.TimerOption
import se.snc.camera.ui.theme.CameraTheme
import se.snc.camera.ui.theme.CameraYellow
import se.snc.camera.ui.theme.DisplayFont
import se.snc.camera.ui.theme.Usb
import se.snc.camera.update.UpdateManager
import se.snc.camera.ui.components.HeroButton
import se.snc.camera.ui.components.MutedText
import se.snc.camera.ui.components.PrimaryButton
import se.snc.camera.ui.components.SecondaryButton
import se.snc.camera.ui.components.StatusPill
import se.snc.camera.ui.components.Wordmark
import androidx.compose.material.icons.outlined.CameraAlt
import se.snc.camera.util.BtRemotes
import se.snc.camera.util.HardwareKeys
import se.snc.camera.util.KeyCommand
import se.snc.camera.util.findActivity
import se.snc.camera.util.isGranted
import se.snc.camera.util.openAppSettings
import se.snc.camera.util.rememberDeviceOrientation
import se.snc.camera.util.rememberIconRotation
import kotlin.math.abs
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import se.snc.camera.util.BtState
import se.snc.camera.data.RemoteKind
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import se.snc.camera.ui.theme.GlassStrong
import se.snc.camera.ui.theme.Glass
import se.snc.camera.ui.theme.GlassLine
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.onSizeChanged
import se.snc.camera.data.AspectOption

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenGallery: (Uri?) -> Unit,
    onOpenSettings: () -> Unit,
    updatedTo: String? = null,
    onDismissUpdated: () -> Unit = {}
) {
    CameraTheme {
        val context = LocalContext.current
        var hasCamera by remember { mutableStateOf(context.isGranted(Manifest.permission.CAMERA)) }
        var askedOnce by remember { mutableStateOf(false) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            hasCamera = context.isGranted(Manifest.permission.CAMERA)
            askedOnce = true
        }
        LaunchedEffect(Unit) {
            // Fråga automatiskt bara en gång per appstart (inte varje gång man går tillbaka från galleriet)
            hasCamera = context.isGranted(Manifest.permission.CAMERA)
            if (!viewModel.permissionsRequested &&
                (!hasCamera || !context.isGranted(Manifest.permission.RECORD_AUDIO))
            ) {
                viewModel.permissionsRequested = true
                launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            }
        }
        if (hasCamera) {
            CameraContent(viewModel, onOpenGallery, onOpenSettings, updatedTo, onDismissUpdated)
        } else {
            PermissionPrompt(
                showSettings = askedOnce,
                onRequest = { launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                onOpenSettings = { context.openAppSettings() }
            )
        }
    }
}

/** Behörighetsskärm i USB-stil: ordmärke överst, stor guldknapp i ringar, status och knappar. */
@Composable
private fun PermissionPrompt(showSettings: Boolean, onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Usb.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Wordmark(subtitle = stringResource(R.string.wm_sub), modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.weight(1f))
        HeroButton(
            icon = Icons.Outlined.CameraAlt,
            contentDescription = stringResource(R.string.permission_grant),
            onClick = onRequest
        )
        Spacer(Modifier.height(18.dp))
        StatusPill(stringResource(R.string.permission_status), color = Usb.GoldL, dot = Usb.Gold)
        Spacer(Modifier.height(18.dp))
        Text(
            stringResource(R.string.permission_title),
            color = Usb.Text,
            fontFamily = DisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        MutedText(
            stringResource(R.string.permission_text),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(Modifier.weight(1f))
        PrimaryButton(
            text = stringResource(R.string.permission_grant),
            onClick = onRequest,
            icon = Icons.Outlined.CameraAlt,
            modifier = Modifier.fillMaxWidth()
        )
        if (showSettings) {
            Spacer(Modifier.height(10.dp))
            SecondaryButton(
                text = stringResource(R.string.permission_open_settings),
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun CameraContent(
    viewModel: CameraViewModel,
    onOpenGallery: (Uri?) -> Unit,
    onOpenSettings: () -> Unit,
    updatedTo: String?,
    onDismissUpdated: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val orientation by rememberDeviceOrientation { viewModel.onDeviceRotation(it.surfaceRotation) }
    val iconRotation = rememberIconRotation(orientation)

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    // Läget Dubbel: frontkamerans sökare (bakkameran använder previewView)
    val dualView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    DisposableEffect(dualView) {
        viewModel.setDualView(dualView)
        onDispose { viewModel.setDualView(null) }
    }

    DisposableEffect(previewView, lifecycleOwner) {
        viewModel.attach(lifecycleOwner, previewView)
        onDispose { viewModel.detach() }
    }

    // Live-filter: samma färgmatris som läggs på den sparade bilden. I video ritar OpenGL-effekten filtret i
    // sökaren och filmen – utom i tidsförlopp, där effekten bara gäller filmen och sökaren får RenderEffect.
    val liveFilterOn = state.filter.isActive && state.mode != CameraMode.SCAN &&
        (!state.mode.isVideo || state.videoStyle == VideoStyle.TIMELAPSE)
    LaunchedEffect(previewView, liveFilterOn, state.filter) {
        val effect = if (liveFilterOn) RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(state.filter.matrix())) else null
        previewView.setRenderEffect(effect)
        dualView.setRenderEffect(effect)
    }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshThumbnail()
        onPauseOrDispose { }
    }

    // Skärmen ska inte slockna medan kameran är öppen
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // Volymknappar → avtryckare eller zoom
    DisposableEffect(settings.volumeKeyAction) {
        HardwareKeys.cameraActive = true
        HardwareKeys.volumeAction = settings.volumeKeyAction
        onDispose { HardwareKeys.cameraActive = false }
    }
    LaunchedEffect(Unit) {
        HardwareKeys.events.collect { cmd ->
            when (cmd) {
                KeyCommand.SHUTTER -> viewModel.onShutter()
                KeyCommand.ZOOM_IN -> viewModel.zoomBy(1.15f)
                KeyCommand.ZOOM_OUT -> viewModel.zoomBy(1f / 1.15f)
            }
        }
    }

    // Skärmblixt för frontkameran: maximal ljusstyrka
    DisposableEffect(state.screenFlash) {
        val window = context.findActivity()?.window
        val params = window?.attributes
        if (window != null && params != null) {
            params.screenBrightness = if (state.screenFlash) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = params
        }
        onDispose {
            val w = context.findActivity()?.window
            val p = w?.attributes
            if (w != null && p != null) {
                p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = p
            }
        }
    }

    // Haptisk återkoppling
    LaunchedEffect(state.shutterBlink) {
        if (state.shutterBlink > 0 && settings.haptics) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    // Meddelanden försvinner efter en stund
    LaunchedEffect(state.messageId) {
        if (state.message != null) {
            delay(2800)
            viewModel.clearMessage()
        }
    }

    // Fokusring
    var focusPos by remember { mutableStateOf<Offset?>(null) }
    var focusKey by remember { mutableLongStateOf(0L) }
    var focusTouch by remember { mutableLongStateOf(0L) }
    LaunchedEffect(focusTouch) {
        if (focusPos != null) {
            delay(3500)
            focusPos = null
        }
    }
    LaunchedEffect(state.mode, state.lensFront) { focusPos = null }

    // Kort svart blink vid fotografering
    val blink = remember { Animatable(0f) }
    LaunchedEffect(state.shutterBlink) {
        if (state.shutterBlink > 0 && !state.mode.isVideo) {
            blink.snapTo(0.85f)
            blink.animateTo(0f, tween(260))
        }
    }

    // Läget Dubbel: alltid 3:4, delat i två halvor. Skanna: alltid 3:4.
    val dual = state.mode == CameraMode.DUAL
    val scan = state.mode == CameraMode.SCAN
    val pano = state.mode == CameraMode.PANORAMA
    // Helskärm: sökaren fyller hela skärmen, knapparna ligger ovanpå
    val fullScreen = !state.mode.isVideo && !dual && !scan && !pano && settings.aspect == AspectOption.FULL
    // 16:9 (foto och video): sökaren går ut till kanterna och upp till skärmens överkant
    val edge169 = !fullScreen && !dual && !scan && !pano && (state.mode.isVideo || settings.aspect == AspectOption.RATIO_16_9)
    // Knapparna ligger ovanpå bilden (glas) i helskärm och 16:9
    val overPhoto = fullScreen || edge169
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val vfTop by animateDpAsState(if (edge169) 0.dp else statusTop + 58.dp, tween(280), label = "vfTop")
    val vfSide by animateDpAsState(if (edge169) 0.dp else 8.dp, tween(280), label = "vfSide")
    val vfCorner by animateDpAsState(if (edge169) 0.dp else 24.dp, tween(280), label = "vfCorner")
    // Etiketter överst i sökaren hamnar under knapparna när bilden går upp till överkanten
    val overlayTop = if (overPhoto) statusTop + 64.dp else 0.dp
    val previewRatio = when {
        state.mode.isVideo -> 9f / 16f
        dual || scan || pano -> 3f / 4f
        else -> settings.aspect.portraitRatio.takeIf { it > 0f } ?: (3f / 4f)
    }
    val animatedRatio by animateFloatAsState(previewRatio, tween(280), label = "previewRatio")
    val modes = CameraMode.entries

    val currentState by rememberUpdatedState(state)
    val focusActive by rememberUpdatedState(focusPos != null)
    // Fjärrutlösaren: bildrutan visas (och tar nyp och dra) när självutlösaren står på Fjärr
    val remoteMode = settings.timer == TimerOption.REMOTE && state.mode.hasRemote
    // Bildrutan bara för vanliga foton (inte Video och Dubbel)
    val frameShown by rememberUpdatedState(remoteMode && settings.remoteFrame && state.mode.hasRemoteFrame)
    // Bluetooth-fjärrkontroller: anslutna, och om Bluetooth är på (symbolen i självutlösarknappen)
    val btNames by BtRemotes.names.collectAsState()
    val btState by BtRemotes.state.collectAsState()
    var vfHeightPx by remember { mutableIntStateOf(0) }
    val dualLayout = rememberDualLayout()
    val density = LocalDensity.current
    val dualHalfDp = with(density) { (vfHeightPx / 2f).toDp() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Usb.Bg)
    ) {
        // --------------------------- Sökare ---------------------------
        Box(
            (if (fullScreen) Modifier.fillMaxSize() else Modifier
                .align(Alignment.TopCenter)
                .padding(top = vfTop)
                .padding(horizontal = vfSide)
                .fillMaxWidth()
                .aspectRatio(animatedRatio))
                .onSizeChanged {
                    vfHeightPx = it.height
                    viewModel.setViewfinderSize(it.width, it.height)
                }
                // Rundade hörn som i Alif-förslaget (inte i helskärm och 16:9)
                .clip(RoundedCornerShape(if (fullScreen) 0.dp else vfCorner))
        ) {
            // Sökaren ligger alltid på samma plats i vyträdet; i läget Dubbel blir den bakkamerans halva
            AndroidView(
                factory = { previewView },
                modifier = if (dual) Modifier.dualPane(dualLayout, back = true, halfDp = dualHalfDp) else Modifier.fillMaxSize()
            )
            if (dual) {
                DualPanes(
                    layout = dualLayout,
                    frontView = dualView,
                    heightPx = vfHeightPx,
                    swapped = state.dualSwapped,
                    available = state.dualAvailable,
                    onSwap = viewModel::swapDual,
                    onSwipe = { dir ->
                        val st = currentState
                        if (!st.isRecording && st.countdown == 0 && !st.isCapturing) {
                            val i = modes.indexOf(st.mode) + dir
                            if (i in modes.indices) viewModel.setMode(modes[i])
                        }
                    }
                )
            }

            // Slow motion med Camera2: egen sökare ovanpå (CameraX är frånkopplad)
            if (state.mode.isVideo && state.slowEngine == SlowEngine.CAMERA2) {
                SlowMotionPreview(
                    bufferWidth = state.slowWidth,
                    bufferHeight = state.slowHeight,
                    onAvailable = viewModel::onSlowPreviewAvailable,
                    onGone = viewModel::onSlowPreviewGone
                )
            }

            // Pro: fokusmarkering och zebra ovanpå sökaren (samma bildyta, beskärs likadant)
            val assistShown = state.mode == CameraMode.PRO && state.assistActive
            if (assistShown && (settings.focusPeaking || settings.zebra)) {
                AssistOverlay(viewModel.assist)
            }

            // Gester: tryck = fokus, nyp = zoom, svep = byt läge, dra upp/ned efter fokus = exponering
            // (läget Dubbel har egna gester i DualPanes)
            if (!dual) Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        val swipeThreshold = 40.dp.toPx()
                        val evStepPx = 16.dp.toPx()
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var pinch = false
                            var dx = 0f
                            var dy = 0f
                            var evAcc = 0f
                            var evDragging = false
                            var frameDrag = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) {
                                    pinch = true
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1f) {
                                        if (frameShown) viewModel.scaleRemoteFrame(zoom) else viewModel.zoomBy(zoom)
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (!pinch) {
                                    val d = pressed[0].positionChange()
                                    dx += d.x
                                    dy += d.y
                                    val st = currentState
                                    if (frameShown && (frameDrag || abs(dx) > slop || abs(dy) > slop)) {
                                        // Bildrutan flyttas med ett finger
                                        frameDrag = true
                                        if (size.width > 0 && size.height > 0) {
                                            viewModel.moveRemoteFrame(d.x / size.width, d.y / size.height)
                                        }
                                        pressed[0].consume()
                                    } else if (focusActive && st.exposureSupported && st.mode != CameraMode.PRO &&
                                        (evDragging || (abs(dy) > slop && abs(dy) > abs(dx)))
                                    ) {
                                        evDragging = true
                                        evAcc += d.y
                                        var index = currentState.exposureIndex
                                        while (evAcc <= -evStepPx) {
                                            evAcc += evStepPx; index++
                                        }
                                        while (evAcc >= evStepPx) {
                                            evAcc -= evStepPx; index--
                                        }
                                        if (index != currentState.exposureIndex) viewModel.setExposureIndex(index)
                                        focusTouch = System.currentTimeMillis()
                                        pressed[0].consume()
                                    }
                                }
                            }
                            if (!pinch && !evDragging && !frameDrag) {
                                val st = currentState
                                if ((st.remoteBlink > 0 || st.remoteCountdown > 0) && abs(dx) < slop && abs(dy) < slop) {
                                    // Ett tryck under väntetiden eller blinkandet avbryter fjärrbilden
                                    viewModel.cancelRemote()
                                } else if (abs(dx) > swipeThreshold && abs(dx) > abs(dy) * 1.2f) {
                                    if (!st.isRecording && st.countdown == 0) {
                                        val i = modes.indexOf(st.mode) + if (dx < 0) 1 else -1
                                        if (i in modes.indices) viewModel.setMode(modes[i])
                                    }
                                } else if (abs(dx) < slop && abs(dy) < slop) {
                                    viewModel.closeFilterPanel()
                                    focusPos = down.position
                                    focusKey++
                                    focusTouch = System.currentTimeMillis()
                                    if (st.exposureIndex != 0 && st.mode != CameraMode.PRO) viewModel.setExposureIndex(0)
                                    viewModel.focusAt(down.position.x, down.position.y)
                                }
                            }
                        }
                    }
            )

            GridOverlay(settings.grid)
            if (settings.levelIndicator) LevelIndicator(orientation.tilt, orientation.quantized)

            // Vattenstämpeln där den hamnar på fotot (inte i video, Skanna, dubbelvideo eller bara RAW)
            val watermarkShown = settings.watermark && settings.photoFormat != PhotoFormat.RAW && when (state.mode) {
                CameraMode.VIDEO, CameraMode.SCAN, CameraMode.PANORAMA -> false
                CameraMode.DUAL -> !state.dualVideo && state.dualAvailable == true
                else -> true
            }
            if (watermarkShown) {
                WatermarkOverlay(settings.watermarkText, settings.watermarkDetails, orientation.quantized)
            }

            // Panorama: guldlinje med prick, det som sytts ihop hittills och en uppmaning
            if (pano) {
                val panoPreview by viewModel.panoPreview.collectAsStateWithLifecycle()
                PanoramaOverlay(
                    active = state.panoActive,
                    merging = state.panoMerging,
                    status = state.panoStatus,
                    preview = panoPreview,
                    verticalFovDeg = state.panoVfov
                )
            }

            FocusRing(
                position = focusPos,
                key = focusKey,
                exposureFraction = if (state.exposureSupported && state.exposureMax > state.exposureMin && state.mode != CameraMode.PRO) {
                    (state.exposureIndex - state.exposureMin).toFloat() / (state.exposureMax - state.exposureMin)
                } else null,
                evLabel = if (state.exposureIndex != 0) formatEv(state.exposureIndex, state.exposureStep) else null,
                rotation = iconRotation
            )

            CountdownOverlay(maxOf(state.countdown, state.remoteCountdown), iconRotation)

            // Fjärrutlösaren: bildrutan, uppmaningen, väntetiden och blinken (inte under en inspelning)
            if (remoteMode && !state.isRecording) {
                RemoteOverlay(
                    state = state,
                    frameShown = settings.remoteFrame && state.mode.hasRemoteFrame,
                    topPadding = overlayTop,
                    btNames = btNames,
                    btState = btState
                )
            }

            // Läget Dubbel: en kort stund visas hur man byter plats
            var dualHint by remember { mutableStateOf(false) }
            LaunchedEffect(dual, state.dualAvailable) {
                if (dual && state.dualAvailable == true) {
                    dualHint = true
                    delay(3500)
                }
                dualHint = false
            }
            DualHint(
                visible = dualHint,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .zIndex(5f)
            )

            // Pro: histogram uppe till höger
            if (assistShown && settings.histogram) {
                HistogramBox(
                    viewModel.assist,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = overlayTop)
                        .padding(12.dp)
                )
            }

            // Skanna: guldrutor runt koderna, papperets kanter och en kort uppmaning
            if (state.mode == CameraMode.SCAN) {
                ScanOverlayFrom(viewModel.scanFrame)
                if (state.scanCode == null) {
                    InfoPill(
                        stringResource(if (state.scanKind == ScanKind.CODE) R.string.scan_hint_code else R.string.scan_hint_doc),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = overlayTop + 12.dp)
                    )
                }
            }

            val filterShown = liveFilterOn || (state.mode.isVideo && state.filter.isActive && state.videoFilterOn)
            if (filterShown && !state.filterPanelOpen && !state.isRecording) {
                FilterBadge(
                    filter = state.filter,
                    onClick = viewModel::toggleFilterPanel,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = overlayTop)
                        .padding(12.dp)
                )
            }

            // HDR i Foto: förloppet medan exponeringarna tas och läggs ihop
            if (state.mode == CameraMode.PHOTO && state.stackAvailable && state.isCapturing) {
                HdrStatus(
                    state = state,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = overlayTop + 12.dp)
                )
            }

            // Nattläget: antal bilder (handen/stativ), förlopp och "Lägger ihop bilderna…"
            if (state.mode == CameraMode.NIGHT) {
                NightStatus(
                    state = state,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = overlayTop + 12.dp)
                )
            }

            AnimatedVisibility(
                visible = state.message != null,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = overlayTop + 52.dp)
            ) {
                val msg = state.message
                if (msg != null) {
                    val arg = state.messageArg
                    InfoPill(if (arg != null) stringResource(msg, arg) else stringResource(msg))
                }
            }

            // Efter en uppdatering (som i Alif): "SNC Camera är uppdaterad till …" – tryck för att stänga
            if (updatedTo != null) {
                LaunchedEffect(updatedTo) {
                    delay(8000)
                    onDismissUpdated()
                }
            }
            AnimatedVisibility(
                visible = updatedTo != null,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = overlayTop + 12.dp, start = 16.dp, end = 16.dp)
            ) {
                UpdatedBanner(version = updatedTo ?: "", onClick = onDismissUpdated)
            }

            // Svart blink när bilden tas
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = blink.value }
                    .background(Color.Black)
            )
        }

        // Helskärm och 16:9: knapparna ligger i glas ovanpå bilden, med en lätt skugga i över- och nederkant
        if (overPhoto) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(Brush.verticalGradient(0f to Usb.Bg.copy(alpha = 0.45f), 1f to Color.Transparent))
            )
        }

        CompositionLocalProvider(LocalOverPhoto provides overPhoto) {
        // --------------------------- Övre fältet ---------------------------
        TopBar(
            state = state,
            flash = settings.flash,
            timer = settings.timer,
            remoteKind = settings.remoteKind,
            btState = btState,
            hdr = settings.hdr,
            grid = settings.grid,
            aspectLabel = if (settings.aspect == AspectOption.FULL) stringResource(R.string.aspect_full_short) else settings.aspect.label,
            videoQualityLabel = settings.videoQuality.label,
            videoFps = settings.videoFps,
            onFps = viewModel::cycleFps,
            rotation = iconRotation,
            onFlash = { if (state.mode.isVideo || state.mode == CameraMode.SCAN) viewModel.toggleTorch() else viewModel.cycleFlash() },
            onHdr = viewModel::toggleHdr,
            onTimer = viewModel::cycleTimer,
            onAspect = viewModel::cycleAspect,
            onGrid = viewModel::cycleGrid,
            onVideoQuality = viewModel::cycleVideoQuality,
            onSettings = onOpenSettings,
            filterActive = state.filter.isActive,
            onFilter = viewModel::toggleFilterPanel,
            updateAvailable = settings.latestKnownVersion.isNotBlank() && UpdateManager.isNewer(settings.latestKnownVersion),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
        )

        // --------------------------- Nedre fältet ---------------------------
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    if (overPhoto) {
                        // Helskärm och 16:9: bilden syns ända ned, bara en lätt skugga
                        Brush.verticalGradient(0f to Color.Transparent, 1f to Usb.Bg.copy(alpha = 0.35f))
                    } else {
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.25f to Usb.Bg.copy(alpha = 0.6f),
                            1f to Usb.Bg
                        )
                    }
                )
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.filterPanelOpen && !state.isRecording) {
                FilterPanel(
                    filter = state.filter,
                    onPreset = viewModel::setFilterPreset,
                    onChannel = viewModel::setFilterChannel,
                    onReset = viewModel::resetFilter,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            } else if (state.mode == CameraMode.PRO && !state.isRecording) {
                ProPanel(
                    state = state,
                    rotation = iconRotation,
                    onSelect = viewModel::selectProControl,
                    onPro = viewModel::updatePro,
                    onExposure = viewModel::setExposureIndex,
                    modifier = Modifier.padding(bottom = 8.dp),
                    assist = AssistOptions(settings.histogram, settings.focusPeaking, settings.zebra, mirror = false),
                    onAssist = viewModel::toggleAssist
                )
            }

            // Nattläget: Natt, Ljusspår eller Silkesvatten (och exponeringstid)
            if (state.mode == CameraMode.NIGHT && state.stackAvailable && !state.filterPanelOpen) {
                NightStylePicker(
                    style = state.nightStyle,
                    seconds = state.exposureSeconds,
                    enabled = !state.isCapturing && state.countdown == 0,
                    onStyle = viewModel::setNightStyle,
                    onSeconds = viewModel::setExposureSeconds,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Videoläget: Video, Slow motion eller Tidsförlopp
            if (state.mode.isVideo && !state.isRecording && !state.filterPanelOpen) {
                VideoStylePicker(
                    state = state,
                    onStyle = viewModel::setVideoStyle,
                    onFps = viewModel::setSlowFps,
                    onInterval = viewModel::setTimelapseInterval,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Skanna: QR-kod eller Dokument, kortet för koden, sidorna och den sparade PDF:en
            if (state.mode == CameraMode.SCAN && !state.filterPanelOpen) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val code = state.scanCode
                    val pdf = state.lastPdf
                    if (state.scanKind == ScanKind.CODE && code != null) {
                        CodeCard(code, onClose = viewModel::dismissCode)
                    } else if (state.scanKind == ScanKind.DOCUMENT && pdf != null) {
                        PdfSavedCard(pdf, state.lastPdfPages, onClose = viewModel::dismissPdf)
                    }
                    if (state.scanKind == ScanKind.DOCUMENT && (state.docPages > 0 || state.docBusy)) {
                        DocPagesBar(
                            pages = state.docPages,
                            busy = state.docBusy,
                            onSave = viewModel::saveDocumentPdf,
                            onDiscard = viewModel::discardDocumentPages
                        )
                    }
                    GlassChipRow {
                        ScanKind.entries.forEach { k ->
                            GlassChip(stringResource(k.label), selected = k == state.scanKind, enabled = !state.isCapturing) {
                                viewModel.setScanKind(k)
                            }
                        }
                    }
                }
            }

            // Läget Dubbel: Foto eller Video
            if (dual && state.dualAvailable == true && !state.isRecording && !state.filterPanelOpen) {
                Box(Modifier.padding(bottom = 8.dp)) {
                    GlassChipRow {
                        val enabled = !state.isCapturing && state.countdown == 0
                        GlassChip(stringResource(R.string.dual_photo), selected = !state.dualVideo, enabled = enabled) {
                            viewModel.setDualVideo(false)
                        }
                        GlassChip(stringResource(R.string.dual_video), selected = state.dualVideo, enabled = enabled) {
                            viewModel.setDualVideo(true)
                        }
                    }
                }
            }

            // Visar en stund vilken lins som tog över när man zoomar (t.ex. "Tele · 47 mm")
            var showLens by remember { mutableStateOf(false) }
            LaunchedEffect(state.lensChangeTick) {
                if (state.lensChangeTick != 0L) {
                    showLens = true
                    delay(1800)
                    showLens = false
                }
            }
            val lens = state.activeLens
            AnimatedVisibility(
                visible = showLens && lens != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                if (lens != null) LensPill(lens, iconRotation, Modifier.padding(bottom = 8.dp))
            }

            // Ingen zoom i slow motion med Camera2 (egen session utan CameraX) och i läget Dubbel
            if (!dual && !pano && !(state.mode.isVideo && state.slowEngine == SlowEngine.CAMERA2)) {
                ZoomChips(
                    zoom = state.zoomRatio,
                    minZoom = state.minZoom,
                    maxZoom = state.maxZoom,
                    rotation = iconRotation,
                    onZoom = viewModel::setZoom,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            if (state.isRecording || state.panoActive) {
                Spacer(Modifier.height(44.dp))
            } else {
                ModeSelector(
                    modes = modes,
                    selected = state.mode,
                    enabled = state.countdown == 0,
                    onSelect = viewModel::setMode
                )
            }

            Spacer(Modifier.height(14.dp))

            val shutterRowShape = RoundedCornerShape(36.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (overPhoto) {
                            // Helskärm och 16:9: avtryckarraden i en glaspanel ovanpå bilden
                            Modifier
                                .padding(horizontal = 16.dp)
                                .clip(shutterRowShape)
                                .background(Glass)
                                .border(1.dp, GlassLine, shutterRowShape)
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        } else {
                            Modifier.padding(horizontal = 36.dp)
                        }
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    if (state.isRecording) {
                        // Paus bara i vanlig video (inte i dubbelvideo)
                        if (state.videoStyle == VideoStyle.NORMAL && !dual) PauseButton(state.isPaused, viewModel::togglePause)
                    } else {
                        GalleryThumbnail(
                            bitmap = state.lastThumbnail,
                            isVideo = state.lastIsVideo,
                            rotation = iconRotation,
                            onClick = { onOpenGallery(state.lastUri) }
                        )
                        if (state.isCapturing && (state.mode == CameraMode.PORTRAIT || state.stackMerging)) {
                            CircularProgressIndicator(
                                color = Usb.Gold,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(56.dp)
                            )
                        }
                    }
                }

                // Skanna QR: koderna läses av sig själva – ingen avtryckare
                if (state.mode == CameraMode.SCAN && state.scanKind == ScanKind.CODE) Spacer(Modifier.size(84.dp)) else ShutterButton(
                    isVideo = state.mode.isVideo || (dual && state.dualVideo) || pano,
                    isRecording = state.isRecording || state.panoActive,
                    isBusy = state.isCapturing,
                    countdown = state.countdown,
                    onClick = viewModel::onShutter,
                    burstCount = state.burstCount,
                    // Håll in för serietagning (Foto och Pro)
                    onBurstStart = if (state.burstAvailable) viewModel::startBurst else null,
                    onBurstEnd = viewModel::stopBurst
                )

                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    if (dual) {
                        // Läget Dubbel: byt plats på halvorna
                        GoldSquareButton(
                            icon = Icons.Rounded.SwapVert,
                            contentDescription = stringResource(R.string.cd_swap_dual),
                            onClick = viewModel::swapDual,
                            rotation = iconRotation,
                            enabled = state.dualAvailable == true && !state.isCapturing
                        )
                    } else {
                        SwitchLensButton(
                            rotation = iconRotation,
                            enabled = !state.isRecording && !pano && state.hasFrontCamera && state.hasBackCamera,
                            onClick = viewModel::switchLens
                        )
                    }
                }
            }
        }
        } // CompositionLocalProvider (glas i helskärm)

        // Skärmblixt
        if (state.screenFlash) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.White)
            )
        }

        // Dokument: justera hörnen och välj utseende innan sidan läggs till
        val docEdit by viewModel.docEdit.collectAsStateWithLifecycle()
        docEdit?.let { edit ->
            BackHandler(onBack = viewModel::retakeDocument)
            DocumentEditor(
                bitmap = edit.bitmap,
                initialQuad = edit.quad,
                onRetake = viewModel::retakeDocument,
                onAdd = viewModel::addDocumentPage
            )
        }
    }
}

@Composable
private fun TopBar(
    state: CameraUiState,
    flash: FlashOption,
    timer: TimerOption,
    remoteKind: RemoteKind,
    btState: BtState,
    hdr: Boolean,
    grid: GridOption,
    aspectLabel: String,
    videoQualityLabel: String,
    videoFps: Int,
    onFps: () -> Unit,
    rotation: Float,
    onFlash: () -> Unit,
    onHdr: () -> Unit,
    onTimer: () -> Unit,
    onAspect: () -> Unit,
    onGrid: () -> Unit,
    onVideoQuality: () -> Unit,
    onSettings: () -> Unit,
    filterActive: Boolean,
    onFilter: () -> Unit,
    updateAvailable: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        if (state.isRecording) {
            // Slow motion och tidsförlopp: verklig tid → filmens längd
            RecordingTimer(
                state.recordingMs,
                state.isPaused,
                extra = if (state.mode.isVideo && state.videoStyle != VideoStyle.NORMAL) "→ ${formatClip(state.recordingOutputMs)}" else null
            )
            return@Box
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val mode = state.mode
            // Video har fler knappar (kvalitet, fps, filter) – lite mindre runda knappar så att allt får plats
            val iconSize = if (mode.isVideo) 40.dp else 44.dp
            val flashUsable = state.lensFront || state.hasFlashUnit
            // Blixt / ficklampa
            // Ingen blixt i nattläget eller när HDR läggs ihop i appen (flera bilder)
            val stackedHdr = mode == CameraMode.PHOTO && hdr && state.stackAvailable
            if (mode != CameraMode.NIGHT && mode != CameraMode.PANORAMA && flashUsable && !stackedHdr) {
                if (mode.isVideo || mode == CameraMode.SCAN) {
                    // Video och Skanna: ficklampa
                    GlassIconButton(
                        size = iconSize,
                        icon = if (state.torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = stringResource(R.string.cd_torch),
                        onClick = onFlash,
                        rotation = rotation,
                        tint = if (state.torchOn) CameraYellow else Usb.Text,
                        enabled = !state.lensFront
                    )
                } else {
                    GlassIconButton(
                        size = iconSize,
                        icon = when (flash) {
                            FlashOption.OFF -> Icons.Rounded.FlashOff
                            FlashOption.AUTO -> Icons.Rounded.FlashAuto
                            FlashOption.ON -> Icons.Rounded.FlashOn
                        },
                        contentDescription = stringResource(R.string.cd_flash),
                        onClick = onFlash,
                        rotation = rotation,
                        tint = if (flash == FlashOption.ON) CameraYellow else Usb.Text
                    )
                }
            } else {
                Spacer(Modifier.size(iconSize))
            }

            // HDR: tillverkarens om den finns, annars appens egen (3–5 exponeringar läggs ihop)
            if (mode == CameraMode.PHOTO) {
                GlassIconButton(
                    size = iconSize,
                    icon = if (hdr) Icons.Rounded.HdrOn else Icons.Rounded.HdrOff,
                    contentDescription = stringResource(R.string.cd_hdr),
                    onClick = onHdr,
                    rotation = rotation,
                    tint = if (hdr) CameraYellow else Usb.Text
                )
            }

            // Ingen självutlösare i Skanna och Panorama
            // Fjärr (fjärrutlösaren) är steget efter 10 s i fotolägena
            if (mode != CameraMode.SCAN && mode != CameraMode.PANORAMA) {
                val remote = timer == TimerOption.REMOTE && mode.hasRemote
                val off = timer == TimerOption.OFF || (timer == TimerOption.REMOTE && !mode.hasRemote)
                // Fjärr: IR = fjärrkontrollen i guld; BT = Bluetooth-tecknet, guld när en fjärr är ansluten,
                // grått när Bluetooth är av eller ingen fjärr hittas
                val bt = remote && remoteKind == RemoteKind.BT
                val btReady = bt && btState == BtState.CONNECTED
                val timerState = when {
                    !remote -> null
                    !bt -> stringResource(R.string.remote_kind_ir)
                    btState == BtState.OFF -> stringResource(R.string.remote_bt_off_short)
                    btState == BtState.NONE -> stringResource(R.string.remote_bt_none_short)
                    else -> stringResource(R.string.remote_kind_bt)
                }
                GlassIconButton(
                    size = iconSize,
                    icon = when {
                        bt && btState == BtState.OFF -> Icons.Rounded.BluetoothDisabled
                        bt && btState == BtState.NONE -> Icons.Rounded.Bluetooth
                        bt -> Icons.Rounded.BluetoothConnected
                        remote -> Icons.Rounded.SettingsRemote
                        off -> Icons.Rounded.TimerOff
                        else -> Icons.Rounded.Timer
                    },
                    contentDescription = stringResource(R.string.cd_timer),
                    onClick = onTimer,
                    modifier = if (timerState != null) Modifier.semantics { stateDescription = timerState } else Modifier,
                    rotation = rotation,
                    tint = when {
                        bt && !btReady -> Usb.Muted
                        off -> Usb.Text
                        else -> CameraYellow
                    },
                    badge = if (off || remote) null else "${timer.seconds}s"
                )
            }

            if (mode.isVideo) {
                // Slow motion har sin egen upplösning och bildfrekvens; tidsförlopp tas i 30 fps
                if (state.videoStyle != VideoStyle.SLOW_MOTION) {
                    GlassTextButton(
                        text = videoQualityLabel,
                        contentDescription = stringResource(R.string.cd_video_quality),
                        onClick = onVideoQuality,
                        rotation = rotation
                    )
                }
                if (state.videoStyle == VideoStyle.NORMAL) {
                    GlassTextButton(
                        text = "$videoFps fps",
                        contentDescription = stringResource(R.string.cd_fps),
                        onClick = onFps,
                        rotation = rotation
                    )
                }
            } else if (mode == CameraMode.PHOTO || mode == CameraMode.PRO) {
                GlassTextButton(
                    text = aspectLabel,
                    contentDescription = stringResource(R.string.cd_aspect),
                    onClick = onAspect,
                    rotation = rotation
                )
            }

            // Live-filter (alla lägen utom Skanna – i video läggs det på filmen med OpenGL)
            if (mode != CameraMode.SCAN) GlassIconButton(
                size = iconSize,
                icon = Icons.Rounded.PhotoFilter,
                contentDescription = stringResource(R.string.cd_filter),
                onClick = onFilter,
                rotation = rotation,
                tint = if (filterActive || state.filterPanelOpen) CameraYellow else Usb.Text,
                dot = filterActive
            )

            GlassIconButton(
                size = iconSize,
                icon = if (grid == GridOption.OFF) Icons.Rounded.GridOff else Icons.Rounded.GridOn,
                contentDescription = stringResource(R.string.cd_grid),
                onClick = onGrid,
                rotation = rotation,
                tint = if (grid == GridOption.OFF) Usb.Text else CameraYellow
            )

            GlassIconButton(
                size = iconSize,
                icon = Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.cd_settings),
                onClick = onSettings,
                rotation = rotation,
                dot = updateAvailable,
                glow = updateAvailable
            )
        }
    }
}

/** Kortet efter en uppdatering: mint bock, "SNC Camera är uppdaterad till …" och "Allt ditt finns kvar". */
@Composable
private fun UpdatedBanner(version: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(GlassStrong)
            .border(1.dp, Usb.Teal.copy(alpha = 0.5f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Usb.Teal.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = Usb.Teal, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.size(12.dp))
        Column {
            Text(stringResource(R.string.updated_title, version), color = Usb.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.updated_sub), color = Usb.Muted, fontSize = 13.sp)
        }
    }
}
