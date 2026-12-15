package site.manimode.jarvis

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// Mani Mode neon palette
private val Neon = Color(0xFF2DFF8F)
private val NeonDim = Color(0xFF0E7A45)
private val BgTop = Color(0xFF04120B)
private val BgMid = Color(0xFF071E12)
private val CardBg = Color(0xFF0A2015)
private val CardBorder = Color(0xFF14532D)
private val TextMain = Color(0xFFEFFFF5)
private val TextDim = Color(0xFF9FD8B4)

data class ChatLine(val fromAssistant: Boolean, val text: String)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFailed = false
    private var pendingUtterance: String? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var torchOn = false

    private val chat = mutableStateListOf<ChatLine>()
    private val status = mutableStateOf("Ready")
    private val listening = mutableStateOf(false)
    private val serviceOn = mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.RECORD_AUDIO] == true) startListeningOnce()
            else {
                status.value = "Mic permission denied"
                speak("Microphone permission is needed to listen.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        chat.add(ChatLine(true, "Assalam o alaikum boss. Mobile Assistant online hai. Mic dabain aur bolain."))
        setContent {
            AssistantScreen(
                chat = chat,
                status = status.value,
                listening = listening.value,
                serviceOn = serviceOn.value,
                batteryPercent = batteryPercent(),
                onListen = { requestMicAndListen() },
                onStartBackground = { startBackground() },
                onStopBackground = {
                    stopService(Intent(this, JarvisForegroundService::class.java))
                    serviceOn.value = false
                    status.value = "Background service stopped"
                },
                onCommand = { handleCommand(it) }
            )
        }
    }

    override fun onInit(statusCode: Int) {
        if (statusCode != TextToSpeech.SUCCESS) {
            ttsReady = false
            ttsFailed = true
            status.value = "Voice engine nahi mila — jawab screen par ayega"
            chat.add(ChatLine(true, "Boss, phone mein voice engine (Text-to-Speech) nahi mila. Jawab screen par likha ayega. Settings > Accessibility > Text-to-speech mein Google voice install kar lein."))
            return
        }
        // Replies are Roman Urdu, so prefer an Urdu voice; Hindi voice pronounces
        // Roman Urdu far better than English, then Indian English, then US English.
        val candidates = listOf(
            Locale("ur", "PK"),
            Locale("hi", "IN"),
            Locale("en", "IN"),
            Locale("en", "US"),
            Locale.getDefault()
        )
        var chosen: Locale? = null
        for (locale in candidates) {
            val available = tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
            if (available >= TextToSpeech.LANG_AVAILABLE) {
                val result = tts?.setLanguage(locale)
                if (result != null && result >= TextToSpeech.LANG_AVAILABLE) {
                    chosen = locale
                    break
                }
            }
        }
        tts?.setSpeechRate(0.95f)
        tts?.setPitch(1.0f)
        ttsReady = true
        status.value = if (chosen != null) "Voice ready (${chosen.toLanguageTag()})" else "Voice ready (default)"
        pendingUtterance?.let { queued ->
            pendingUtterance = null
            tts?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "mobile_assistant_utterance")
        }
    }

    private fun requestMicAndListen() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.POST_NOTIFICATIONS
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
        else startListeningOnce()
    }

    private fun startListeningOnce() = startListeningWithLanguage("ur-PK", allowFallback = true)

    private fun startListeningWithLanguage(languageTag: String, allowFallback: Boolean) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.value = "Speech recognition available nahi"
            speak("Speech recognition is not available on this device. Type a command instead.")
            return
        }
        // Stop speaking first so the mic does not hear the assistant itself.
        tts?.stop()
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        speechRecognizer?.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onResults(results: Bundle?) {
                listening.value = false
                status.value = "Ready"
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    status.value = "Suna: $text"
                    handleCommand(text)
                } else if (allowFallback) {
                    status.value = "Urdu samajh nahi aaya, English mein sun raha hoon…"
                    startListeningWithLanguage("en-US", allowFallback = false)
                } else {
                    speak("Sorry boss, sunai nahi diya. Dobara bolain.")
                }
            }
            override fun onError(error: Int) {
                listening.value = false
                val languageProblem = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                    error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (allowFallback && languageProblem) {
                    status.value = "Urdu voice nahi mili, English mein sun raha hoon… bolain"
                    startListeningWithLanguage("en-US", allowFallback = false)
                    return
                }
                status.value = "Ready"
                val reason = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "mic audio ka masla hai"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "mic permission nahi mili"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "internet chahiye voice ke liye"
                    SpeechRecognizer.ERROR_NO_MATCH -> "awaz samajh nahi aayi"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "koi awaz nahi aayi"
                    else -> "voice error $error"
                }
                chat.add(ChatLine(true, "Sun nahi saka boss: $reason. Dobara MIC dabaa kar bolain."))
                speak("Sorry boss, sunai nahi diya. Dobara bolain.")
            }
            override fun onReadyForSpeech(params: Bundle?) {
                listening.value = true
                status.value = "Listening… bolain"
            }
            override fun onBeginningOfSpeech() {
                status.value = "Sun raha hoon…"
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                status.value = "Samajh raha hoon…"
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (partial.isNotBlank()) status.value = "Sun raha hoon: $partial"
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        listening.value = true
        status.value = "Listening… bolain"
        speechRecognizer?.startListening(intent)
    }

    private fun startBackground() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestMicAndListen()
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, JarvisForegroundService::class.java))
        serviceOn.value = true
        status.value = "Background service on"
        speak("Background service started. Notification se band kar sakte hain.")
    }

    private fun batteryPercent(): Int {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) level * 100 / scale else -1
    }

    private fun openUrl(url: String, label: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onSuccess { speak("$label khol raha hoon.") }
            .onFailure { speak("$label nahi khula.") }
    }

    private fun toggleTorch(on: Boolean) {
        runCatching {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: throw IllegalStateException("no flash")
            cm.setTorchMode(id, on)
            torchOn = on
            speak(if (on) "Torch on kar di." else "Torch band kar di.")
        }.onFailure { speak("Torch nahi chali is phone par.") }
    }

    private val jokes = listOf(
        "Why do programmers prefer dark mode? Because light attracts bugs.",
        "I told my phone I needed a break. Now it keeps showing me KitKat ads.",
        "Why did the developer go broke? Because he used up all his cache."
    )

    private fun handleCommand(raw: String) {
        chat.add(ChatLine(false, raw))
        val command = raw.lowercase(Locale.ROOT)
        when {
            command.contains("time") || command.contains("waqt") ->
                speak("Abhi time hai " + SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date()) + ".")
            command.contains("date") || command.contains("tareekh") || command.contains("tarikh") ->
                speak("Aaj hai " + SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.getDefault()).format(Date()) + ".")
            command.contains("battery") -> {
                val pct = batteryPercent()
                speak(if (pct >= 0) "Battery $pct percent hai." else "Battery maloom nahi ho saki.")
            }
            command.contains("torch") || command.contains("flashlight") || command.contains("flash") ->
                toggleTorch(!(command.contains("off") || command.contains("band")))
            command.contains("joke") -> speak(jokes.random())
            command.contains("who are you") || command.contains("tum kaun") || command.contains("your name") ->
                speak("Main Mobile Assistant hoon, Muhammad Suleman Mani Mode ka banaya hua.")
            command.contains("mani mini city") || command.contains("game") ->
                openUrl("https://play.manimode.site", "MANI MINI CITY game")
            command.contains("store") -> openUrl("https://store.manimode.site", "MANI STORE")
            command.contains("facebook") -> openUrl("https://www.facebook.com/Manimode375", "Facebook")
            command.contains("website") || command.contains("mani mode") ->
                openUrl("https://manimode.site", "Mani Mode website")
            command.contains("youtube") -> {
                val launch = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
                if (launch != null) { startActivity(launch); speak("YouTube khol raha hoon.") }
                else openUrl("https://www.youtube.com", "YouTube")
            }
            command.contains("whatsapp") -> {
                val launch = packageManager.getLaunchIntentForPackage("com.whatsapp")
                if (launch != null) { startActivity(launch); speak("WhatsApp khol raha hoon.") }
                else speak("WhatsApp is phone par install nahi hai.")
            }
            command.contains("camera") -> {
                runCatching { startActivity(Intent("android.media.action.IMAGE_CAPTURE")) }
                    .onSuccess { speak("Camera khol raha hoon.") }
                    .onFailure { speak("Camera nahi khula.") }
            }
            command.contains("settings") -> {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                speak("Settings khol raha hoon.")
            }
            command.startsWith("search") || command.contains("google") -> {
                val query = command.removePrefix("search").replace("google", "").replace("par", "").trim()
                if (query.isNotBlank()) openUrl("https://www.google.com/search?q=" + Uri.encode(query), "Google search")
                else openUrl("https://www.google.com", "Google")
            }
            command.contains("hello") || command.contains("salam") || command.contains("hi") ->
                speak("Wa alaikum assalam boss. Bolain, kya karna hai?")
            command.contains("thank") || command.contains("shukriya") ->
                speak("Koi baat nahi boss, hamesha hazir.")
            else ->
                speak("Suna maine: $raw. Ye command abhi seekh raha hoon. Time, date, battery, torch, YouTube, game ya website bol kar dekhen.")
        }
    }

    private fun speak(text: String) {
        chat.add(ChatLine(true, text))
        when {
            ttsReady -> {
                val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mobile_assistant_utterance")
                if (result == TextToSpeech.ERROR) {
                    status.value = "Voice nahi chali — jawab screen par hai"
                }
            }
            ttsFailed -> status.value = "Voice engine nahi mila — jawab screen par hai"
            else -> pendingUtterance = text // speak as soon as TTS finishes init
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun AssistantScreen(
    chat: List<ChatLine>,
    status: String,
    listening: Boolean,
    serviceOn: Boolean,
    batteryPercent: Int,
    onListen: () -> Unit,
    onStartBackground: () -> Unit,
    onStopBackground: () -> Unit,
    onCommand: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = when {
        hour < 12 -> "Good Morning"
        hour < 18 -> "Good Afternoon"
        else -> "Good Evening"
    }
    val clock = remember {
        SimpleDateFormat("hh:mm a  •  EEEE, dd MMM", Locale.getDefault()).format(Date())
    }
    val bg = Brush.verticalGradient(listOf(BgTop, BgMid, BgTop))
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Neon,
            background = BgTop,
            surface = CardBg,
            onSurface = TextMain
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(bg)
                .verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("MANI MODE", color = Neon, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("MOBILE ASSISTANT", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF0B2E1A))
                        .border(1.dp, NeonDim, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("● ONLINE", color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(clock, color = TextDim, fontSize = 13.sp)

            // Greeting card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("$greeting, Boss", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Main hazir hoon. Bolain ya neeche command likhain.", color = TextDim, fontSize = 13.sp)
                }
            }

            // Glowing AI core
            AiCore(listening = listening)
            Text(
                if (listening) "SUN RAHA HOON…" else status.uppercase(Locale.ROOT),
                color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
            )

            // Status cards
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusCard("VOICE", if (listening) "Listening" else "Ready", Modifier.weight(1f))
                StatusCard("BATTERY", if (batteryPercent >= 0) "$batteryPercent%" else "—", Modifier.weight(1f))
                StatusCard("SERVICE", if (serviceOn) "On" else "Off", Modifier.weight(1f))
            }

            // Big mic button
            Box(
                modifier = Modifier.size(92.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF3DFF9E), NeonDim)))
                    .border(2.dp, Neon, CircleShape)
                    .clickable { onListen() },
                contentAlignment = Alignment.Center
            ) {
                Text("MIC", color = Color(0xFF03240F), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            }
            Text("Tap karke bolain", color = TextDim, fontSize = 12.sp)

            // Quick commands
            Text(
                "QUICK COMMANDS", color = Neon, fontSize = 12.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                modifier = Modifier.fillMaxWidth()
            )
            val quick = listOf(
                "Time" to "what is the time",
                "Date" to "what is the date",
                "Battery" to "battery",
                "Torch" to "torch on",
                "YouTube" to "open youtube",
                "Game" to "open game",
                "Website" to "open website",
                "Store" to "open store",
                "Facebook" to "open facebook",
                "Camera" to "open camera",
                "Settings" to "open settings",
                "Joke" to "tell me a joke"
            )
            quick.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (label, cmd) ->
                        Box(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .background(CardBg).border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                                .clickable { onCommand(cmd) }.padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Conversation
            Text(
                "CONVERSATION", color = Neon, fontSize = 12.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                modifier = Modifier.fillMaxWidth()
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chat.takeLast(8).forEach { line ->
                        Text(
                            (if (line.fromAssistant) "Assistant: " else "Aap: ") + line.text,
                            color = if (line.fromAssistant) TextMain else Neon,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Typed command
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Command likhain") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Neon,
                    unfocusedBorderColor = CardBorder,
                    focusedLabelColor = Neon,
                    unfocusedLabelColor = TextDim,
                    focusedTextColor = TextMain,
                    unfocusedTextColor = TextMain
                )
            )
            Button(
                onClick = { if (input.isNotBlank()) { onCommand(input); input = "" } },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color(0xFF03240F)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("EXECUTE COMMAND", fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
            }

            // Background service
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onStartBackground,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Neon),
                    border = androidx.compose.foundation.BorderStroke(1.dp, NeonDim),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("SERVICE ON") }
                OutlinedButton(
                    onClick = onStopBackground,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextDim),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("SERVICE OFF") }
            }

            Text(
                "Commands: time, date, battery, torch, YouTube, WhatsApp, camera, settings, game, website, store, Facebook, search, joke.",
                color = TextDim, fontSize = 12.sp, textAlign = TextAlign.Center
            )
            Text(
                "Wake word aur online AI abhi is version mein nahi hai.",
                color = Color(0xFF5E7A68), fontSize = 11.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Developed by Muhammad Suleman (Mani Mode)",
                color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
            Text("manimode.site", color = TextDim, fontSize = 11.sp)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatusCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.height(4.dp))
            Text(value, color = Neon, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun AiCore(listening: Boolean) {
    val transition = rememberInfiniteTransition(label = "core")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
        label = "rotation"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = if (listening) 1.12f else 1.0f,
        animationSpec = infiniteRepeatable(tween(if (listening) 500 else 1600), RepeatMode.Reverse),
        label = "pulse"
    )
    Canvas(Modifier.size(230.dp)) {
        val center = Offset(size.width / 2, size.height / 2)
        val maxR = size.minDimension / 2
        // outer glow
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0x553DFF9E), Color(0x113DFF9E), Color.Transparent),
                center = center, radius = maxR
            ),
            radius = maxR, center = center
        )
        // rotating dashed rings
        for (ring in 0..2) {
            val r = maxR * (0.98f - ring * 0.16f)
            val segments = 24 - ring * 4
            val dir = if (ring % 2 == 0) 1f else -1f
            for (i in 0 until segments) {
                val start = rotation * dir + i * (360f / segments)
                drawArc(
                    color = if (i % 3 == 0) Neon else NeonDim,
                    startAngle = start,
                    sweepAngle = 360f / segments * 0.55f,
                    useCenter = false,
                    topLeft = Offset(center.x - r, center.y - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(width = if (ring == 0) 5f else 3.5f, cap = StrokeCap.Round)
                )
            }
        }
        // tick dots
        for (i in 0 until 36) {
            val angle = Math.toRadians((rotation * 0.5f + i * 10f).toDouble())
            val r = maxR * 0.78f
            drawCircle(
                color = Neon,
                radius = if (i % 6 == 0) 4f else 2f,
                center = Offset(center.x + (r * cos(angle)).toFloat(), center.y + (r * sin(angle)).toFloat())
            )
        }
        // inner core
        val coreR = maxR * 0.34f * pulse
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFB8FFD9), Neon, NeonDim),
                center = center, radius = coreR
            ),
            radius = coreR, center = center
        )
        drawCircle(color = Color(0xFF03240F), radius = coreR * 0.42f, center = center)
        drawCircle(color = Neon, radius = coreR * 0.18f, center = center)
    }
}
