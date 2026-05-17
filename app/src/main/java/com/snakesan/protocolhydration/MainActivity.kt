package com.snakesan.protocolhydration

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    lateinit var db: HydrationDatabase

    private fun getTodayId(): Int {
        val c = Calendar.getInstance()
        return (c.get(Calendar.YEAR) * 1000) + c.get(Calendar.DAY_OF_YEAR)
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        // Opt-in UX. If they say no, the worker just catches the exception silently.
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Protocol Hydration Alerts"
            val descriptionText = "Critical drift warnings"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel("protocol_hydration_channel", name, importance).apply {
                description = descriptionText
            }
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = HydrationDatabase.getDatabase(this)

        // --- SETUP NOTIFICATIONS ---
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // --- SCHEDULE 15-MINUTE BACKGROUND POLL ---
        // Keeps the widget's time-based arithmetic marching forward
        val syncRequest = PeriodicWorkRequestBuilder<WidgetSyncWorker>(
            15, TimeUnit.MINUTES
        ).build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "WidgetSyncTicker",
            ExistingPeriodicWorkPolicy.KEEP,
            syncRequest
        )

        setContent {
            NeonTheme {
                HydrationOrchestrator(this)
            }
        }
    }

    // --- SYNC ON FOCUS LOST ---
    // Forces the widget to update the exact moment you minimize the app
    override fun onPause() {
        super.onPause()
        lifecycleScope.launch(Dispatchers.IO) {
            HydrationWidget().updateAll(applicationContext)
        }
    }

    fun saveConfig(target: Float, start: Float, end: Float) {
        val prefs = getSharedPreferences("hydration_config", Context.MODE_PRIVATE)
        prefs.edit()
            .putFloat("target", target)
            .putFloat("start", start)
            .putFloat("end", end)
            .apply()
    }

    fun loadConfig(): FloatArray {
        val prefs = getSharedPreferences("hydration_config", Context.MODE_PRIVATE)
        return floatArrayOf(
            prefs.getFloat("target", 3250f),
            prefs.getFloat("start", 8f),
            prefs.getFloat("end", 22f)
        )
    }

    suspend fun loadTodayCount(): Int {
        val stats = db.hydrationDao().getDailyStats(getTodayId())
        return stats?.count ?: 0
    }

    suspend fun updateTodayCount(newCount: Int) {
        db.hydrationDao().setDailyStats(
            DailyHydration(dayId = getTodayId(), count = newCount)
        )
    }

    fun wipeToday(onComplete: () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO) {
            db.hydrationDao().clearDay(getTodayId())
            HydrationWidget().updateAll(this@MainActivity)
            withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun wipeAll(onComplete: () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO) {
            db.hydrationDao().nukeAll()
            HydrationWidget().updateAll(this@MainActivity)
            withContext(Dispatchers.Main) { onComplete() }
        }
    }
}

val DarkNeonGreen = Color(0xFF003311)

