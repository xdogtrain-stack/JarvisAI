package com.jarvis.assistant.util

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Optional cloud conversation. Never executes arbitrary AI-generated device commands. */
class PortugueseGemini(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_pt_cloud", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
    private val root = "https://generativelanguage.googleapis.com/v1beta/"
    fun ask(text: String): String {
        val key = prefs.getString("key", "").orEmpty()
        if (key.isBlank()) return "A inteligência artificial online não está configurada. Podes criar notas, tarefas e lembretes. Para conversar, configura o Gemini nas definições."
        return try {
            val models = client.newCall(Request.Builder().url(root + "models?pageSize=100").header("x-goog-api-key", key).build()).execute().use { r ->
                if (!r.isSuccessful) return "Não consegui aceder ao Gemini. Verifica a chave e os limites da API."
                JSONObject(r.body?.string().orEmpty()).optJSONArray("models") ?: JSONArray()
            }
            val candidates = (0 until models.length()).mapNotNull { i ->
                val m = models.optJSONObject(i) ?: return@mapNotNull null
                val name = m.optString("name")
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                if (name.contains("flash") && !listOf("image", "audio", "tts", "live", "embedding", "preview", "exp").any { name.contains(it) } && (0 until methods.length()).any { methods.optString(it) == "generateContent" }) name else null
            }
            val model = candidates.firstOrNull { it == "models/gemini-2.5-flash" } ?: candidates.firstOrNull() ?: return "Não encontrei um modelo Gemini Flash disponível."
            val prompt = "Responde em português de Portugal, de forma curta e natural para leitura em voz alta. Não afirmes ter criado notas, tarefas, lembretes ou executado ações. Para essas funções locais, sugere comandos que começam por anota, adiciona tarefa ou lembra-me. Pergunta: " + text
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            val req = Request.Builder().url(root + model + ":generateContent").header("x-goog-api-key", key).post(body.toString().toRequestBody("application/json".toMediaType())).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return "Gemini indisponível. Verifica a ligação, a chave e os limites da API."
                val parts = JSONObject(r.body?.string().orEmpty()).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                parts?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("text") }.joinToString(" ").trim().ifBlank { "Não recebi uma resposta do Gemini." } } ?: "Não recebi uma resposta do Gemini."
            }
        } catch (_: Exception) { "Não consegui ligar ao Gemini. As notas e os lembretes continuam disponíveis." }
    }
}