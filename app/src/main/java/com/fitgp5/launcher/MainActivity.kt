package com.fitgp5.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.sceneview.Scene
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class LauncherStyle(
    val label: String,
    val accent: Color,
    val glowSecondary: Color
) {
    CLASSIC("Classic", Color(0xFFFF6D00), Color(0xFFFF9E40)),
    SPORT("Sport", Color(0xFFE53935), Color(0xFFFF1744)),
    SKYLINE("Skyline", Color(0xFF00B0FF), Color(0xFFFF6D00))
}

data class InstalledApp(val name: String, val packageName: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Full-Screen Immersive Mode
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        setContent {
            FitGP5LauncherApp()
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun FitGP5LauncherApp() {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val systemNight = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    // Honda Welcome Splash Screen (2.5 seconds on boot)
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(2500)
        showSplash = false
    }

    var isNightMode by remember(systemNight) { mutableStateOf(true) }
    var currentStyle by remember { mutableStateOf(LauncherStyle.CLASSIC) }
    var isAutoRotate by remember { mutableStateOf(true) }
    var showAppDrawer by remember { mutableStateOf(false) }
    var showObdDialog by remember { mutableStateOf(false) }

    // Phase 3 & 4 States: Live Music, Maps Next Turn, OBD-II
    val musicState by LiveDataBridge.musicState.collectAsState()
    val navState by LiveDataBridge.navState.collectAsState()
    val obdState by ObdManager.state.collectAsState()
    var hasNotifAccess by remember { mutableStateOf(isNotificationAccessGranted(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            hasNotifAccess = isNotificationAccessGranted(context)
            delay(3000)
        }
    }

    // GPS Telemetry & Brake Detection
    var speedKmh by remember { mutableIntStateOf(0) }
    var isBraking by remember { mutableStateOf(false) }
    var tripKm by remember { mutableFloatStateOf(0f) }
    var driveMinutes by remember { mutableIntStateOf(0) }
    var heading by remember { mutableStateOf("E") }
    var speedLimit by remember { mutableIntStateOf(80) }
    var lastAlertTime by remember { mutableLongStateOf(0L) }
    var currentLat by remember { mutableDoubleStateOf(6.7132) }
    var currentLon by remember { mutableDoubleStateOf(79.9026) }
    var weatherTemp by remember { mutableStateOf("--°C") }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        hasLocationPermission = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true || hasLocationPermission
    }

    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        if (!hasLocationPermission) needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        if (needed.isNotEmpty()) {
            multiPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    // Live Weather Fetch (Open-Meteo API)
    LaunchedEffect(Unit) {
        while (true) {
            val temp = fetchWeatherTemp(currentLat, currentLon)
            if (temp != null) weatherTemp = temp
            delay(15 * 60 * 1000L)
        }
    }

    // Clock, Greeting & Drive Timer
    var timeMain by remember { mutableStateOf("12:00") }
    var timeAmPm by remember { mutableStateOf("PM") }
    var dateText by remember { mutableStateOf("") }
    var greeting by remember { mutableStateOf("Good afternoon") }

    LaunchedEffect(Unit) {
        val startMs = System.currentTimeMillis()
        while (true) {
            val now = Date()
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            greeting = when (hour) {
                in 5..11 -> "Good morning"
                in 12..16 -> "Good afternoon"
                else -> "Good evening"
            }
            timeMain = SimpleDateFormat("h:mm", Locale.getDefault()).format(now)
            timeAmPm = SimpleDateFormat("a", Locale.getDefault()).format(now).uppercase()
            dateText = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
            driveMinutes = ((System.currentTimeMillis() - startMs) / 60000L).toInt()
            delay(1000)
        }
    }

    LaunchedEffect(isBraking) {
        if (isBraking) {
            delay(1500)
            isBraking = false
        }
    }

    // Live GPS Listener + Speed Alert + Brake Detection
    DisposableEffect(hasLocationPermission) {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var lastLocation: Location? = null
        var prevSpeed = 0

        val listener = LocationListener { loc ->
            val kmh = (loc.speed * 3.6f).roundToInt()
            if (prevSpeed - kmh >= 4 && prevSpeed > 8) {
                isBraking = true
            }
            prevSpeed = kmh
            speedKmh = kmh
            currentLat = loc.latitude
            currentLon = loc.longitude

            if (lastLocation != null && loc.accuracy < 30f) {
                val dist = lastLocation!!.distanceTo(loc)
                if (dist > 2f) tripKm += dist / 1000f
            }
            lastLocation = loc
            heading = bearingToDirection(loc.bearing)

            if (kmh > speedLimit && System.currentTimeMillis() - lastAlertTime > 5000) {
                lastAlertTime = System.currentTimeMillis()
                try {
                    ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
                        .startTone(ToneGenerator.TONE_PROP_BEEP, 200)
                } catch (_: Exception) {}
            }
        }

        if (hasLocationPermission) {
            try {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 1f, listener)
            } catch (_: Exception) {}
        }
        onDispose { locationManager.removeUpdates(listener) }
    }

    val isOverSpeed = speedKmh > speedLimit
    val isObdAlert = obdState.isConnected && (obdState.coolantTemp > 105 || obdState.faultCodes.isNotEmpty())
    val hasCriticalAlert = isOverSpeed || isObdAlert

    val infiniteTransition = rememberInfiniteTransition(label = "alert")
    val alertPulse by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val bgTop = if (isNightMode) Color(0xFF07090D) else Color(0xFFE6EBF2)
    val bgBottom = if (isNightMode) Color(0xFF030406) else Color(0xFFF5F7FA)
    val cardColor = if (isNightMode) Color(0xFF11151C).copy(alpha = 0.82f) else Color.White.copy(alpha = 0.86f)
    val borderColor = if (isNightMode) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.08f)
    val textColor = if (isNightMode) Color(0xFFF3F4F6) else Color(0xFF111827)
    val subTextColor = if (isNightMode) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val accent = currentStyle.accent

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
    ) {
        StudioBackgroundCanvas(
            isNightMode = isNightMode,
            accent = if (hasCriticalAlert) Color(0xFFEF4444) else accent,
            secondaryGlow = currentStyle.glowSecondary,
            alertAlpha = if (hasCriticalAlert) alertPulse else 0f
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 1. TOP BAR
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = "Home",
                            tint = subTextColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(greeting, color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(dateText, color = subTextColor, fontSize = 11.sp)
                        }
                    }

                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(timeMain, color = textColor, fontSize = 28.sp, fontWeight = FontWeight.Light)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = timeAmPm,
                            color = subTextColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // One-Tap Live Data Permission (Hides once enabled)
                        if (!hasNotifAccess) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(accent.copy(alpha = 0.2f))
                                    .border(1.dp, accent, RoundedCornerShape(18.dp))
                                    .clickable {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.NotificationsActive, null, tint = accent, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("LIVE DATA", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // OBD-II Bluetooth Pill Button
                        val obdColor = when {
                            isObdAlert -> Color(0xFFEF4444)
                            obdState.isConnected -> Color(0xFF22C55E)
                            else -> subTextColor
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (obdState.isConnected) obdColor.copy(alpha = 0.16f) else cardColor)
                                .border(1.dp, if (obdState.isConnected) obdColor else borderColor, RoundedCornerShape(18.dp))
                                .clickable { showObdDialog = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Bluetooth, null, tint = obdColor, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (obdState.isConnected) "${obdState.coolantTemp}°C" else "OBD",
                                color = if (obdState.isConnected) obdColor else textColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // Weather Pill
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(cardColor)
                                .border(1.dp, borderColor, RoundedCornerShape(18.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Cloud, null, tint = accent, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(weatherTemp, color = textColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }

                        // 3D Auto-Rotate Toggle
                        CircleTopButton(
                            icon = Icons.Default.Refresh,
                            bg = if (isAutoRotate) accent.copy(alpha = 0.22f) else cardColor,
                            border = if (isAutoRotate) accent else borderColor,
                            tint = if (isAutoRotate) accent else subTextColor
                        ) {
                            isAutoRotate = !isAutoRotate
                        }

                        // Style Switcher
                        CircleTopButton(Icons.Default.Palette, cardColor, borderColor, accent) {
                            val next = (currentStyle.ordinal + 1) % LauncherStyle.entries.size
                            currentStyle = LauncherStyle.entries[next]
                        }

                        // Night / Day Toggle
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(cardColor)
                                .border(1.dp, borderColor, RoundedCornerShape(20.dp))
                                .clickable { isNightMode = !isNightMode }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isNightMode) Icons.Default.Nightlight else Icons.Default.WbSunny,
                                contentDescription = null,
                                tint = if (isNightMode) Color(0xFFFFD54F) else accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isNightMode) "NIGHT" else "DAY",
                                color = textColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(borderColor))
            }

            // 2. MAIN CONTENT AREA
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // LEFT: SEGMENTED LED SPEEDOMETER + LIVE OBD RPM
                Column(
                    modifier = Modifier
                        .weight(0.30f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cardColor)
                        .border(1.dp, if (hasCriticalAlert) Color.Red else borderColor, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("SPEED", color = subTextColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        Text(
                            text = "LIM $speedLimit",
                            color = if (isOverSpeed) Color.Red else accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                speedLimit = when (speedLimit) {
                                    60 -> 80
                                    80 -> 100
                                    100 -> 120
                                    else -> 60
                                }
                            }
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(2.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val totalTicks = 40
                            val startAngle = 150.0
                            val sweepAngle = 240.0
                            val activeTicks = ((speedKmh.coerceAtMost(180) / 180f) * totalTicks).roundToInt()
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val outerR = size.minDimension / 2f
                            val innerR = outerR * 0.78f

                            for (i in 0 until totalTicks) {
                                val angleDeg = startAngle + (i.toDouble() / (totalTicks - 1)) * sweepAngle
                                val rad = Math.toRadians(angleDeg)
                                val start = Offset(
                                    (center.x + innerR * cos(rad)).toFloat(),
                                    (center.y + innerR * sin(rad)).toFloat()
                                )
                                val end = Offset(
                                    (center.x + outerR * cos(rad)).toFloat(),
                                    (center.y + outerR * sin(rad)).toFloat()
                                )
                                val tickColor = when {
                                    i < activeTicks && isOverSpeed -> Color(0xFFEF4444)
                                    i < activeTicks -> Color(0xFF22C55E)
                                    else -> subTextColor.copy(alpha = 0.22f)
                                }
                                drawLine(
                                    color = tickColor,
                                    start = start,
                                    end = end,
                                    strokeWidth = size.minDimension * 0.025f,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$speedKmh", color = textColor, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                            Text("KM/H", color = subTextColor, fontSize = 10.sp, letterSpacing = 1.sp)
                            if (obdState.isConnected) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${obdState.rpm} RPM",
                                    color = accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("TRIP", color = subTextColor, fontSize = 9.sp, letterSpacing = 0.5.sp)
                            Text(String.format("%.1f km", tripKm), color = textColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (obdState.isConnected) "BATT" else "DRIVE", color = subTextColor, fontSize = 9.sp, letterSpacing = 0.5.sp)
                            Text(
                                text = if (obdState.isConnected) obdState.voltage else "$driveMinutes min",
                                color = textColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("HEADING", color = subTextColor, fontSize = 9.sp, letterSpacing = 0.5.sp)
                            Text(heading, color = textColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // RIGHT AREA: LIVE MUSIC + LIVE NEXT TURN + 3D CAR STAGE
                Column(
                    modifier = Modifier
                        .weight(0.70f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.32f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // LIVE MUSIC CARD
                        Row(
                            modifier = Modifier
                                .weight(1.35f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardColor)
                                .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isNightMode) Color(0xFF1F242D) else Color(0xFFE5E7EB))
                                    .clickable { launchPackage(context, "org.videolan.vlc") },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = if (musicState.isPlaying) accent else subTextColor,
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { launchPackage(context, "org.videolan.vlc") },
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = if (musicState.isPlaying) "NOW PLAYING" else "MUSIC",
                                    color = accent,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                                Text(
                                    text = musicState.title,
                                    color = textColor,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = musicState.artist,
                                    color = subTextColor,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                IconButton(onClick = { sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.SkipPrevious, null, tint = textColor, modifier = Modifier.size(18.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.15f))
                                        .border(1.5.dp, accent, CircleShape)
                                        .clickable { sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (musicState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = textColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = { sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.SkipNext, null, tint = textColor, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        // LIVE GOOGLE MAPS NEXT TURN CARD
                        val turnIcon = remember(navState.instruction) {
                            val lower = navState.instruction.lowercase()
                            when {
                                lower.contains("left") -> Icons.Default.TurnLeft
                                lower.contains("right") -> Icons.Default.TurnRight
                                navState.isNavigating -> Icons.Default.ArrowUpward
                                else -> Icons.Default.TurnRight
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.95f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardColor)
                                .border(1.dp, if (navState.isNavigating) accent.copy(alpha = 0.6f) else borderColor, RoundedCornerShape(16.dp))
                                .clickable { openMapsQuery(context, "geo:0,0?q=") }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("NEXT TURN", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(turnIcon, null, tint = accent, modifier = Modifier.size(26.dp))
                                Column {
                                    Text(
                                        text = navState.distance,
                                        color = textColor,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = navState.instruction,
                                        color = subTextColor,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Fuel",
                                    color = accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable { openMapsQuery(context, "geo:0,0?q=fuel+station") }
                                )
                                Text("•", color = subTextColor, fontSize = 10.sp)
                                Text(
                                    "Parking",
                                    color = accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable { openMapsQuery(context, "geo:0,0?q=parking") }
                                )
                            }
                        }
                    }

                    // OPEN STUDIO 3D HONDA FIT GP5 STAGE + HEADLIGHT / BRAKE LIGHT EFFECTS
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.68f)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height

                            drawOval(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        (if (hasCriticalAlert) Color.Red else accent).copy(alpha = if (isNightMode) 0.28f else 0.14f),
                                        Color.Transparent
                                    ),
                                    center = Offset(w * 0.50f, h * 0.80f),
                                    radius = w * 0.36f
                                ),
                                topLeft = Offset(w * 0.14f, h * 0.65f),
                                size = Size(w * 0.72f, h * 0.30f)
                            )

                            if (isNightMode) {
                                val beamPath = Path().apply {
                                    moveTo(w * 0.24f, h * 0.62f)
                                    lineTo(w * 0.02f, h * 0.88f)
                                    lineTo(w * 0.28f, h * 0.90f)
                                    close()
                                }
                                drawPath(
                                    path = beamPath,
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color(0xFFE0F2FE).copy(alpha = 0.22f),
                                            Color.White.copy(alpha = 0.45f)
                                        ),
                                        startX = w * 0.02f,
                                        endX = w * 0.28f
                                    )
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color(0xFFFF1744).copy(alpha = if (isBraking) 0.75f else 0.32f),
                                            Color.Transparent
                                        ),
                                        center = Offset(w * 0.78f, h * 0.55f),
                                        radius = if (isBraking) w * 0.14f else w * 0.09f
                                    ),
                                    radius = if (isBraking) w * 0.14f else w * 0.09f,
                                    center = Offset(w * 0.78f, h * 0.55f)
                                )
                            }
                        }

                        val engine = rememberEngine()
                        val modelLoader = rememberModelLoader(engine)
                        val cameraNode = rememberCameraNode(engine).apply {
                            position = Position(x = 0.0f, y = 0.22f, z = 1.48f)
                        }
                        val centerNode = rememberNode(engine)
                        val cameraManipulator = rememberCameraManipulator(
                            orbitHomePosition = cameraNode.worldPosition,
                            targetPosition = centerNode.worldPosition
                        )
                        val mainLightNode = rememberMainLightNode(engine) {
                            intensity = if (isNightMode) 82_000f else 125_000f
                        }

                        val carModelNode = remember {
                            ModelNode(
                                modelInstance = modelLoader.createModelInstance(
                                    assetFileLocation = "models/fit_gp5.glb"
                                ),
                                scaleToUnits = 1.95f
                            )
                        }

                        var currentAngle by remember { mutableFloatStateOf(0f) }
                        LaunchedEffect(isAutoRotate, speedKmh) {
                            while (isAutoRotate && speedKmh < 5) {
                                currentAngle = (currentAngle + 0.45f) % 360f
                                carModelNode.rotation = Rotation(y = currentAngle)
                                delay(16L)
                            }
                        }

                        Scene(
                            modifier = Modifier.fillMaxSize(),
                            engine = engine,
                            modelLoader = modelLoader,
                            cameraNode = cameraNode,
                            cameraManipulator = cameraManipulator,
                            mainLightNode = mainLightNode,
                            isOpaque = false,
                            childNodes = listOf(centerNode, carModelNode)
                        )
                    }
                }
            }

            // 3. BOTTOM 8-ICON DOCK
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cardColor)
                    .border(1.dp, borderColor, RoundedCornerShape(14.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockTab("Navigation", Icons.Default.Navigation, accent, isActive = true, modifier = Modifier.weight(1f)) {
                    openMapsQuery(context, "geo:0,0?q=")
                }
                DockDivider(borderColor)
                DockTab("Music", Icons.Default.MusicNote, textColor, isActive = false, modifier = Modifier.weight(1f)) {
                    launchPackage(context, "org.videolan.vlc")
                }
                DockDivider(borderColor)
                DockTab("Video", Icons.Default.PlayCircle, textColor, isActive = false, modifier = Modifier.weight(1f)) {
                    launchPackage(context, "com.google.android.youtube")
                }
                DockDivider(borderColor)
                DockTab("Phone", Icons.Default.Call, textColor, isActive = false, modifier = Modifier.weight(1f)) {
                    context.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                DockDivider(borderColor)
                DockTab("Radio", Icons.Default.Radio, textColor, isActive = false, modifier = Modifier.weight(1f)) {
                    launchPackage(context, "com.android.fmradio")
                }
                DockDivider(borderColor)
                DockTab("Connect", Icons.Default.Language, textColor, isActive = false, modifier = Modifier.weight(1f)) {
                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                DockDivider(borderColor)
                DockTab("Settings", Icons.Default.Settings, textColor, isActive = false, modifier = Modifier.weight(1f)) {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                DockDivider(borderColor)
                DockTab("Apps", Icons.Default.Apps, textColor, isActive = false, modifier = Modifier.weight(1f)) {
                    showAppDrawer = true
                }
            }
        }

        // APP DRAWER OVERLAY
        if (showAppDrawer) {
            AppDrawerOverlay(context = context, onDismiss = { showAppDrawer = false })
        }

        // OBD-II BLUETOOTH & DIAGNOSTICS OVERLAY
        if (showObdDialog) {
            ObdScannerOverlay(
                obdState = obdState,
                accent = accent,
                onDismiss = { showObdDialog = false }
            )
        }

        // HONDA FIT GP5 WELCOME SPLASH SCREEN
        AnimatedVisibility(
            visible = showSplash,
            enter = fadeIn(),
            exit = fadeOut(animationSpec = tween(500))
        ) {
            HondaWelcomeSplash(accent = accent, onSkip = { showSplash = false })
        }
    }
}

@Composable
fun HondaWelcomeSplash(accent: Color, onSkip: () -> Unit) {
    val alphaAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        alphaAnim.animateTo(1f, animationSpec = tween(900, easing = FastOutSlowInEasing))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040609))
            .clickable { onSkip() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Crisp Metallic Honda-style Emblem drawn on Canvas
            Canvas(modifier = Modifier.size(110.dp)) {
                val w = size.width
                val h = size.height
                val strokeColor = Color.White.copy(alpha = alphaAnim.value)

                // Outer Rounded Emblem Frame
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(w * 0.08f, h * 0.14f),
                    size = Size(w * 0.84f, h * 0.72f),
                    cornerRadius = CornerRadius(w * 0.18f, w * 0.18f),
                    style = Stroke(width = 7f)
                )

                // Classic Tapered "H" Emblem
                val hPath = Path().apply {
                    moveTo(w * 0.28f, h * 0.22f)
                    lineTo(w * 0.34f, h * 0.78f)
                    moveTo(w * 0.72f, h * 0.22f)
                    lineTo(w * 0.66f, h * 0.78f)
                    moveTo(w * 0.31f, h * 0.54f)
                    lineTo(w * 0.69f, h * 0.54f)
                }
                drawPath(
                    path = hPath,
                    color = strokeColor,
                    style = Stroke(width = 9f, cap = StrokeCap.Round)
                )
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "HONDA",
                color = Color.White.copy(alpha = alphaAnim.value),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 8.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "FIT GP5 • HYBRID",
                color = accent.copy(alpha = alphaAnim.value),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 4.sp
            )
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun ObdScannerOverlay(obdState: ObdState, accent: Color, onDismiss: () -> Unit) {
    val devices = remember { ObdManager.getPairedDevices() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEE07090D))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF131720))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("OBD-II BLUETOOTH (ELM327)", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text(obdState.statusText, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, null, tint = Color.White)
                }
            }

            // Live Telemetry Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ObdStatBox("ENGINE RPM", "${obdState.rpm}", accent, Modifier.weight(1f))
                ObdStatBox("COOLANT", "${obdState.coolantTemp} °C", if (obdState.coolantTemp > 105) Color.Red else Color(0xFF22C55E), Modifier.weight(1f))
                ObdStatBox("BATTERY", obdState.voltage, Color(0xFF38BDF8), Modifier.weight(1f))
            }

            if (obdState.isConnected) {
                // Connected View: Fault Code Scanner + Disconnect
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { ObdManager.scanFaultCodes() },
                            colors = ButtonDefaults.buttonColors(containerColor = accent)
                        ) {
                            Icon(Icons.Default.Warning, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan Fault Codes")
                        }
                        OutlinedButton(onClick = { ObdManager.disconnect() }) {
                            Text("Disconnect", color = Color.White)
                        }
                    }

                    if (obdState.faultCodes.isNotEmpty()) {
                        Text(
                            text = "Detected Codes: ${obdState.faultCodes.joinToString(", ")}",
                            color = Color(0xFFEF4444),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Text(
                            text = "Engine OK • Tap 'Scan Fault Codes' to check ECU.",
                            color = Color(0xFF9CA3AF),
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                // Paired Bluetooth Devices List
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Select Paired ELM327 / OBD-II Device:",
                        color = Color(0xFF9CA3AF),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    if (devices.isEmpty()) {
                        Text(
                            text = "No paired Bluetooth devices found. Pair your ELM327 in Android Bluetooth Settings first.",
                            color = Color(0xFFF59E0B),
                            fontSize = 13.sp
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(devices) { dev ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF1D2432))
                                        .clickable { ObdManager.connect(dev) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(dev.name ?: "Unknown Device", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Text("CONNECT", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ObdStatBox(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1B212E))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = Color(0xFF9CA3AF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = valueColor, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
    }
}

fun isNotificationAccessGranted(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    return flat != null && flat.contains(context.packageName)
}

@Composable
fun StudioBackgroundCanvas(
    isNightMode: Boolean,
    accent: Color,
    secondaryGlow: Color,
    alertAlpha: Float
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val horizonY = h * 0.72f

        if (isNightMode) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.16f + alertAlpha * 0.2f), Color.Transparent),
                    center = Offset(w * 0.65f, h * 0.56f),
                    radius = w * 0.42f
                ),
                radius = w * 0.42f,
                center = Offset(w * 0.65f, h * 0.56f)
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryGlow.copy(alpha = 0.08f), Color.Transparent),
                    center = Offset(w * 0.25f, h * 0.30f),
                    radius = w * 0.35f
                ),
                radius = w * 0.35f,
                center = Offset(w * 0.25f, h * 0.30f)
            )

            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E1218), Color(0xFF040507)),
                    startY = horizonY,
                    endY = h
                ),
                topLeft = Offset(0f, horizonY),
                size = Size(w, h - horizonY)
            )

            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        accent.copy(alpha = 0.45f),
                        secondaryGlow.copy(alpha = 0.35f),
                        Color.Transparent
                    )
                ),
                start = Offset(w * 0.20f, horizonY),
                end = Offset(w * 0.96f, horizonY),
                strokeWidth = 2.5f
            )
        } else {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFD8E0EA), Color(0xFFEEF2F6)),
                    startY = horizonY,
                    endY = h
                ),
                topLeft = Offset(0f, horizonY),
                size = Size(w, h - horizonY)
            )
            drawLine(
                color = Color.White.copy(alpha = 0.7f),
                start = Offset(0f, horizonY),
                end = Offset(w, horizonY),
                strokeWidth = 2f
            )
        }
    }
}