@Composable
fun HydrationOrchestrator(activity: MainActivity) {
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    // --- LIVE STATE ---
    var hydrationCount by remember { mutableIntStateOf(0) }
    var hydrationTarget by remember { mutableFloatStateOf(3250f) }
    var activeStart by remember { mutableFloatStateOf(8f) }
    var activeEnd by remember { mutableFloatStateOf(22f) }

    var telemetry by remember { 
        mutableStateOf(HydrationMath.calculateTelemetry(0, 0, 3250f, 8f, 22f)) 
    }

    // --- INITIAL LOAD ---
    LaunchedEffect(Unit) {
        val config = activity.loadConfig()
        hydrationTarget = config[0]
        activeStart = config[1]
        activeEnd = config[2]
        
        hydrationCount = withContext(Dispatchers.IO) { activity.loadTodayCount() }
    }

    // --- AUTOSAVE CONFIG EXPLICITLY ---
    LaunchedEffect(hydrationTarget, activeStart, activeEnd) {
        delay(1000) // Debounce sliders
        activity.saveConfig(hydrationTarget, activeStart, activeEnd)
        coroutineScope.launch(Dispatchers.IO) { HydrationWidget().updateAll(activity) }
    }

    // --- MATH TICKER ---
    LaunchedEffect(hydrationCount, hydrationTarget, activeStart, activeEnd) {
        while (isActive) {
            val now = Calendar.getInstance()
            val currentMins = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            telemetry = HydrationMath.calculateTelemetry(
                currentMins, hydrationCount, hydrationTarget, activeStart, activeEnd
            )
            delay(15000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ProtocolBg)
            .statusBarsPadding()
            .verticalScroll(scrollState)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(8.dp))
        Text("PROTOCOL: HYDRATION", color = NeonGreen, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Text("STANDALONE MODULE", color = Color.Gray, fontSize = 10.sp, letterSpacing = 2.sp)

        Spacer(Modifier.height(30.dp))

        // --- SYSTEM STATUS & DRIFT ---
        val statusText = when {
            telemetry.isCriticalDrift -> "CRITICAL DRIFT: 20%+ DEFICIT"
            telemetry.driftPercentage > 0f -> "WARNING: SYSTEM DRIFTING"
            else -> "SYSTEM OPTIMAL"
        }
        val statusColor = if (telemetry.isCriticalDrift) NeonPink else NeonGreen

        Text(text = statusText, color = statusColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        
        Spacer(Modifier.height(8.dp))
        
        IntakeMeter(telemetry = telemetry, targetMl = hydrationTarget, modifier = Modifier.fillMaxWidth().height(20.dp))
        
        Spacer(Modifier.height(8.dp))
        
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = "CURRENT: ${telemetry.actualMl}ml", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(text = "TARGET: ${hydrationTarget.toInt()}ml", color = Color.Gray, fontSize = 12.sp)
        }

        Spacer(Modifier.height(40.dp))

        // --- ADD DOSE BUTTON ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clip(CutCornerShape(8.dp))
                .background(NeonGreen.copy(alpha = 0.1f))
                .border(1.dp, NeonGreen.copy(alpha = 0.5f), CutCornerShape(8.dp))
                .clickable { 
                    hydrationCount++
                    coroutineScope.launch(Dispatchers.IO) { 
                        activity.updateTodayCount(hydrationCount) 
                        HydrationWidget().updateAll(activity)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text("ADD 250ML DOSE", color = NeonGreen, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 16.sp)
        }

        Spacer(Modifier.height(30.dp))

        // --- CONFIGURATION MODULE ---
        ExpandableSysCard(title = "CYCLE CONFIGURATION", color = NeonGreen) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("TARGET VOL", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("${hydrationTarget.toInt()}mL", color = NeonGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = hydrationTarget,
                onValueChange = { hydrationTarget = it },
                valueRange = 2500f..4000f,
                steps = 5, 
                colors = SliderDefaults.colors(thumbColor = Color.LightGray, activeTrackColor = Color.DarkGray)
            )

            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("MAINTENANCE WINDOW", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("${activeStart.toInt()}:00 - ${activeEnd.toInt()}:00", color = NeonGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            RangeSlider(
                value = activeStart..activeEnd,
                onValueChange = { activeStart = it.start; activeEnd = it.endInclusive },
                valueRange = 0f..24f,
                colors = SliderDefaults.colors(thumbColor = Color.LightGray, activeTrackColor = Color.DarkGray)
            )
        }

        Spacer(Modifier.weight(1f, fill = false))
        Spacer(Modifier.height(40.dp))

        // --- DATA GOVERNANCE MODULE ---
        var isAdminRevealed by remember { mutableStateOf(false) }

        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(CutCornerShape(bottomEnd = 12.dp))
                    .background(if (isAdminRevealed) NeonPink.copy(alpha = 0.2f) else Color.DarkGray.copy(alpha = 0.3f))
                    .clickable { isAdminRevealed = !isAdminRevealed },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = if (isAdminRevealed) "ADMIN // DATA_GOVERNANCE" else "ADMIN // SYSTEM_TOOLS",
                    color = if (isAdminRevealed) NeonPink else Color.Gray,
                    fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                    modifier = Modifier.padding(start = 16.dp)
                )
            }

            AnimatedVisibility(visible = isAdminRevealed) {
                Column(
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF050A0A)).border(1.dp, NeonPink.copy(alpha=0.3f)).padding(16.dp)
                ) {
                    Text("SYSTEM WIPE", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth().height(40.dp)
                            .background(Color.DarkGray.copy(alpha=0.3f))
                            .clickable { activity.wipeToday { hydrationCount = 0 } },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("WIPE TODAY (${telemetry.actualMl}ML)", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    Spacer(Modifier.height(20.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.DarkGray))
                    Spacer(Modifier.height(20.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth().height(50.dp).clip(CutCornerShape(8.dp))
                            .background(Color.Red.copy(alpha = 0.2f)).border(1.dp, Color.Red, CutCornerShape(8.dp))
                            .clickable { activity.wipeAll { hydrationCount = 0 } },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("FACTORY RESET (WIPE ALL DATA)", color = Color.Red, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                }
            }
        }
    }
}

// --- VISUALIZATION METER ---
@Composable
fun IntakeMeter(telemetry: HydrationMath.HydrationTelemetry, targetMl: Float, modifier: Modifier = Modifier) {
    val expectedPct = (telemetry.expectedMl / targetMl).coerceIn(0f, 1f)
    val actualPct = (telemetry.actualMl / targetMl).coerceIn(0f, 1f)

    val animatedActual by animateFloatAsState(targetValue = actualPct, label = "ActualAnim")
    val animatedExpected by animateFloatAsState(targetValue = expectedPct, label = "ExpectedAnim")
    
    val tailColor = if (telemetry.isCriticalDrift) NeonPink else DarkNeonGreen

    Box(
        modifier = modifier
            .clip(CutCornerShape(4.dp))
            .background(Color(0xFF0A0A0A))
            .border(1.dp, Color.DarkGray, CutCornerShape(4.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animatedExpected)
                .background(tailColor)
        )
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animatedActual)
                .background(NeonGreen)
        )
    }
}

// --- COLLAPSIBLE CARD ---
@Composable
fun ExpandableSysCard(title: String, color: Color, content: @Composable () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp))
            .background(Color.DarkGray.copy(alpha = 0.1f))
            .border(1.dp, if(expanded) color else Color.DarkGray, CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp))
            .clickable { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(title, color = color, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Text(if (expanded) "-" else "+", color = Color.Gray, fontWeight = FontWeight.Bold)
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(top = 16.dp)) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.DarkGray))
                    Spacer(Modifier.height(16.dp))
                    content()
                }
            }
        }
    }
}
