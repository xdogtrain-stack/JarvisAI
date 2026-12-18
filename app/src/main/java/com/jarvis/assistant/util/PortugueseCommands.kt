package com.jarvis.assistant.util

import android.content.Context
import org.json.JSONArray
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

/** Local productivity data, not included in the cloud assistant context. */
class PortugueseCommands(private val context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_pt_productivity", Context.MODE_PRIVATE)
    private val locale = Locale("pt", "PT")
    private fun plain(value: String): String = Normalizer.normalize(value.lowercase(locale), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
    private fun entries(key: String): JSONArray = try {
        JSONArray(prefs.getString(key, "[]") ?: "[]")
    } catch (_: Exception) { JSONArray() }
    private fun add(key: String, value: String) {
        val arr = entries(key)
        arr.put(value)
        prefs.edit().putString(key, arr.toString()).apply()
    }
    private fun list(key: String, empty: String): String {
        val arr = entries(key)
        if (arr.length() == 0) return empty
        return (0 until arr.length()).joinToString("\n") { i -> "${i+1}. ${arr.optString(i)}" }
    }
    private fun after(raw: String, pattern: String): String? =
        Regex(pattern, RegexOption.IGNORE_CASE).find(raw)?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.')
    fun overview(): String = "NOTAS\n" + list("notes", "Ainda não tens notas.") + "\n\nTAREFAS\n" + list("tasks", "Não tens tarefas.") + "\n\nLEMBRETES REGISTADOS\n" + list("reminders", "Não tens lembretes.")

    fun handle(input: String): String? {
        val raw = input.trim().replace(Regex("^(?:hey\\s+)?jarvis[, :]+", RegexOption.IGNORE_CASE), "")
        val cmd = plain(raw).trimEnd('.', '?', '!')
        if (cmd in setOf("ola", "bom dia", "boa tarde", "boa noite")) return "Olá. Em que te posso ajudar?"
        if (cmd in setOf("que horas sao", "diz me as horas", "diz-me as horas"))
            return "São " + SimpleDateFormat("HH:mm", locale).format(Date()) + "."
        if (cmd in setOf("qual e a data", "que dia e hoje", "que dia e")) return SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", locale).format(Date())
        if (cmd in setOf("le as minhas notas", "le as notas", "mostra as notas", "mostra as minhas notas", "quais sao as minhas notas", "notas", "bloco de notas"))
            return list("notes", "Ainda não tens notas.")
        if (cmd in setOf("le as minhas tarefas", "le as tarefas", "lista de tarefas", "tarefas", "mostra as tarefas", "o que tenho para fazer", "o que tenho para fazer hoje"))
            return list("tasks", "Não tens tarefas guardadas.")
        if (cmd in setOf("agenda", "le a agenda", "mostra a agenda", "quais sao os meus lembretes", "le os lembretes", "lembretes", "o que tenho na agenda"))
            return list("reminders", "Não tens lembretes registados.")
        if (cmd.startsWith("lembra-me") || cmd.startsWith("lembra me") || cmd.startsWith("cria um lembrete")) return reminder(raw)
        after(raw, "^(?:conclui|termina|marca como conclu[íi]da)\\s+(?:a\\s+)?tarefa\\s+(\\d+)$")?.toIntOrNull()?.let { n ->
            val arr = entries("tasks")
            if (n !in 1..arr.length()) return "Não encontrei essa tarefa."
            val done = arr.optString(n-1)
            arr.remove(n-1)
            prefs.edit().putString("tasks", arr.toString()).apply()
            return "Tarefa concluída: $done."
        }
        after(raw, "^(?:adiciona|acrescenta|cria|regista)\\s+(?:uma\\s+|a\\s+)?tarefa\\s*[:,-]?\\s*(.+)$")?.let {
            add("tasks", it)
            return "Tarefa guardada: $it."
        }
        after(raw, "^(?:anota|aponta|regista|escreve|guarda|toma nota(?: de)?|faz uma nota(?: de)?|lembra-te)\\s+(?:que\\s+)?(.+)$")?.let {
            add("notes", it)
            return "Nota guardada: $it."
        }
        if (cmd.startsWith("anota") || cmd.startsWith("aponta") || cmd.startsWith("toma nota")) return "Diz o que queres anotar na mesma frase."
        return null
    }

    private fun number(s: String): Int? = s.toIntOrNull() ?: mapOf("um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9, "dez" to 10, "onze" to 11, "doze" to 12, "quinze" to 15, "vinte" to 20, "trinta" to 30)[plain(s)]
    private fun reminder(raw: String): String {
        val body = raw.replace(Regex("^(?:lembra[- ]me|cria um lembrete)\\s*", RegexOption.IGNORE_CASE), "").trim()
        val relative = Regex("^(?:daqui a|em|dentro de)\\s+(\\d+|[\\p{L}]+)\\s*(minutos?|horas?)\\s+(?:de\\s+|para\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(body)
        val now = System.currentTimeMillis()
        val target: Long
        val message: String
        if (relative != null) {
            val count = number(relative.groupValues[1]) ?: return "Indica um intervalo válido."
            if (count !in 1..100000) return "Indica um intervalo válido."
            val factor = if (relative.groupValues[2].startsWith("h", true)) 60L else 1L
            target = now + count * factor * 60000L
            message = relative.groupValues[3].trim()
        } else {
            val absolute = Regex("^(hoje|amanh[ãa])\\s+[àa]s?\\s+(\\d{1,2}|[\\p{L}]+)(?:[:h](\\d{1,2}))?\\s*(?:horas?)?\\s+(?:de\\s+|para\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(body)
                ?: return "Diz, por exemplo: lembra-me daqui a dez minutos de ligar ao fornecedor; ou lembra-me amanhã às 10 horas de ligar ao fornecedor."
            val hour = number(absolute.groupValues[2]) ?: return "Hora inválida."
            val minute = absolute.groupValues[3].toIntOrNull() ?: 0
            if (hour !in 0..23 || minute !in 0..59) return "Hora inválida."
            val cal = Calendar.getInstance()
            if (plain(absolute.groupValues[1]) == "amanha") cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            target = cal.timeInMillis
            message = absolute.groupValues[4].trim()
        }
        if (target <= now || message.isBlank()) return "Indica uma hora futura e o que devo recordar."
        val mins = ceil((target - now) / 60000.0).toInt()
        val result = ReminderScheduler(context).scheduleInMinutes(mins, message)
        if (!result.startsWith("Lembrete criado:")) return result
        val date = SimpleDateFormat("dd/MM HH:mm", locale).format(Date(target))
        add("reminders", "$date — $message")
        return "Vou lembrar-te a $date: $message."
    }
}