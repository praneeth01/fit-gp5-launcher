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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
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
import kotlin.math.roundToInt

enum class LauncherStyle(val label: String, val accent: Color) {
    CLASSIC("Classic", Color(0xFFFF6D00)),
    SPORT("Sport", Color(0xFFE53935)),
    SKYLINE("Skyline", Color(0xFFFF9100))
}

data class InstalledApp(val name: String, val packageName: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val systemNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        setContent {
            FitGP5LauncherApp(initialNightMode = systemNight)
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
    var heading by remember { mutableStateOf("N") }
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

    // Clock
    var timeText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            timeText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
            dateText = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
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

    val bgColor = if (isNightMode) Color(0xFF0A0C10) else Color(0xFFECEFF4)
    val cardColor = if (isNightMode) Color(0xFF141820).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.9f)
    val textColor = if (isNightMode) Color.White else Color(0xFF111827)
    val subTextColor = if (isNightMode) Color(0xFF9CA3AF) else Color(0xFF4B5563)
    val accent = currentStyle.accent

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .padding(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {

            // TOP BAR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Honda Fit GP5", color = textColor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(dateText, color = subTextColor, fontSize = 12.sp)
                }

                Text(timeText, color = textColor, fontSize = 28.sp, fontWeight = FontWeight.Bold)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Style Switcher
                    Surface(
                        color = cardColor,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                            .clickable {
                                val next = (currentStyle.ordinal + 1) % LauncherStyle.entries.size
                                currentStyle = LauncherStyle.entries[next]
                            }
                    ) {
                        Text(
                            text = currentStyle.label,
                            color = accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }

                    // Day / Night & Headlights Toggle
                    Surface(
                        color = cardColor,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .border(1.dp, subTextColor.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                            .clickable { isNightMode = !isNightMode }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isNightMode) Icons.Default.Nightlight else Icons.Default.WbSunny,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isNightMode) "NIGHT" else "DAY",
                                color = textColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // MAIN DASHBOARD ROW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // LEFT: GPS SPEEDOMETER CARD
                Column(
                    modifier = Modifier
                        .weight(0.32f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(cardColor)
                        .border(1.dp, subTextColor.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("GPS SPEED", color = subTextColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("LIMIT $speedLimit", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(170.dp)) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val sweep = (speedKmh.coerceAtMost(180) / 180f) * 240f
                            drawArc(
                                color = subTextColor.copy(alpha = 0.2f),
                                startAngle = 150f,
                                sweepAngle = 240f,
                                useCenter = false,
                                style = Stroke(width = 18f, cap = StrokeCap.Round),
                                topLeft = Offset(14f, 14f),
                                size = Size(size.width - 28f, size.height - 28f)
                            )
                            drawArc(
                                color = if (speedKmh > speedLimit) Color.Red else Color(0xFF22C55E),
                                startAngle = 150f,
                                sweepAngle = sweep,
                                useCenter = false,
                                style = Stroke(width = 18f, cap = StrokeCap.Round),
                                topLeft = Offset(14f, 14f),
                                size = Size(size.width - 28f, size.height - 28f)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$speedKmh", color = textColor, fontSize = 48.sp, fontWeight = FontWeight.ExtraBold)
                            Text("KM/H", color = subTextColor, fontSize = 13.sp)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("TRIP", color = subTextColor, fontSize = 11.sp)
                            Text(String.format("%.1f km", tripKm), color = textColor, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("HEADING", color = subTextColor, fontSize = 11.sp)
                            Text(heading, color = textColor, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // CENTER & RIGHT
                Column(
                    modifier = Modifier
                        .weight(0.68f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // TOP WIDGETS ROW: MUSIC (VLC) + 1-TAP NAVIGATION
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // VLC / MEDIA CONTROL CARD
                        Row(
                            modifier = Modifier
                                .weight(1.2f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(20.dp))
                                .background(cardColor)
                                .border(1.dp, subTextColor.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.clickable { launchPackage(context, "org.videolan.vlc") }) {
                                Text("VLC / MEDIA", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text("Tap to open VLC", color = textColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("Steering Keys Ready", color = subTextColor, fontSize = 12.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }) {
                                    Icon(Icons.Default.SkipPrevious, null, tint = textColor)
                                }
                                IconButton(
                                    onClick = { sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
                                    modifier = Modifier.background(accent, CircleShape)
                                ) {
                                    Icon(Icons.Default.PlayArrow, null, tint = Color.White)
                                }
                                IconButton(onClick = { sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT) }) {
                                    Icon(Icons.Default.SkipNext, null, tint = textColor)
                                }
                            }
                        }

                        // 1-TAP NAVIGATION CARD
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(20.dp))
                                .background(cardColor)
                                .border(1.dp, subTextColor.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("QUICK NAVIGATION", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickNavChip("Maps", Icons.Default.Navigation, accent) {
                                    openMapsQuery(context, "geo:0,0?q=")
                                }
                                QuickNavChip("Fuel", Icons.Default.LocalGasStation, accent) {
                                    openMapsQuery(context, "geo:0,0?q=fuel+station")
                                }
                                QuickNavChip("Parking", Icons.Default.LocalParking, accent) {
                                    openMapsQuery(context, "geo:0,0?q=parking")
                                }
                            }
                        }
                    }

                    // HONDA FIT GP5 3D STAGE (360° Touch Rotation)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.verticalGradient(
                                    if (isNightMode) listOf(Color(0xFF141820), Color(0xFF05070A))
                                    else listOf(Color(0xFFDDE3EC), Color(0xFFF3F6FA))
                                )
                            )
                            .border(1.dp, subTextColor.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                    ) {
                        val engine = rememberEngine()
                        val modelLoader = rememberModelLoader(engine)
                        val cameraNode = rememberCameraNode(engine).apply {
                            position = Position(x = 0.0f, y = 0.45f, z = 2.1f)
                        }
                        val centerNode = rememberNode(engine)
                        val cameraManipulator = rememberCameraManipulator(
                            orbitHomePosition = cameraNode.worldPosition,
                            targetPosition = centerNode.worldPosition
                        )
                        val mainLightNode = rememberMainLightNode(engine) {
                            intensity = if (isNightMode) 65_000f else 120_000f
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
                                            scaleToUnits = 1.65f
                                        )
                                    )
                                }
                            )
                        )

                        // Bottom Label Overlay
                        Text(
                            text = if (isNightMode) "HONDA FIT GP5 • NIGHT MODE" else "HONDA FIT GP5 • DRAG TO ROTATE 360°",
                            color = if (isNightMode) accent else subTextColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp)
                        )
                    }
                }
            }

            // BOTTOM DOCK
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(cardColor)
                    .border(1.dp, subTextColor.copy(alpha = 0.2f), RoundedCornerShape(18.dp)),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockItem("Maps", Icons.Default.Navigation, textColor) { openMapsQuery(context, "geo:0,0?q=") }
                DockItem("VLC", Icons.Default.MusicNote, textColor) { launchPackage(context, "org.videolan.vlc") }
                DockItem("YouTube", Icons.Default.PlayCircle, textColor) { launchPackage(context, "com.google.android.youtube") }
                DockItem("Phone", Icons.Default.Call, textColor) {
                    context.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                DockItem("Settings", Icons.Default.Settings, textColor) {
                    context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                DockItem("Apps", Icons.Default.Apps, accent) { showAppDrawer = true }
            }
        }

        // APP DRAWER OVERLAY
        if (showAppDrawer) {
            AppDrawerOverlay(
                context = context,
                onDismiss = { showAppDrawer = false }
            )
        }
    }
}

@Composable
fun QuickNavChip(label: String, icon: ImageVector, accent: Color, onClick: () -> Unit) {
    Surface(
        color = accent.copy(alpha = 0.15f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun DockItem(label: String, icon: ImageVector, tint: Color, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Text(label, color = tint, fontSize = 11.sp)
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
            .background(Color(0xEE0A0C10))
            .padding(20.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("All Apps", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, null, tint = Color.White)
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(apps) { app ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF1C2230))
                            .clickable {
                                launchPackage(context, app.packageName)
                                onDismiss()
                            }
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(app.name, color = Color.White, fontSize = 13.sp, maxLines = 1)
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
