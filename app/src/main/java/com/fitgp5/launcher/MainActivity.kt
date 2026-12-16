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
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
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
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberNode
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class LauncherStyle(val label: String, val accent: Color) {
    CLASSIC("Classic", Color(0xFFFF6D00)),
    SPORT("Sport", Color(0xFFE53935)),
    SKYLINE("Skyline", Color(0xFFFF9100))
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

        val systemNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        setContent {
            // Default to Night studio look if system is night, or toggle anytime
            FitGP5LauncherApp(initialNightMode = true)
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun FitGP5LauncherApp(initialNightMode: Boolean) {
    val context = LocalContext.current
    var isNightMode by remember { mutableStateOf(initialNightMode) }
    var currentStyle by remember { mutableStateOf(LauncherStyle.CLASSIC) }
    var showAppDrawer by remember { mutableStateOf(false) }

    // GPS Telemetry
    var speedKmh by remember { mutableIntStateOf(0) }
    var tripKm by remember { mutableFloatStateOf(0f) }
    var driveMinutes by remember { mutableIntStateOf(0) }
    var heading by remember { mutableStateOf("E") }
    var speedLimit by remember { mutableIntStateOf(80) }
    var lastAlertTime by remember { mutableLongStateOf(0L) }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasLocationPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasLocationPermission) {
            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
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
            val cal = Calendar.getInstance()
            val hour = cal.get(Calendar.HOUR_OF_DAY)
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

    // Live GPS Listener + Speed Alert Chime
    DisposableEffect(hasLocationPermission) {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var lastLocation: Location? = null
        val listener = LocationListener { loc ->
            val kmh = (loc.speed * 3.6f).roundToInt()
            speedKmh = kmh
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

    // Theme Palette (Matches Screenshot Dark Studio & Light Studio)
    val bgTop = if (isNightMode) Color(0xFF0A0C10) else Color(0xFFE9EDF2)
    val bgBottom = if (isNightMode) Color(0xFF050608) else Color(0xFFF6F8FA)
    val cardColor = if (isNightMode) Color(0xFF13161B).copy(alpha = 0.86f) else Color.White.copy(alpha = 0.88f)
    val borderColor = if (isNightMode) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val textColor = if (isNightMode) Color(0xFFF3F4F6) else Color(0xFF111827)
    val subTextColor = if (isNightMode) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val accent = currentStyle.accent

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
    ) {
        // Subtle Ambient Studio Glow behind the Car (just like the reference)
        if (isNightMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(1150f, 620f),
                            radius = 650f
                        )
                    )
            )
        }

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
                    // Left: Home Icon + Greeting + Date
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

                    // Center: Clean Clock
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

                    // Right: Radio, Style, Night/Day Pill
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircleTopButton(Icons.Default.Radio, cardColor, borderColor, textColor) {
                            launchPackage(context, "com.android.fmradio")
                        }
                        CircleTopButton(Icons.Default.Palette, cardColor, borderColor, accent) {
                            val next = (currentStyle.ordinal + 1) % LauncherStyle.entries.size
                            currentStyle = LauncherStyle.entries[next]
                        }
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
                                tint = textColor,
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
                // LEFT: SEGMENTED LED SPEEDOMETER CARD
                Column(
                    modifier = Modifier
                        .weight(0.30f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cardColor)
                        .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("SPEED", color = subTextColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        Text("LIM $speedLimit", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    // Segmented LED Gauge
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
                                    i < activeTicks && speedKmh > speedLimit -> Color(0xFFEF4444)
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
                        }
                    }

                    // Bottom Row: TRIP | DRIVE | HEADING
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("TRIP", color = subTextColor, fontSize = 9.sp, letterSpacing = 0.5.sp)
                            Text(String.format("%.1f km", tripKm), color = textColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("DRIVE", color = subTextColor, fontSize = 9.sp, letterSpacing = 0.5.sp)
                            Text("$driveMinutes min", color = textColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("HEADING", color = subTextColor, fontSize = 9.sp, letterSpacing = 0.5.sp)
                            Text(heading, color = textColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // RIGHT AREA: TOP WIDGETS + OPEN 3D CAR STAGE
                Column(
                    modifier = Modifier
                        .weight(0.70f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // TOP WIDGETS ROW (MUSIC + NEXT TURN)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.32f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // MUSIC CARD (Matches Screenshot Layout)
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
                            // Album Art Box
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isNightMode) Color(0xFF1F242D) else Color(0xFFE5E7EB))
                                    .clickable { launchPackage(context, "org.videolan.vlc") },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.MusicNote, null, tint = subTextColor, modifier = Modifier.size(26.dp))
                            }

                            // Track Info & Progress Bar
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { launchPackage(context, "org.videolan.vlc") },
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text("MUSIC", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Text("VLC Player", color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Tap to play", color = subTextColor, fontSize = 11.sp, maxLines = 1)
                                Spacer(Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(subTextColor.copy(alpha = 0.25f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.35f)
                                            .fillMaxHeight()
                                            .background(accent)
                                    )
                                }
                            }

                            // Media Controls (Orange-ringed Play/Pause)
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
                                    Icon(Icons.Default.PlayArrow, null, tint = textColor, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.SkipNext, null, tint = textColor, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        // NEXT TURN / QUICK NAV CARD
                        Column(
                            modifier = Modifier
                                .weight(0.95f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardColor)
                                .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                                .clickable { openMapsQuery(context, "geo:0,0?q=") }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("NEXT TURN", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.TurnRight, null, tint = accent, modifier = Modifier.size(26.dp))
                                Column {
                                    Text("Google Maps", color = textColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text("Tap to navigate", color = subTextColor, fontSize = 10.sp, maxLines = 1)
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

                    // OPEN STUDIO 3D HONDA FIT GP5 STAGE (No Box Border!)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.68f)
                    ) {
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
                            intensity = if (isNightMode) 75_000f else 125_000f
                        }

                        Scene(
                            modifier = Modifier.fillMaxSize(),
                            engine = engine,
                            modelLoader = modelLoader,
                            cameraNode = cameraNode,
                            cameraManipulator = cameraManipulator,
                            mainLightNode = mainLightNode,
                            isOpaque = false,
                            childNodes = listOf(
                                centerNode,
                                rememberNode(engine) {
                                    addChildNode(
                                        ModelNode(
                                            modelInstance = modelLoader.createModelInstance(
                                                assetFileLocation = "models/fit_gp5.glb"
                                            ),
                                            scaleToUnits = 1.95f
                                        )
                                    )
                                }
                            )
                        )
                    }
                }
            }

            // 3. BOTTOM 8-ICON DOCK (Matches Screenshot)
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
