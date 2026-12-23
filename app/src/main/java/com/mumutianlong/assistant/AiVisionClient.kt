package com.mumutianlong.assistant

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class AiVisionResult(
    val scene: String,
    val task: String,
    val completion: String,
    val confidence: Double,
    val target: List<Double>?,
    val reason: String
)

/** OpenAI-compatible vision endpoint. Requests are made only when the user enables AI vision. */
class AiVisionClient(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private val prefs get() = context.getSharedPreferences("assistant_state", Context.MODE_PRIVATE)

    fun analyze(bitmap: Bitmap, callback: (Result<AiVisionResult>) -> Unit) {
        val endpoint = prefs.getString("ai_endpoint", "https://api.openai.com/v1/chat/completions").orEmpty()
        val key = AiKeyStore(context).read()
        val model = prefs.getString("ai_model", "gpt-4o-mini").orEmpty()
        if (key.isBlank()) {
            callback(Result.failure(IllegalStateException("请先配置 AI API Key")))
            return
        }
        executor.execute {
            try {
                val image = ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
                val prompt = """
                    你是手机游戏界面状态分析器。只分析截图，不要猜测不可见内容。
                    返回严格 JSON，不要 Markdown，字段：
                    scene(活动列表/副本战斗/副本结算/任务界面/组队界面/未知),
                    task(识别出的活动名或空字符串),
                    completion(playing/completed/failed/unknown),
                    confidence(0到1),
                    target([x1,y1,x2,y2]，目标按钮在图中的归一化坐标0到1；没有可靠目标则null),
                    reason(简短中文理由)。
                    只有明确出现通关、完成、胜利、结算等证据才判 completed；仅仅没有敌人或画面静止不能判完成。
                    target 只允许指向清楚可辨认的“参加/前往/领取/确定/关闭”等操作按钮；不确定时必须为null。
                """.trimIndent()
                val content = JSONArray()
                    .put(JSONObject().put("type", "text").put("text", prompt))
                    .put(JSONObject().put("type", "image_url").put("image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$image")))
                val body = JSONObject()
                    .put("model", model)
                    .put("temperature", 0)
                    .put("max_tokens", 350)
                    .put("response_format", JSONObject().put("type", "json_object"))
                    .put("messages", JSONArray().put(JSONObject()
                        .put("role", "user").put("content", content)))
                val url = URL(endpoint)
                require(url.protocol == "https") { "AI接口必须使用 HTTPS" }
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 12000
                conn.readTimeout = 20000
                conn.doOutput = true
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val response = stream.bufferedReader().use { it.readText() }
                conn.disconnect()
                check(code in 200..299) { "AI接口 HTTP $code: ${response.take(300)}" }
                val message = JSONObject(response).getJSONArray("choices")
                    .getJSONObject(0).getJSONObject("message").getString("content")
                val parsed = JSONObject(message)
                val boxJson = parsed.optJSONArray("target")
                val box = if (boxJson != null && boxJson.length() == 4) {
                    (0..3).map { boxJson.getDouble(it).coerceIn(0.0, 1.0) }
                        .takeIf { it[2] > it[0] && it[3] > it[1] }
                } else null
                val result = AiVisionResult(
                    parsed.optString("scene", "未知"),
                    parsed.optString("task", ""),
                    parsed.optString("completion", "unknown"),
                    parsed.optDouble("confidence", 0.0).coerceIn(0.0, 1.0),
                    box,
                    parsed.optString("reason", "")
                )
                callback(Result.success(result))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }
}

