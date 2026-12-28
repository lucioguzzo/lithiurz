package com.lucio.guzzobot.ui.settings

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import com.lucio.guzzobot.data.guide.NexusInvite
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lucio.guzzobot.R
import com.lucio.guzzobot.data.usage.Money
import com.lucio.guzzobot.data.guide.NexusLog
import com.lucio.guzzobot.data.guide.NexusMode
import com.lucio.guzzobot.data.guide.NexusPace
import com.lucio.guzzobot.data.model.ModelSpeed
import com.lucio.guzzobot.service.guide.NexusEntry
import com.lucio.guzzobot.service.guide.NexusHands
import com.lucio.guzzobot.service.guide.ShizukuUnlock
import com.lucio.guzzobot.data.guide.RouteBook
import com.lucio.guzzobot.service.guide.HandsKeeper
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import com.lucio.guzzobot.service.guide.ScreenGuideService
import com.lucio.guzzobot.service.guide.WakeWordService
import com.lucio.guzzobot.ui.chat.ChatViewModel
import com.lucio.guzzobot.ui.components.GBotMark

/**
 * La scheda di NEXUS, l'agente sullo schermo: cosa fa, cosa vede, chi paga,
 * come deve lavorare, e i consensi che Android chiede (sovrapposizione,
 * microfono, accessibilità per agire, schermo all'avvio).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(
    viewModel: ChatViewModel,
    onBack: () -> Unit,
    /** NEXUS come app a sé: niente freccia indietro, e in più i provider con le chiavi. */
    standalone: Boolean = false,
    onOpenProvider: (String) -> Unit = {},
    /** Un invito arrivato con un link o un messaggio condiviso: si chiede se accettarlo. */
    incomingInvite: String? = null,
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val running by ScreenGuideService.isRunning.collectAsStateWithLifecycle()
    var overlayOk by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var micOk by remember { mutableStateOf(micGranted(context)) }
    var handsOk by remember { mutableStateOf(NexusHands.isEnabled(context)) }
    var assistant by remember { mutableStateOf(isAssistant(context)) }
    var keeperOk by remember { mutableStateOf(HandsKeeper.canRestore(context)) }
    var shizuku by remember { mutableStateOf(ShizukuUnlock.state(context)) }
    var unlocking by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Shizuku che si avvia, si ferma o risponde alla richiesta di permesso.
    DisposableEffect(Unit) {
        val refresh = { shizuku = ShizukuUnlock.state(context) }
        val onPermission = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }
        val onBinder = Shizuku.OnBinderReceivedListener { refresh() }
        val onDead = Shizuku.OnBinderDeadListener { refresh() }
        runCatching {
            Shizuku.addRequestPermissionResultListener(onPermission)
            Shizuku.addBinderReceivedListenerSticky(onBinder)
            Shizuku.addBinderDeadListener(onDead)
        }
        onDispose {
            runCatching {
                Shizuku.removeRequestPermissionResultListener(onPermission)
                Shizuku.removeBinderReceivedListener(onBinder)
                Shizuku.removeBinderDeadListener(onDead)
            }
        }
    }

    // Al ritorno dalle impostazioni di sistema si rilegge cosa è stato concesso.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayOk = Settings.canDrawOverlays(context)
                micOk = micGranted(context)
                handsOk = HandsKeeper.restore(context)
                keeperOk = HandsKeeper.canRestore(context)
                assistant = isAssistant(context)
                shizuku = ShizukuUnlock.state(context)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micOk = it }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val askScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenGuideService.start(context, result.resultCode, data)
            // Si torna alla schermata di prima: NEXUS serve sopra le altre app.
            context.activity()?.moveTaskToBack(true)
        } else {
            Toast.makeText(context, R.string.guide_denied, Toast.LENGTH_LONG).show()
        }
    }

    val candidates = remember(settings) { viewModel.guideCandidates() }
    val chosen = remember(settings) { viewModel.guideModel() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    if (!standalone) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                        }
                    }
                },
                title = { Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleMedium) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 36.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (standalone) {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_nexus_foreground),
                        contentDescription = null,
                        modifier = Modifier
                            .size(96.dp)
                            .clip(RoundedCornerShape(28.dp))
                            .background(androidx.compose.ui.res.colorResource(R.color.nexus_icon_background)),
                    )
                } else {
                    GBotMark(size = 88.dp)
                }
                Text(
                    text = stringResource(R.string.guide_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
            listOf(R.string.guide_how_1, R.string.nexus_how_quick, R.string.guide_how_2, R.string.guide_how_3).forEachIndexed { i, res ->
                Text(
                    text = "${i + 1}.  " + stringResource(res),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = if (i == 0) 18.dp else 8.dp),
                )
            }

            Text(
                text = stringResource(R.string.guide_perm_overlay),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 24.dp),
            )
            PermissionLine(
                why = stringResource(R.string.guide_perm_overlay_why),
                granted = overlayOk,
                onGrant = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)),
                    )
                },
            )
            Text(
                text = stringResource(R.string.guide_perm_mic),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 14.dp),
            )
            PermissionLine(
                why = stringResource(R.string.guide_perm_mic_why),
                granted = micOk,
                onGrant = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
            )

            Text(
                text = stringResource(R.string.nexus_perm_hands),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 14.dp),
            )
            PermissionLine(
                why = stringResource(R.string.nexus_perm_hands_why),
                granted = handsOk,
                onGrant = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            )
            if (!handsOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Le app installate fuori dal Play Store devono prima sbloccare le «impostazioni con limitazioni».
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        text = stringResource(R.string.nexus_perm_restricted),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)),
                            )
                        },
                    ) { Text(stringResource(R.string.nexus_open_app_info)) }
                }
            }
            if (handsOk) {
                Text(
                    text = stringResource(if (keeperOk) R.string.nexus_keeper_on else R.string.nexus_keeper_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (keeperOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (!handsOk || !keeperOk) {
                ShizukuPanel(
                    state = shizuku,
                    busy = unlocking,
                    error = unlockError,
                    onInstall = {
                        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + ShizukuUnlock.SHIZUKU_PACKAGE))
                        val web = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/details?id=" + ShizukuUnlock.SHIZUKU_PACKAGE),
                        )
                        runCatching { context.startActivity(market) }.onFailure { runCatching { context.startActivity(web) } }
                    },
                    onOpen = {
                        context.packageManager.getLaunchIntentForPackage(ShizukuUnlock.SHIZUKU_PACKAGE)
                            ?.let { runCatching { context.startActivity(it) } }
                    },
                    onAllow = { ShizukuUnlock.requestPermission() },
                    onUnlock = {
                        unlocking = true
                        unlockError = null
                        scope.launch {
                            val result = ShizukuUnlock.unlock(context)
                            unlocking = false
                            handsOk = NexusHands.isEnabled(context)
                            keeperOk = HandsKeeper.canRestore(context)
                            result.onSuccess {
                                Toast.makeText(context, R.string.nexus_shizuku_done, Toast.LENGTH_LONG).show()
                            }.onFailure { unlockError = it.message ?: it.javaClass.simpleName }
                        }
                    },
                )
            }

            Text(
                text = stringResource(R.string.nexus_mode),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 24.dp),
            )
            val mode = NexusMode.of(settings.nexusMode)
            listOf(
                Triple(NexusMode.GUIDE, R.string.nexus_mode_guide, R.string.nexus_mode_guide_why),
                Triple(NexusMode.ASK, R.string.nexus_mode_ask, R.string.nexus_mode_ask_why),
                Triple(NexusMode.AUTO, R.string.nexus_mode_auto, R.string.nexus_mode_auto_why),
            ).forEach { (option, title, why) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setNexusMode(option.key) }
                        .padding(vertical = 2.dp),
                ) {
                    RadioButton(selected = mode == option, onClick = { viewModel.setNexusMode(option.key) })
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = stringResource(why),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (mode == NexusMode.AUTO) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 12.dp, top = 6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.nexus_countdown), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = stringResource(R.string.nexus_countdown_why),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.nexusCountdown, onCheckedChange = { viewModel.setNexusCountdown(it) })
                }
            }
            if (mode.acts) {
                Text(
                    text = stringResource(R.string.nexus_pace),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 18.dp),
                )
                Text(
                    text = stringResource(R.string.nexus_pace_why),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val pace = NexusPace.of(settings.nexusPace)
                listOf(
                    Triple(NexusPace.FAST, R.string.nexus_pace_fast, R.string.nexus_pace_fast_why),
                    Triple(NexusPace.NORMAL, R.string.nexus_pace_normal, R.string.nexus_pace_normal_why),
                    Triple(NexusPace.SLOW, R.string.nexus_pace_slow, R.string.nexus_pace_slow_why),
                ).forEach { (option, title, why) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setNexusPace(option.key) }
                            .padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = pace == option, onClick = { viewModel.setNexusPace(option.key) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = stringResource(why),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                // Le opzioni per la velocità: ragionamento, turni senza immagine, strade ricordate.
                Text(
                    text = stringResource(R.string.nexus_speed_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 18.dp),
                )
                SpeedSwitch(
                    title = R.string.nexus_quick_thinking,
                    why = R.string.nexus_quick_thinking_why,
                    checked = settings.nexusQuickThinking,
                    onChange = viewModel::setNexusQuickThinking,
                )
                SpeedSwitch(
                    title = R.string.nexus_text_turns,
                    why = R.string.nexus_text_turns_why,
                    checked = settings.nexusTextTurns,
                    onChange = viewModel::setNexusTextTurns,
                )
                SpeedSwitch(
                    title = R.string.nexus_routes,
                    why = R.string.nexus_routes_why,
                    checked = settings.nexusRoutes,
                    onChange = viewModel::setNexusRoutes,
                )
                var routes by remember { mutableStateOf(RouteBook.get(context).count) }
                if (routes > 0) {
                    TextButton(
                        onClick = {
                            RouteBook.get(context).clear()
                            routes = 0
                        },
                    ) { Text(stringResource(R.string.nexus_routes_forget, routes)) }
                }
            }
            if (mode.acts && !handsOk) {
                Text(
                    text = stringResource(R.string.nexus_mode_needs_hands),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 18.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.nexus_speak), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = stringResource(R.string.nexus_speak_why),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.nexusSpeak, onCheckedChange = { viewModel.setNexusSpeak(it) })
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 14.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.nexus_listen), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = stringResource(R.string.nexus_listen_why),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.nexusListen, onCheckedChange = { viewModel.setNexusListen(it) })
            }

            // Chiamarlo con la voce: da Google, dal tasto dell'assistente, o con la parola «Nexus».
            Text(
                text = stringResource(R.string.nexus_voice_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 24.dp),
            )
            Text(
                text = stringResource(R.string.nexus_voice_google),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (assistant) {
                Text(
                    text = stringResource(R.string.nexus_assistant_ok),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else {
                OutlinedButton(
                    onClick = { openAssistantSettings(context) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(stringResource(R.string.nexus_assistant_button)) }
                Text(
                    text = stringResource(R.string.nexus_assistant_why),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val wakeState by WakeWordService.status.collectAsStateWithLifecycle()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 14.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.nexus_wake), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = stringResource(R.string.nexus_wake_why),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.nexusWake,
                    enabled = overlayOk && micOk,
                    onCheckedChange = { on ->
                        viewModel.setNexusWake(on)
                        if (on) WakeWordService.start(context) else WakeWordService.stop(context)
                    },
                )
            }
            if (!overlayOk || !micOk) {
                Text(
                    text = stringResource(R.string.nexus_wake_needs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (wakeState == WakeWordService.State.UNSUPPORTED) {
                Text(
                    text = stringResource(R.string.nexus_wake_unsupported),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (settings.nexusWake) {
                listOf(
                    "low" to R.string.nexus_wake_low,
                    "normal" to R.string.nexus_wake_normal,
                    "high" to R.string.nexus_wake_high,
                ).forEach { (key, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.setNexusWakeSensitivity(key)
                                restartWake(context)
                            }
                            .padding(start = 12.dp),
                    ) {
                        RadioButton(
                            selected = settings.nexusWakeSensitivity == key,
                            onClick = {
                                viewModel.setNexusWakeSensitivity(key)
                                restartWake(context)
                            },
                        )
                        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) { Text(stringResource(R.string.nexus_wake_battery)) }
                Text(
                    text = stringResource(R.string.nexus_wake_battery_why),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (standalone) ModelAccess(viewModel = viewModel, onOpenProvider = onOpenProvider, incomingInvite = incomingInvite)
            Text(
                text = stringResource(R.string.guide_model),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 24.dp),
            )
            Text(
                text = stringResource(R.string.guide_model_speed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (candidates.isEmpty()) {
                Text(
                    text = stringResource(R.string.guide_model_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            candidates.forEach { ref ->
                val cost = remember(ref) { viewModel.guideCost(ref) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setGuideRef(ref) }
                        .padding(vertical = 2.dp),
                ) {
                    RadioButton(selected = ref == chosen, onClick = { viewModel.setGuideRef(ref) })
                    Column(modifier = Modifier.weight(1f)) {
                        Text(ref.model, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = viewModel.providerLabel(ref.providerId) + " · " +
                                stringResource(R.string.guide_model_cost, Money.format(cost)) +
                                when (ModelSpeed.of(ref.model)) {
                                    ModelSpeed.FAST -> " · " + stringResource(R.string.guide_model_fast)
                                    ModelSpeed.SLOW -> " · " + stringResource(R.string.guide_model_slow)
                                    null -> ""
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 18.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.guide_auto_next), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = stringResource(R.string.guide_auto_next_why),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.guideAutoNext, onCheckedChange = { viewModel.setGuideAutoNext(it) })
            }

            if (running) {
                Text(
                    text = stringResource(R.string.guide_is_running),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 24.dp),
                )
                OutlinedButton(
                    onClick = { ScreenGuideService.stop(context) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                ) { Text(stringResource(R.string.guide_stop_now)) }
            } else {
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        // Con le mani attive le foto le scatta l'accessibilità: niente richiesta di condivisione.
                        if (NexusHands.canShoot) {
                            ScreenGuideService.startWithHands(context)
                        } else {
                            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            askScreen.launch(manager.createScreenCaptureIntent())
                        }
                    },
                    enabled = overlayOk && chosen != null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                ) { Text(stringResource(R.string.guide_start)) }
            }

            Anywhere(handsOk = handsOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)

            InviteFriend(viewModel = viewModel)

            StepLog()
        }
    }
}

/**
 * Nell'app NEXUS a sé: come dargli un modello. Il modo più semplice è entrare
 * con OpenRouter (un tocco, la chiave arriva da sola); sotto, i provider con la
 * loro chiave, per chi ne ha già una (Google, OpenAI, DeepSeek…).
 */
@Composable
private fun ModelAccess(viewModel: ChatViewModel, onOpenProvider: (String) -> Unit, incomingInvite: String?) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // L'invito da accettare: quello arrivato col link, o quello incollato col pulsante.
    var invite by remember(incomingInvite) { mutableStateOf(NexusInvite.read(incomingInvite)) }
    invite?.let { pending ->
        AlertDialog(
            onDismissRequest = { invite = null },
            title = { Text(stringResource(R.string.nexus_invite_received_title)) },
            text = {
                Text(
                    if (pending.from.isNotBlank()) {
                        stringResource(R.string.nexus_invite_received, pending.from)
                    } else {
                        stringResource(R.string.nexus_invite_received_anon)
                    },
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.acceptInvite(pending)
                    invite = null
                }) { Text(stringResource(R.string.nexus_invite_accept)) }
            },
            dismissButton = { TextButton(onClick = { invite = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Text(
        text = stringResource(R.string.nexus_access_title),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 24.dp),
    )
    Text(
        text = stringResource(R.string.nexus_access_why),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gifter = settings.nexusInviteFrom.takeIf { it.isNotBlank() && viewModel.apiKey("openrouter").isNotBlank() }
    if (gifter != null) {
        Text(
            text = if (gifter == "?") stringResource(R.string.nexus_invite_active_anon) else stringResource(R.string.nexus_invite_active, gifter),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 10.dp),
        )
    } else {
        OutlinedButton(
            onClick = {
                val found = NexusInvite.read(clipboardContents(context))
                if (found != null) invite = found else Toast.makeText(context, R.string.nexus_invite_none, Toast.LENGTH_LONG).show()
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
        ) { Text(stringResource(R.string.nexus_invite_have)) }
        OpenRouterLoginCard(viewModel = viewModel, modifier = Modifier.padding(top = 10.dp))
    }
    settings.providers.forEach { provider ->
        val key = viewModel.apiKey(provider.id)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenProvider(provider.id) }
                .padding(vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(provider.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = if (key.isNotBlank()) "•••• " + key.takeLast(4) else stringResource(R.string.api_key) + ": —",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    TextButton(onClick = { onOpenProvider("new") }) { Text(stringResource(R.string.add_provider)) }
}

/**
 * «Invita un amico»: un link (e un QR) con una chiave OpenRouter a parte e il
 * proprio nome. La chiave resta su questo telefono, nel deposito cifrato.
 */
@Composable
private fun InviteFriend(viewModel: ChatViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Text(
        text = stringResource(R.string.nexus_invite_title),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 24.dp),
    )
    Text(
        text = stringResource(R.string.nexus_invite_why),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(
        onClick = { open = true },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.padding(top = 8.dp),
    ) { Text(stringResource(R.string.nexus_invite_button)) }
    if (open) InviteDialog(viewModel = viewModel, savedName = settings.nexusInviterName, onDismiss = { open = false })
}

@Composable
private fun InviteDialog(viewModel: ChatViewModel, savedName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(savedName) }
    var key by remember { mutableStateOf(viewModel.inviteKey()) }
    val valid = NexusInvite.isOpenRouterKey(key)
    val message = remember(key, name) { NexusInvite.message(key, name) }
    val matrix = remember(key, name) { NexusInvite.link(key, name)?.let(::qrMatrix) }
    fun keep() {
        viewModel.setInviteKey(key)
        viewModel.setNexusInviterName(name)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nexus_invite_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.nexus_invite_key_why),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(NexusInvite.MAX_FROM) },
                    label = { Text(stringResource(R.string.nexus_invite_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.material3.OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.trim() },
                    label = { Text(stringResource(R.string.nexus_invite_key)) },
                    singleLine = true,
                    isError = key.isNotBlank() && !valid,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (key.isNotBlank() && !valid) {
                    Text(
                        text = stringResource(R.string.nexus_invite_key_bad),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (matrix != null && message != null) {
                    QrCode(matrix, modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .align(Alignment.CenterHorizontally))
                    Text(
                        text = stringResource(R.string.nexus_invite_qr_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            keep()
                            shareTo(context, message, WHATSAPP)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.gift_whatsapp)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                keep()
                                shareTo(context, message, null)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.gift_other)) }
                        OutlinedButton(
                            onClick = {
                                keep()
                                copy(context, message)
                                Toast.makeText(context, R.string.gift_copied, Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.gift_copy)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (valid) keep()
                onDismiss()
            }) { Text(stringResource(R.string.close)) }
        },
    )
}

/** Le strade per accendere NEXUS senza aprire GUZZOBOT. */
@Composable
private fun Anywhere(handsOk: Boolean) {
    val context = LocalContext.current
    Text(
        text = stringResource(R.string.nexus_anywhere_title),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 24.dp),
    )
    Text(
        text = stringResource(R.string.nexus_anywhere_why),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = stringResource(if (handsOk) R.string.nexus_anywhere_no_prompt else R.string.nexus_anywhere_prompt),
        style = MaterialTheme.typography.bodySmall,
        color = if (handsOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (NexusEntry.canPin(context)) {
        OutlinedButton(
            onClick = {
                if (!NexusEntry.pin(context)) {
                    Toast.makeText(context, R.string.nexus_pin_failed, Toast.LENGTH_LONG).show()
                }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        ) { Text(stringResource(R.string.nexus_pin_home)) }
    }
    if (NexusEntry.canAskTile) {
        OutlinedButton(
            onClick = {
                NexusEntry.askTile(context) { added ->
                    if (added) Toast.makeText(context, R.string.nexus_tile_added, Toast.LENGTH_SHORT).show()
                }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
        ) { Text(stringResource(R.string.nexus_add_tile)) }
    } else {
        Text(
            text = stringResource(R.string.nexus_tile_manual),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    Text(
        text = stringResource(R.string.nexus_anywhere_longpress),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}

/**
 * Gli ultimi passi di NEXUS, da copiare e mandare quando qualcosa non va:
 * cosa ha sentito, cosa ha risposto il modello, quale mossa ha fatto.
 */
@Composable
private fun StepLog() {
    val lines by NexusLog.lines.collectAsStateWithLifecycle()
    if (lines.isEmpty()) return
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp)
            .clickable { open = !open },
    ) {
        Text(
            text = stringResource(R.string.nexus_log_title, lines.size),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(if (open) R.string.nexus_log_hide else R.string.nexus_log_show),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Text(
        text = stringResource(R.string.nexus_log_why),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (open) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        ) {
            SelectionContainer {
                Text(
                    text = lines.takeLast(25).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        OutlinedButton(
            onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("NEXUS", NexusLog.text()))
                Toast.makeText(context, R.string.nexus_log_copied, Toast.LENGTH_SHORT).show()
            },
            shape = RoundedCornerShape(12.dp),
        ) { Text(stringResource(R.string.nexus_log_copy)) }
        OutlinedButton(
            onClick = {
                // Intero, come file: copiato negli appunti un registro lungo si taglia.
                runCatching {
                    val file = NexusLog.exportFile(context)
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                        .putExtra(android.content.Intent.EXTRA_SUBJECT, "NEXUS – registro")
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(android.content.Intent.createChooser(send, null))
                }
            },
            shape = RoundedCornerShape(12.dp),
        ) { Text(stringResource(R.string.nexus_log_share)) }
        TextButton(onClick = { NexusLog.clear() }) { Text(stringResource(R.string.nexus_log_clear)) }
    }
}

/** Lo sblocco dal telefono con Shizuku, un passo alla volta, per chi non ha la voce nel menu. */
@Composable
private fun ShizukuPanel(
    state: ShizukuUnlock.State,
    busy: Boolean,
    error: String?,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onAllow: () -> Unit,
    onUnlock: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(stringResource(R.string.nexus_shizuku_title), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.nexus_shizuku_why),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            val current = state.ordinal
            listOf(
                R.string.nexus_shizuku_step_install,
                R.string.nexus_shizuku_step_start,
                R.string.nexus_shizuku_step_allow,
                R.string.nexus_shizuku_step_unlock,
            ).forEachIndexed { i, res ->
                val done = i < current
                Text(
                    text = (if (done) "✓  " else "${i + 1}.  ") + stringResource(res),
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        done -> MaterialTheme.colorScheme.primary
                        i == current -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (i == current) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Button(
                onClick = when (state) {
                    ShizukuUnlock.State.MISSING -> onInstall
                    ShizukuUnlock.State.STOPPED -> onOpen
                    ShizukuUnlock.State.NEEDS_PERMISSION -> onAllow
                    ShizukuUnlock.State.READY -> onUnlock
                },
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            ) {
                Text(
                    stringResource(
                        when (state) {
                            ShizukuUnlock.State.MISSING -> R.string.nexus_shizuku_install
                            ShizukuUnlock.State.STOPPED -> R.string.nexus_shizuku_open
                            ShizukuUnlock.State.NEEDS_PERMISSION -> R.string.nexus_shizuku_allow
                            ShizukuUnlock.State.READY -> R.string.nexus_shizuku_unlock
                        },
                    ),
                )
            }
            error?.let {
                Text(
                    text = stringResource(R.string.nexus_shizuku_failed, it.take(200)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun PermissionLine(why: String, granted: Boolean, onGrant: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(
                text = why,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (granted) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = stringResource(R.string.guide_perm_ok),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(12.dp)
                        .size(18.dp),
                )
            } else {
                TextButton(onClick = onGrant) { Text(stringResource(R.string.guide_perm_grant)) }
            }
        }
    }
}

private fun micGranted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** GUZZOBOT è l'assistente del telefono (tasto di accensione tenuto premuto, gesto dall'angolo). */
private fun isAssistant(context: android.content.Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return false
    val roles = context.getSystemService(android.app.role.RoleManager::class.java) ?: return false
    return runCatching { roles.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT) }.getOrDefault(false)
}

/** L'assistente non si può chiedere con un permesso: lo sceglie l'utente nelle app predefinite. */
private fun openAssistantSettings(context: android.content.Context) {
    val tries = listOf(
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    tries.firstOrNull { intent ->
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}

/** La sensibilità vale dalla prossima accensione dell'ascolto: lo si riaccende. */
private fun restartWake(context: android.content.Context) {
    WakeWordService.stop(context)
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ WakeWordService.start(context) }, 600)
}

@Composable
private fun SpeedSwitch(title: Int, why: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = stringResource(why),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
