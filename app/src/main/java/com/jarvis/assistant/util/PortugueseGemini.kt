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
    data class Result(val ok: Boolean, val message: String, val model: String? = null)
    private val prefs = context.getSharedPreferences("jarvis_pt_cloud", Context.MODE_PRIVATE)

    companion object {
        private val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()
        private const val root = "https://generativelanguage.googleapis.com/v1beta/"
        // Current text models with a free API tier, unlike legacy 2.5 access for new projects.
        private val preferredModels = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite")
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
        return if (result.ok) Result(true, "Ligação ao Gemini confirmada. Modelo: ${result.model}.", result.model) else result
    }

    fun respond(text: String): Result = query(text, test = false)
    fun ask(text: String): String = respond(text).message

    private fun query(text: String, test: Boolean): Result {
        val key = prefs.getString("key", "").orEmpty().trim()
        if (key.isBlank()) return Result(false, "A inteligência artificial online não está configurada. Podes criar notas, tarefas e lembretes. Para conversar, configura o Gemini nas definições.")
        return try {
            val remembered = prefs.getString("working_model", "").orEmpty()
            val candidates = (listOf(remembered).filter { it in preferredModels } + preferredModels).distinct()
            val prompt = if (test) text else "És o JARVIS, assistente pessoal do utilizador, com respostas geradas pelo Gemini. Responde em português de Portugal, breve e naturalmente para leitura em voz alta. Não tens acesso às notas, tarefas ou lembretes guardados no tablet. Nunca inventes o seu conteúdo, não afirmes que ficam na nuvem e não afirmes ter criado, consultado ou alterado dados ou executado ações. A organização pessoal é feita localmente: sugere anota, adiciona tarefa, mostra as notas ou lembra-me quando necessário. Pergunta: " + text
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            // A model can be listed by Google but still be unavailable to a brand-new API project.
            // Test generation directly and only fall back when a model endpoint returns 404.
            for (model in candidates) {
                val req = Request.Builder()
                    .url(root + "models/" + model + ":generateContent")
                    .header("x-goog-api-key", key)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val reply: Result? = client.newCall(req).execute().use { r ->
                    if (r.code == 404) return@use null
                    if (!r.isSuccessful) return failure(r.code)
                    val parts = JSONObject(r.body?.string().orEmpty()).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                    val answer = parts?.let { arr -> (0 until arr.length())
                        .mapNotNull { i -> arr.optJSONObject(i)?.takeUnless { it.optBoolean("thought") }?.optString("text") }
                        .joinToString(" ").trim() }.orEmpty()
                    if (answer.isNotBlank()) Result(true, answer, model)
                    else Result(false, "O modelo $model não devolveu texto.")
                }
                if (reply != null) {
                    if (reply.ok) prefs.edit().putString("working_model", model).apply()
                    return reply
                }
            }
            Result(false, "Nenhum dos modelos ${preferredModels.joinToString(" ou ")} está disponível para este projeto neste momento (HTTP 404). Confirma o acesso em Google AI Studio e tenta novamente.")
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