suspend fun fetchWeatherTemp(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
    try {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current_weather=true"
        val json = JSONObject(URL(url).readText())
        val temp = json.getJSONObject("current_weather").getDouble("temperature").roundToInt()
        "${temp}°C"
    } catch (_: Exception) {
        null
    }
}

@Composable
fun CircleTopButton(icon: ImageVector, bg: Color, border: Color, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
    }
}

@Composable
fun DockDivider(color: Color) {
    Box(modifier = Modifier.width(1.dp).height(26.dp).background(color))
}

@Composable
fun DockTab(label: String, icon: ImageVector, tint: Color, isActive: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (isActive) {
            Spacer(Modifier.height(2.dp))
            Box(modifier = Modifier.width(24.dp).height(2.dp).background(tint, RoundedCornerShape(1.dp)))
        }
    }
}

@Composable
fun AppDrawerOverlay(context: Context, onDismiss: () -> Unit) {
    val apps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        pm.queryIntentActivities(intent, 0)
            .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .sortedBy { it.name }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF0080A0E))
            .padding(18.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("All Apps", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, null, tint = Color.White)
                }
            }
            Spacer(Modifier.height(10.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(apps) { app ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF171C24))
                            .clickable {
                                launchPackage(context, app.packageName)
                                onDismiss()
                            }
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(app.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

fun launchPackage(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (intent != null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

fun openMapsQuery(context: Context, uriString: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
        setPackage("com.google.android.apps.maps")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {}
}

fun sendMediaKey(context: Context, keyCode: Int) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val eventTime = SystemClock.uptimeMillis()
    audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
    audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
}

fun bearingToDirection(bearing: Float): String {
    val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return dirs[((bearing / 45f).roundToInt() % 8 + 8) % 8]
}
