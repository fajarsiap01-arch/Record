package com.vanta.ffrecorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

val BgDark     = Color(0xFF0B0D12)
val CardDark   = Color(0xFF171B24)
val BorderGray = Color(0xFF303746)
val GrayText   = Color(0xFF8B949E)
val GrayLight  = Color(0xFFC9D1D9)
val BlueAccent = Color(0xFF71B7FF)
val BlueDark   = Color(0xFF245BCE)
val GreenOk    = Color(0xFF22C55E)
val OrangeWarn = Color(0xFFF59E0B)

class MainActivity : ComponentActivity() {

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            RecorderState.resultCode = res.resultCode
            RecorderState.resultData = res.data
            startRecordService(res.resultCode, res.data!!)
        } else {
            Toast.makeText(this, "Izin ditolak", Toast.LENGTH_SHORT).show()
        }
    }

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            RecorderState.audioEnabled = false
            RecorderState.save(this)
            Toast.makeText(this, "Izin audio ditolak, rekam tanpa audio", Toast.LENGTH_SHORT).show()
        }
        requestProjection()
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RecorderState.init(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (intent?.action == "record" && savedInstanceState == null && !RecorderState.recording) {
            intent.action = null
            ensureAudioThenProject()
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = BlueAccent)) {
                AppScreen(
                    onStart = { ensureAudioThenProject() },
                    onStop = {
                        startService(Intent(this, ScreenRecordService::class.java).apply {
                            action = ScreenRecordService.ACTION_STOP
                        })
                    },
                    onToggleOverlay = { enableOverlay() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == "record" && !RecorderState.recording) {
            ensureAudioThenProject()
        }
    }

    private fun enableOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
            Toast.makeText(this, "Izinkan overlay dulu", Toast.LENGTH_SHORT).show()
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
        Toast.makeText(this, "Overlay aktif", Toast.LENGTH_SHORT).show()
    }

    private fun ensureAudioThenProject() {
        if (RecorderState.audioEnabled && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else requestProjection()
    }

    private fun requestProjection() {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun startRecordService(code: Int, data: Intent) {
        val i = Intent(this, ScreenRecordService::class.java).apply {
            action = ScreenRecordService.ACTION_START
            putExtra(ScreenRecordService.EXTRA_RESULT_CODE, code)
            putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
        }
        ContextCompat.startForegroundService(this, i)
    }
}

@Composable
fun AppScreen(
    onStart: () -> Unit,
    onStop: () -> Unit,
    onToggleOverlay: () -> Unit
) {
    val ctx = LocalContext.current
    var recording by remember { mutableStateOf(RecorderState.recording) }
    var fps by remember { mutableStateOf(RecorderState.fps) }
    var bitrate by remember { mutableStateOf(RecorderState.bitrate) }
    var audio by remember { mutableStateOf(RecorderState.audioEnabled) }
    val profile = RecorderState.profile ?: DeviceProfiler.detect(ctx)

    LaunchedEffect(Unit) {
        while (true) {
            recording = RecorderState.recording
            kotlinx.coroutines.delay(1000)
        }
    }

    var resolution by remember { mutableStateOf(RecorderState.resolution) }
    var preset by remember { mutableStateOf(RecorderState.preset) }
    var custom by remember { mutableStateOf(false) }
    var customRes by remember { mutableStateOf(resolution.toString()) }
    var customFps by remember { mutableStateOf(fps.toString()) }
    fun applyPreset(name: String, res: Int, rate: Int) {
        preset = name; resolution = res; fps = rate
        RecorderState.preset = name; RecorderState.resolution = res; RecorderState.fps = rate
        RecorderState.save(ctx)
    }
    if (custom) {
        val valid = (customRes.toIntOrNull() ?: 0) in 240..2160 && (customFps.toIntOrNull() ?: 0) in 15..120
        AlertDialog(onDismissRequest = { custom = false }, title = { Text("Preset Custom") },
            text = { Column {
                OutlinedTextField(value = customRes, onValueChange = { customRes = it.filter(Char::isDigit).take(4) }, label = { Text("Resolusi sisi pendek (240–2160)") })
                OutlinedTextField(value = customFps, onValueChange = { customFps = it.filter(Char::isDigit).take(3) }, label = { Text("FPS (15–120)") })
            } },
            confirmButton = { TextButton(enabled = valid, onClick = { applyPreset("Custom", customRes.toInt(), customFps.toInt()); custom = false }) { Text("Simpan") } },
            dismissButton = { TextButton(onClick = { custom = false }) { Text("Batal") } })
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(BgDark)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(BlueAccent, BlueDark))),
            contentAlignment = Alignment.Center
        ) {
            Text("${fps}", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 38.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text("FF Recorder", color = GrayLight, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text("Screen recording studio", color = BlueAccent, fontSize = 11.sp)

        Spacer(Modifier.height(12.dp))

        // ==== PROFIL DEVICE ====
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CardDark)
                .border(1.dp, BorderGray, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (profile.lowEnd) OrangeWarn else GreenOk)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (profile.lowEnd) "Profil perangkat ringan" else "Profil perangkat standar",
                    color = GrayLight, fontWeight = FontWeight.Bold, fontSize = 12.sp
                )
                Text(
                    if (profile.lowEnd)
                        "Rekomendasi ${profile.defaultFps} FPS • ${profile.defaultBitrate / 1_000_000} Mbps"
                    else
                        "Rekomendasi ${profile.defaultFps} FPS • ${profile.defaultBitrate / 1_000_000} Mbps",
                    color = GrayText, fontSize = 10.sp
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        SectionTitle("Preset Rekaman")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SelectChip("High", preset == "High", Modifier.weight(1f)) { applyPreset("High", 1080, 60) }
            SelectChip("Medium", preset == "Medium", Modifier.weight(1f)) { applyPreset("Medium", 720, 60) }
            SelectChip("Low", preset == "Low", Modifier.weight(1f)) { applyPreset("Low", 360, 60) }
        }
        Spacer(Modifier.height(8.dp))
        SelectChip("Custom", preset == "Custom", Modifier.fillMaxWidth()) {
            customRes = resolution.toString(); customFps = fps.toString(); custom = true
        }
        Spacer(Modifier.height(8.dp))
        Text("Terpilih: ${resolution}p / ${fps} FPS", color = GrayLight, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        SectionTitle("Resolusi")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(360, 480, 720, 1080).forEach { v ->
                SelectChip("${v}p", resolution == v, Modifier.weight(1f)) { applyPreset("Custom", v, fps) }
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionTitle("FPS")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(30, 60, 90, 120).forEach { v ->
                SelectChip("$v", fps == v, Modifier.weight(1f)) { applyPreset("Custom", resolution, v) }
            }
        }
        Spacer(Modifier.height(14.dp))

        SectionTitle("Bitrate")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(8_000_000, 16_000_000, 24_000_000).forEach { v ->
                SelectChip("${v / 1_000_000} Mbps", bitrate == v, Modifier.weight(1f)) {
                    bitrate = v; RecorderState.bitrate = v; RecorderState.save(ctx)
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardDark)
                .border(1.dp, BorderGray, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Audio Internal", color = GrayLight, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Rekam suara game (Android 10+)", color = GrayText, fontSize = 10.sp)
            }
            Switch(
                checked = audio,
                onCheckedChange = {
                    audio = it; RecorderState.audioEnabled = it; RecorderState.save(ctx)
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = BlueDark,
                    checkedThumbColor = Color.White,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = BorderGray
                )
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardDark)
                .border(1.dp, BorderGray, RoundedCornerShape(14.dp))
                .clickable { onToggleOverlay() }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Floating Button", color = GrayLight, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Tombol rekam di atas layar", color = GrayText, fontSize = 10.sp)
            }
            Text(if (RecorderState.overlay) "Aktif" else "Aktifkan", color = BlueAccent, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = { if (recording) onStop() else onStart() },
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (recording) Color(0xFFDA3633) else BlueDark
            )
        ) {
            Text(
                if (recording) "STOP REKAM" else "MULAI REKAM",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            if (recording) "● REC — ${RecorderState.actualWidth}x${RecorderState.actualHeight}"
            else "Output: Movies/FFRecorder/",
            color = if (recording) Color(0xFFF85149) else GrayText,
            fontSize = 10.sp
        )
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun SectionTitle(t: String) {
    Text(t, color = BlueAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
}

@Composable
fun SelectChip(label: String, selected: Boolean, mod: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        mod
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) BlueDark else CardDark)
            .border(1.dp, if (selected) BlueAccent else BorderGray, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) Color.White else GrayText,
            fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}
