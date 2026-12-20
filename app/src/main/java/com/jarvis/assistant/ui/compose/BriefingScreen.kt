package com.jarvis.assistant.ui.compose

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.systemBars

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.util.BriefingHelper
import com.jarvis.assistant.util.SettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun BriefingScreen(
    onBack: () -> Unit,
    onSpeak: (String) -> Unit
) {
    val context = LocalContext.current
    val pt = SettingsManager(context).getAssistantLanguage().startsWith("pt", true)
    fun tr(portuguese: String, english: String) = if (pt) portuguese else english
    var title by remember { mutableStateOf(tr("A preparar…", "Preparing…")) }
    var body by remember { mutableStateOf(tr("A preparar o teu resumo diário…", "Preparing your daily briefing…")) }
    var battery by remember { mutableStateOf<Int?>(null) }
    var online by remember { mutableStateOf(false) }
    var pending by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick) {
        loading = true
        body = tr("A preparar o teu resumo diário…", "Preparing your daily briefing…")
        val result = withContext(Dispatchers.IO) {
            try {
                BriefingHelper(context).build(includeWeather = true)
            } catch (e: Exception) {
                BriefingHelper.Briefing(
                    text = tr("Não consegui preparar o resumo diário.", "Daily briefing unavailable."),
                    parts = emptyList()
                )
            }
        }
        title = result.parts.firstOrNull() ?: tr("Resumo diário", "Daily briefing")
        body = result.parts.drop(1).joinToString(" ").ifBlank { result.text }
        pending = result.pending
        battery = result.battery
        online = result.online
        loading = false
    }

    JarvisScreenBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
        JarvisScreenHeader(
            title = tr("Resumo do dia", "Today’s briefing"),
            subtitle = tr("O teu resumo diário", "Your summary for today"),
            onBack = onBack,
            trailing = { JarvisStatusPill(tr("Resumo local", "Local briefing"), JColors.Cyan) }
        )

        Spacer(Modifier.height(14.dp))

        // Companion chip
        GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = (if (online) JColors.Green else JColors.Cyan).copy(alpha = 0.55f)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (loading) tr("A verificar ligação…", "Checking connection…") else if (online) tr("●  INTERNET ATIVA", "●  NETWORK ONLINE") else tr("●  SEM INTERNET", "●  NETWORK OFFLINE"), color = if (online) JColors.Green else JColors.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif, modifier = Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(12.dp))

        // Main briefing card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    title.ifBlank { tr("Bom dia.", "Good day.") },
                    color = JColors.Text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    body,
                    color = JColors.CyanBright.copy(alpha = 0.92f),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.SansSerif,
                    lineHeight = 18.sp
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Pending + Score
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassCard(modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(14.dp)) {
                    Text("◷", color = Color(0xFFA78BFA), fontSize = 18.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(tr("PENDENTES", "PENDING"), color = JColors.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
                    Text("$pending", color = JColors.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
                    Text(tr("tarefas / lembretes", "tasks / reminders"), color = JColors.CyanSoft, fontSize = 10.sp, fontFamily = FontFamily.SansSerif)
                }
            }
            GlassCard(modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(14.dp)) {
                    Text("◎", color = JColors.Green, fontSize = 18.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(tr("BATERIA", "BATTERY"), color = JColors.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
                    Text(if (loading) "…" else battery?.let { "$it%" } ?: "—", color = JColors.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
                    Text(tr("carga atual", "current charge"), color = JColors.CyanSoft, fontSize = 10.sp, fontFamily = FontFamily.SansSerif)
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        GlassButton(
            text = if (loading) tr("A PREPARAR…", "PREPARING…") else tr("ATUALIZAR RESUMO", "REFRESH BRIEFING"),
            onClick = { if (!loading) tick++ },
            filled = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        GlassButton(
            text = tr("🔊  LER EM VOZ ALTA", "🔊  READ ALOUD"),
            onClick = {
                if (body.isNotBlank() && !loading) onSpeak("$title $body")
                else if (!loading) {
                    tick++
                }
            },
            filled = false,
            modifier = Modifier.fillMaxWidth()
        )

        }
    }
}

