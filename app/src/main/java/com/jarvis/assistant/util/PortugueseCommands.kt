package com.jarvis.assistant.util

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Productivity data stays on this device. Only confirmed local writes are reported as saved. */
class PortugueseCommands(private val context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_pt_productivity", Context.MODE_PRIVATE)
    private val locale = Locale("pt", "PT")
    companion object { private val lock = Any() }

    private fun plain(value: String): String = Normalizer.normalize(value.lowercase(locale), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
    private fun entries(key: String): JSONArray = try {
        JSONArray(prefs.getString(key, "[]") ?: "[]")
    } catch (_: Exception) { JSONArray() }
    private fun save(key: String, arr: JSONArray): Boolean =
        runCatching { prefs.edit().putString(key, arr.toString()).commit() }.getOrDefault(false)
    private fun entryText(arr: JSONArray, i: Int): String =
        arr.optJSONObject(i)?.optString("text") ?: arr.optString(i)
    private fun add(key: String, value: String, at: Long = 0): Boolean {
        val arr = entries(key)
        arr.put(JSONObject().put("text", value).put("createdAt", System.currentTimeMillis()).put("at", at))
        return save(key, arr)
    }
    private fun date(time: Long): String = SimpleDateFormat("dd/MM 'às' HH:mm", locale).format(Date(time))
    private fun sameDay(a: Long, b: Long): Boolean {
        val fmt = SimpleDateFormat("yyyy-MM-dd", locale)
        return fmt.format(Date(a)) == fmt.format(Date(b))
    }
    private fun list(key: String, empty: String, today: Boolean = false): String {
        val arr = entries(key)
        val lines = mutableListOf<String>()
        val now = System.currentTimeMillis()
        var unknown = false
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i)
            val stamp = if (key == "reminders") obj?.optLong("at") ?: 0 else obj?.optLong("createdAt") ?: 0
            if (today && stamp <= 0) { unknown = true; continue }
            if (today && !sameDay(stamp, now)) continue
            val label = when {
                key == "reminders" && stamp > 0 -> "${date(stamp)} — "
                key == "reminder_drafts" -> "Sem hora definida — "
                key == "notes" && stamp > 0 -> "${date(stamp)} — "
                else -> ""
            }
            lines += "${i + 1}. $label${entryText(arr, i)}"
        }
        if (today && unknown) lines += "Há registos antigos sem data. Diz «mostra todas as notas» para os consultar."
        return lines.joinToString("\n").ifBlank { empty }
    }
    private fun reminders(today: Boolean = false): String {
        val pending = entries("reminder_drafts")
        val scheduled = list("reminders", if (today) "Não tens lembretes agendados para hoje." else "Não tens lembretes agendados.", today)
        return if (pending.length() == 0) scheduled else
            scheduled + "\n\nA AGUARDAR HORA:\n" + list("reminder_drafts", "")
    }
    fun overview(): String = synchronized(lock) {
        "NOTAS\n" + list("notes", "Ainda não tens notas.") +
            "\n\nTAREFAS\n" + list("tasks", "Não tens tarefas guardadas.") +
            "\n\nLEMBRETES\n" + reminders()
    }
    fun pendingCount(): Int = synchronized(lock) {
        val arr = entries("reminders")
        val now = System.currentTimeMillis()
        entries("tasks").length() + entries("reminder_drafts").length() +
            (0 until arr.length()).count { (arr.optJSONObject(it)?.optLong("at") ?: 0) > now }
    }
    fun addNote(text: String): String = synchronized(lock) {
        if (text.isBlank()) "Diz o que queres anotar."
        else if (add("notes", text.trim())) "Nota guardada: ${text.trim()}."
        else "Não consegui guardar a nota."
    }
    fun addTask(text: String): String = synchronized(lock) {
        if (text.isBlank()) "Diz qual é a tarefa."
        else if (add("tasks", text.trim())) "Tarefa guardada: ${text.trim()}."
        else "Não consegui guardar a tarefa."
    }
    private fun after(raw: String, pattern: String): String? =
        Regex(pattern, RegexOption.IGNORE_CASE).find(raw)?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '?', '!')?.trim()
    private fun cleaned(input: String): String {
        var s = input.trim().trimEnd('.', '?', '!').trim()
        repeat(3) {
            s = s.replace(Regex("""^(?:(?:hey\s+)?jarvis|ent[ãa]o|agora|por favor|podes|consegues|quero que)\b[\s,:]+""", RegexOption.IGNORE_CASE), "").trim()
        }
        return s
    }
    private fun has(cmd: String, regex: String): Boolean = Regex(regex).containsMatchIn(cmd)

    fun handle(input: String): String? = synchronized(lock) { handleLocal(input) }

    private fun handleLocal(input: String): String? {
        val raw = cleaned(input)
        val cmd = plain(raw)
        if (cmd in setOf("ola", "bom dia", "boa tarde", "boa noite")) return when (cmd) {
            "bom dia" -> "Bom dia. Em que te posso ajudar?"
            "boa tarde" -> "Boa tarde. Em que te posso ajudar?"
            "boa noite" -> "Boa noite. Em que te posso ajudar?"
            else -> "Olá. Em que te posso ajudar?"
        }
        if (cmd in setOf("que horas sao", "diz me as horas", "diz-me as horas"))
            return "São " + SimpleDateFormat("HH:mm", locale).format(Date()) + "."
        if (cmd in setOf("qual e a data", "que dia e hoje", "que dia e"))
            return SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", locale).format(Date())

        // An answer to a pending reminder's time question is handled before normal conversation.
        val drafts = entries("reminder_drafts")
        if (drafts.length() > 0) {
            val whenTo = parseStart(raw)
            if (whenTo != null && whenTo.message.isBlank()) {
                return finishReminder(whenTo, entryText(drafts, drafts.length() - 1), drafts.length() - 1)
            }
        }
        if (has(cmd, """^(?:lembra[- ]me|lembre[- ]me|cria(?:r)? (?:um )?lembrete|adiciona(?:r)? (?:um )?lembrete)\b"""))
            return reminder(raw)

        after(raw, """^(?:conclui|termina|marca como conclu[íi]da)\s+(?:a\s+)?tarefa\s+(\d+)$""")?.toIntOrNull()?.let { n ->
            val arr = entries("tasks")
            if (n !in 1..arr.length()) return "Não encontrei essa tarefa."
            val done = entryText(arr, n - 1)
            arr.remove(n - 1)
            return if (save("tasks", arr)) "Tarefa concluída: $done." else "Não consegui concluir a tarefa."
        }
        after(raw, """^(?:adiciona(?:r)?|adiciones|acrescenta(?:r)?|cria(?:r)?|cries|regista(?:r)?|registes|guarda(?:r)?|guardes)\s+(?:(?:uma|a|nova)\s+)?tarefa\s*[:,-]?\s+(.+)$""")?.let { return addTask(it) }
        after(raw, """^(?:anota(?:r)?|anotes|aponta(?:r)?|apontes|regista(?:r)?|registes|escreve(?:r)?|escrevas|guarda(?:r)?|guardes|toma nota(?: de)?|faz uma nota(?: de)?|cria uma nota(?: de)?|adiciona uma nota(?: de)?|lembra-te)\s*[:,]?\s+(?:que\s+)?(.+)$""")?.let { return addNote(it) }

        // Natural questions about private data must be answered locally, not by the LLM.
        val noteWord = has(cmd, """\b(notas?|apontamentos?)\b""")
        val taskWord = has(cmd, """\b(tarefas?|a fazer|para fazer|tenho de fazer)\b""")
        val reminderWord = has(cmd, """\b(lembretes?|agenda|avisos)\b""")
        val queryWord = has(cmd, """\b(quais|qual|mostra|mostrar|lista|listar|le|ler|consulta|consultar|ve|ver|diz|dizer|tenho|temos|existe|existem|quantas|quantos|recupera)\b""")
        val today = has(cmd, """\bhoje\b""")
        if ((noteWord || taskWord || reminderWord) && has(cmd, """\b(onde|como)\b.*\b(guard\w*|armazen\w*|regist\w*)\b"""))
            return "As notas, tarefas e os lembretes ficam guardados neste tablet, não na nuvem. Podes consultá-los nas definições, em Organização pessoal, ou pedir-me para os mostrar."
        if ((noteWord && (queryWord || cmd in setOf("nota", "notas", "bloco de notas", "apontamentos"))) ||
            has(cmd, """\b(o que|que)\s+(?:eu\s+)?(?:anotei|apontei|registei)\b"""))
            return list("notes", if (today) "Ainda não tens notas de hoje." else "Ainda não tens notas.", today)
        if (taskWord && (queryWord || cmd in setOf("tarefas", "lista de tarefas"))) return list("tasks", "Não tens tarefas guardadas.")
        if (reminderWord && (queryWord || cmd in setOf("agenda", "lembretes"))) return reminders(today)
        if (cmd in setOf("tudo", "organizacao pessoal", "mostra tudo")) return overview()
        if (noteWord || taskWord || reminderWord || has(cmd, """^(?:anota|aponta|toma nota)\b"""))
            return "Para guardar, diz «anota» ou «adiciona tarefa» seguido do conteúdo. Para consultar, diz «mostra as minhas notas», «mostra as tarefas» ou «mostra os lembretes». Para um aviso, diz «lembra-me» seguido do assunto e da hora."
        return null
    }

    private fun number(s: String): Int? {
        val normalized = plain(s.trim())
        val words = mapOf("zero" to 0, "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2,
            "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9,
            "dez" to 10, "onze" to 11, "doze" to 12, "treze" to 13, "catorze" to 14, "quatorze" to 14,
            "quinze" to 15, "dezasseis" to 16, "dezassete" to 17, "dezoito" to 18, "dezanove" to 19,
            "vinte" to 20, "trinta" to 30, "quarenta" to 40, "cinquenta" to 50, "sessenta" to 60)
        return normalized.toIntOrNull() ?: words[normalized] ?: normalized.split(" e ").takeIf { it.size == 2 }?.let {
            val a = words[it[0]] ?: return@let null
            val b = words[it[1]] ?: return@let null
            a + b
        }
    }
    private data class When(val at: Long, val message: String)
    private fun parseStart(body: String): When? {
        val now = System.currentTimeMillis()
        val relative = Regex("""^(?:daqui a|em|dentro de)\s+(\d+|[\p{L}]+(?:\s+e\s+[\p{L}]+)?)\s*(minutos?|horas?)\b\s*(?:(?:de|para)\s+)?(.*)$""", RegexOption.IGNORE_CASE).find(body)
        if (relative != null) {
            val count = number(relative.groupValues[1]) ?: return When(0, relative.groupValues[3])
            val factor = if (relative.groupValues[2].startsWith("h", true)) 60L else 1L
            val target = if (count in 1..100000) now + count * factor * 60000L else 0
            return When(target, relative.groupValues[3].trim())
        }
        val absolute = Regex("""^(?:(hoje|amanh[ãa])\s+)?(?:[àa]s?\s+)?(\d{1,2}|[\p{L}]+(?:\s+e\s+[\p{L}]+)?)(?:[:h](\d{0,2}))?\s*(?:horas?)?\s*(?:(?:de|para)\s+)?(.*)$""", RegexOption.IGNORE_CASE).find(body) ?: return null
        // Bare arbitrary words are not times; require a day, explicit "às", digits, or hours.
        if (!has(plain(body), """^(?:hoje\b|amanha\b|as?\s|\d)""") && !has(plain(body), """^[\p{L}]+(?:\s+e\s+[\p{L}]+)?\s+horas?\b""")) return null
        val h = number(absolute.groupValues[2]) ?: return When(0, absolute.groupValues[4])
        val m = absolute.groupValues[3].toIntOrNull() ?: 0
        if (h !in 0..23 || m !in 0..59) return When(0, absolute.groupValues[4])
        val cal = Calendar.getInstance()
        val day = plain(absolute.groupValues[1])
        if (day == "amanha") cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, h)
        cal.set(Calendar.MINUTE, m)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (day.isBlank() && cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return When(cal.timeInMillis, absolute.groupValues[4].trim())
    }
    private fun reminder(raw: String): String {
        val body = raw.replace(Regex("""^(?:lembra[- ]me|lembre[- ]me|cria(?:r)? (?:um )?lembrete|adiciona(?:r)? (?:um )?lembrete)\s*[:,]?\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^(?:de|para)\s+""", RegexOption.IGNORE_CASE), "").trim()
        val first = parseStart(body)
        if (first != null) {
            if (first.message.isBlank()) return "Diz o que queres que eu recorde."
            return finishReminder(first, first.message, null)
        }
        // Also accept "lembra-me de ligar ao fornecedor amanhã às 10".
        val suffix = Regex("""^(.+?)\s+((?:(?:hoje|amanh[ãa])\s+)?[àa]s?\s+\d{1,2}(?:[:h]\d{0,2})?(?:\s+horas?)?|(?:daqui a|em|dentro de)\s+(?:\d+|[\p{L}]+(?:\s+e\s+[\p{L}]+)?)\s*(?:minutos?|horas?))$""", RegexOption.IGNORE_CASE).find(body)
        if (suffix != null) {
            val whenTo = parseStart(suffix.groupValues[2])
            if (whenTo != null) return finishReminder(whenTo, suffix.groupValues[1].trim(), null)
        }
        if (body.isBlank()) return "O que queres que eu te recorde?"
        return if (add("reminder_drafts", body))
            "Guardei o lembrete pendente: $body. A que horas queres receber o aviso?"
        else "Não consegui guardar o lembrete."
    }
    private fun finishReminder(whenTo: When, message: String, draft: Int?): String {
        if (whenTo.at <= System.currentTimeMillis() || message.isBlank())
            return "Indica uma hora futura e o que devo recordar."
        val result = ReminderScheduler(context).scheduleAt(whenTo.at, message)
        if (!result.startsWith("Lembrete criado:")) {
            if (draft == null && add("reminder_drafts", message)) return "Guardei o lembrete sem aviso. $result"
            return result
        }
        if (!add("reminders", message, whenTo.at))
            return "O aviso foi criado, mas não consegui registar na lista. Verifica as definições."
        if (draft != null) {
            val arr = entries("reminder_drafts")
            if (draft in 0 until arr.length()) { arr.remove(draft); save("reminder_drafts", arr) }
        }
        val extra = if (result.contains("aproximado")) " O Android poderá atrasar ligeiramente o aviso." else ""
        return "Vou lembrar-te a ${date(whenTo.at)}: $message.$extra"
    }
}
