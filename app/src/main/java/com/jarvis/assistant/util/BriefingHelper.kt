package com.jarvis.assistant.util

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Daily status report generated locally, in the chosen language. */
class BriefingHelper(private val context: Context) {
    private val pt get() = SettingsManager(context).getAssistantLanguage().startsWith("pt", true)
    private val locale = Locale("pt", "PT")
    data class Briefing(
        val text: String,
        val parts: List<String>,
        val pending: Int = 0,
        val battery: Int? = null,
        val online: Boolean = false
    )
    private data class Battery(val percent: Int, val charging: Boolean)

    suspend fun build(includeWeather: Boolean = true): Briefing = withContext(Dispatchers.IO) {
        val parts = mutableListOf<String>()
        val pending = PortugueseCommands(context).pendingCount()
        val battery = battery()
        val online = runCatching { NetworkStatusManager(context).isOnline() }.getOrDefault(false)
        parts += greeting()
        parts += if (pt) "São ${SimpleDateFormat("HH:mm", locale).format(Date())}." else
            "The time is ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())}."
        battery?.let { parts += batteryLine(it) }
        parts += if (pt) {
            if (online) "Ligação à internet ativa." else "Sem internet. Os comandos locais continuam disponíveis."
        } else {
            if (online) "Network online." else "You are offline — local systems only."
        }
        calendarLine()?.let { parts += it }
        if (pt) parts += when (pending) {
            0 -> "Não tens tarefas nem lembretes pendentes."
            1 -> "Tens um registo de tarefa ou lembrete pendente."
            else -> "Tens $pending tarefas ou lembretes pendentes."
        }
        if (includeWeather && online) weatherLine()?.let { parts += it }
        memoryLine()?.let { parts += it }
        securityLine()?.let { parts += it }
        parts += if (pt) "Estou ao teu dispor." else "Ready for your orders."
        Briefing(parts.joinToString(" "), parts, pending, battery?.percent, online)
    }

    private fun greeting(): String {
        val name = runCatching { SettingsManager(context).getUserName().trim() }.getOrDefault("")
        val memoryName = runCatching { com.jarvis.assistant.memory.JarvisMemory(context).getAddressAs().trim() }.getOrDefault("")
        val who = listOf(name, memoryName).firstOrNull { it.isNotBlank() && it.lowercase(Locale.ROOT) !in setOf("user", "sir", "senhor") }
            ?: if (pt) "senhor" else "sir"
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val salutation = if (pt) when (hour) {
            in 5..11 -> "Bom dia"
            in 12..18 -> "Boa tarde"
            else -> "Boa noite"
        } else when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Hello"
        }
        return "$salutation, $who."
    }

    private fun battery(): Battery? = try {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (status == null) null else {
            val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val st = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level < 0) null else Battery((level * 100 / scale).coerceIn(0, 100),
                st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
        }
    } catch (_: Exception) { null }

    private fun batteryLine(battery: Battery): String {
        val pct = battery.percent
        return if (pt) when {
            pct <= 15 && !battery.charging -> "A bateria está a $pct por cento. Recomendo que carregues o tablet."
            pct <= 25 && !battery.charging -> "Bateria fraca, a $pct por cento."
            battery.charging -> "Bateria a $pct por cento, em carregamento."
            else -> "A bateria encontra-se a $pct por cento."
        } else when {
            pct <= 15 && !battery.charging -> "Battery critical at $pct percent — I recommend charging soon."
            pct <= 25 && !battery.charging -> "Battery low at $pct percent."
            battery.charging -> "Battery $pct percent, charging."
            else -> "Battery $pct percent."
        }
    }

    private fun calendarLine(): String? {
        return try {
            val helper = CalendarHelper(context)
            if (!helper.hasPermission()) return if (pt) "Não tenho acesso ao calendário." else "Calendar permission is not granted."
            if (!pt) return helper.formatBrief(2)
            val events = helper.nextEvents(5)
                .map { e ->
                    val translated = when (e.title.trim().lowercase(Locale.ROOT)) {
                        "christmas eve" -> "Véspera de Natal"
                        "christmas day", "christmas" -> "Dia de Natal"
                        "new year's eve", "new year’s eve" -> "Véspera de Ano Novo"
                        "new year's day", "new year’s day" -> "Ano Novo"
                        "event" -> "Evento"
                        else -> e.title
                    }
                    e.copy(title = translated)
                }.distinctBy { it.title.lowercase(locale) + "|" + it.startMs }.take(2)
            if (events.isEmpty()) return "Não tens eventos próximos no calendário."
            val parts = events.map { e ->
                val dateFormat = SimpleDateFormat("EEEE, d 'de' MMMM", locale)
                if (e.allDay) dateFormat.timeZone = TimeZone.getTimeZone("UTC")
                val day = dateFormat.format(Date(e.startMs))
                val time = if (e.allDay) "" else " às " + SimpleDateFormat("HH:mm", locale).format(Date(e.startMs))
                val place = e.location?.takeIf { it.isNotBlank() }?.let { ", em $it" } ?: ""
                "${e.title}, $day$time$place"
            }
            "Próximos eventos no calendário: " + parts.joinToString("; ") + "."
        } catch (_: Exception) { null }
    }

    private suspend fun weatherLine(): String? {
        return try {
            val loc = LocationHelper(context).getCurrentLocation() ?: return null
            val key = com.jarvis.assistant.BuildConfig.OPENWEATHER_API_KEY
            if (key.isBlank() || key == "null") return null
            val weather = WeatherClient(key).getWeather(loc.lat, loc.lon, if (pt) "pt" else null) ?: return null
            val city = loc.cityName?.takeIf { it.isNotBlank() }
            if (pt) "Estado do tempo ${city?.let { "em $it" } ?: "na tua zona"}: ${weather.tempCelsius} graus, ${weather.condition}."
            else "Weather in ${city ?: "your area"}: ${weather.tempCelsius} degrees, ${weather.condition}."
        } catch (_: Exception) { null }
    }

    private fun memoryLine(): String? {
        return try {
            val note = PersistentMemory(context).recall("last_note")?.trim().orEmpty()
            if (note.isBlank()) return null
            val short = if (note.length > 80) note.take(77) + "…" else note
            if (pt) "Nota fixada: $short." else "Pinned note: $short"
        } catch (_: Exception) { null }
    }

    private fun securityLine(): String? = try {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        if (km == null) null else if (pt) {
            if (km.isDeviceSecure) "Segurança: bloqueio do dispositivo ativo." else "Segurança: o bloqueio do dispositivo não está configurado."
        } else {
            if (km.isDeviceSecure) "Security: device lock is on." else "Security: device lock is not configured."
        }
    } catch (_: Exception) { null }
}
