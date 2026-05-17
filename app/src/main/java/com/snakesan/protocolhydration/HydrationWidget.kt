package com.snakesan.protocolhydration

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.util.Calendar

class HydrationWidget : GlanceAppWidget() {
    
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val db = HydrationDatabase.getDatabase(context)
            val prefs = context.getSharedPreferences("hydration_config", Context.MODE_PRIVATE)

            val hydrationTarget = prefs.getFloat("target", 3250f)
            val activeStart = prefs.getFloat("start", 8f)
            val activeEnd = prefs.getFloat("end", 22f)

            val c = Calendar.getInstance()
            val todayId = (c.get(Calendar.YEAR) * 1000) + c.get(Calendar.DAY_OF_YEAR)
            val currentMins = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)

            var currentCount = 0
            kotlinx.coroutines.runBlocking {
                val stats = db.hydrationDao().getDailyStats(todayId)
                currentCount = stats?.count ?: 0
            }

            val telemetry = HydrationMath.calculateTelemetry(
                currentMins, currentCount, hydrationTarget, activeStart, activeEnd
            )

            WidgetContent(telemetry, hydrationTarget)
        }
    }

    @Composable
    private fun WidgetContent(telemetry: HydrationMath.HydrationTelemetry, targetMl: Float) {
        val size = LocalSize.current
        val isWide = size.width > 200.dp

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Color(0xFF050505))
                .padding(12.dp)
        ) {
            if (isWide) {
                // WIDE LAYOUT
                Row(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WidgetHeaderWrapper()
                        Spacer(GlanceModifier.height(8.dp))
                        WidgetMeter(telemetry, targetMl)
                    }
                    Spacer(GlanceModifier.width(16.dp))
                    Column(modifier = GlanceModifier.width(80.dp)) {
                        WidgetButtons()
                    }
                }
            } else {
                // SQUARE/TALL LAYOUT
                Column(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                    horizontalAlignment = Alignment.Horizontal.CenterHorizontally
                ) {
                    WidgetHeaderWrapper()
                    Spacer(GlanceModifier.height(8.dp))
                    WidgetMeter(telemetry, targetMl)
                    Spacer(GlanceModifier.defaultWeight())
                    WidgetButtons()
                }
            }
        }
    }

    @Composable
    private fun WidgetHeaderWrapper() {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "HYDRATION",
                style = TextStyle(color = ColorProvider(NeonGreen), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            )
        }
    }

    @Composable
    private fun WidgetMeter(telemetry: HydrationMath.HydrationTelemetry, targetMl: Float) {
        val expectedPct = (telemetry.expectedMl / targetMl).coerceIn(0f, 1f)
        val actualPct = (telemetry.actualMl / targetMl).coerceIn(0f, 1f)
        val tailColor = if (telemetry.isCriticalDrift) NeonPink else DarkNeonGreen

        Column(modifier = GlanceModifier.fillMaxWidth()) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .background(Color(0xFF0A0A0A))
            ) {
                LinearProgressIndicator(
                    progress = expectedPct,
                    color = ColorProvider(tailColor),
                    backgroundColor = ColorProvider(Color.Transparent),
                    modifier = GlanceModifier.fillMaxSize()
                )
                
                LinearProgressIndicator(
                    progress = actualPct,
                    color = ColorProvider(NeonGreen),
                    backgroundColor = ColorProvider(Color.Transparent),
                    modifier = GlanceModifier.fillMaxSize()
                )
            }
            
            Spacer(GlanceModifier.height(4.dp))
            
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(
                    text = "${telemetry.actualMl} / ${targetMl.toInt()}",
                    style = TextStyle(color = ColorProvider(Color.Gray), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }

    @Composable
    private fun WidgetButtons() {
        val context = LocalContext.current
        val mainIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // SINGLE OPEN APP BUTTON
            Box(
                modifier = GlanceModifier
                    .height(36.dp)
                    .fillMaxWidth()
                    .background(NeonGreen) 
                    .clickable(actionStartActivity(mainIntent)),
                contentAlignment = Alignment.Center
            ) {
                Text("OPEN", style = TextStyle(color = ColorProvider(Color.Black), fontSize = 12.sp, fontWeight = FontWeight.Bold))
            }
        }
    }
}
