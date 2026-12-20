package com.jarvis.assistant.util

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** Optional cloud conversation. Never executes arbitrary AI-generated device commands. */
class PortugueseGemini(context: Context) {
    data class Result(val ok: Boolean, val message: String)
    private val prefs = context.getSharedPreferences("jarvis_pt_cloud", Context.MODE_PRIVATE)

    companion object {
        private val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()
        private const val root = "https://generativelanguage.googleapis.com/v1beta/"
    }

    private fun failure(code: Int): Result = Result(false, when (code) {
        400 -> "Gemini recusou o pedido (HTTP 400). Confirma a chave API e as definições do projeto."
        401, 403 -> "A chave não foi autorizada (HTTP $code). Verifica a chave e as permissões no Google AI Studio."
        404 -> "O modelo Gemini não está disponível (HTTP 404)."
        429 -> "Limite de utilização do Gemini atingido (HTTP 429). Consulta a quota do projeto."
        in 500..599 -> "O serviço Gemini está temporariamente indisponível (HTTP $code)."
        else -> "O Gemini devolveu um erro (HTTP $code)."
    })

    fun testConnection(): Result {
        val result = query("Responde apenas com a palavra OK.", test = true)
        return if (result.ok) Result(true, "Ligação ao Gemini confirmada. A chave funciona.") else result
    }

    fun ask(text: String): String = query(text, test = false).message

    private fun query(text: String, test: Boolean): Result {
        val key = prefs.getString("key", "").orEmpty().trim()
        if (key.isBlank()) return Result(false, "A inteligência artificial online não está configurada. Podes criar notas, tarefas e lembretes. Para conversar, configura o Gemini nas definições.")
        return try {
            val models = client.newCall(Request.Builder().url(root + "models?pageSize=100").header("x-goog-api-key", key).build()).execute().use { r ->
                if (!r.isSuccessful) return failure(r.code)
                JSONObject(r.body?.string().orEmpty()).optJSONArray("models") ?: JSONArray()
            }
            val candidates = (0 until models.length()).mapNotNull { i ->
                val m = models.optJSONObject(i) ?: return@mapNotNull null
                val name = m.optString("name")
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                if (name.startsWith("models/gemini-") && name.contains("flash") &&
                    !listOf("image", "audio", "tts", "live", "embedding", "preview", "exp").any { name.contains(it) } &&
                    (0 until methods.length()).any { methods.optString(it) == "generateContent" }) name else null
            }
            val model = candidates.firstOrNull { it == "models/gemini-2.5-flash-lite" }
                ?: candidates.firstOrNull { it == "models/gemini-2.5-flash" }
                ?: candidates.firstOrNull { it.contains("flash-lite") }
                ?: candidates.firstOrNull()
                ?: return Result(false, "A chave chegou ao Gemini, mas não encontrei um modelo Flash de texto disponível.")
            val prompt = if (test) text else "Responde em português de Portugal, de forma curta e natural para leitura em voz alta. Não afirmes ter criado notas, tarefas, lembretes ou executado ações. Para essas funções locais, sugere comandos que começam por anota, adiciona tarefa ou lembra-me. Pergunta: " + text
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            val req = Request.Builder().url(root + model + ":generateContent").header("x-goog-api-key", key).post(body.toString().toRequestBody("application/json".toMediaType())).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return failure(r.code)
                val parts = JSONObject(r.body?.string().orEmpty()).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                val answer = parts?.let { arr -> (0 until arr.length())
                    .mapNotNull { i -> arr.optJSONObject(i)?.takeUnless { it.optBoolean("thought") }?.optString("text") }
                    .joinToString(" ").trim() }.orEmpty()
                if (answer.isNotBlank()) Result(true, answer)
                else Result(false, "A chave foi aceite, mas o Gemini não devolveu texto.")
            }
        } catch (_: SocketTimeoutException) {
            Result(false, "A ligação ao Gemini demorou demasiado. Tenta novamente.")
        } catch (_: IOException) {
            Result(false, "Não consegui ligar ao Gemini. Confirma a ligação à internet.")
        } catch (_: IllegalArgumentException) {
            Result(false, "O formato da chave API não é válido. Volta a copiá-la do Google AI Studio.")
        } catch (_: Exception) {
            Result(false, "Não consegui interpretar a resposta do Gemini. Tenta novamente.")
        }
    }
}
