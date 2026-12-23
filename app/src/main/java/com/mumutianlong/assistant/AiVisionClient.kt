package com.mumutianlong.assistant

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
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

/** OpenAI-compatible vision fallback. Defaults to the free GLM-4V-Flash model from Zhipu. */
class AiVisionClient(private val context: Context) {
    companion object {
        const val DEFAULT_ENDPOINT = "https://open.bigmodel.cn/api/paas/v4/chat/completions"
        const val DEFAULT_MODEL = "glm-4v-flash"
        const val MIN_INTERVAL_MS = 3500L
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val prefs get() = context.getSharedPreferences("assistant_state", Context.MODE_PRIVATE)

    @Volatile
    private var lastCallAt = 0L

    fun available(): Boolean =
        prefs.getBoolean("ai_enabled", false) && AiKeyStore(context).read().isNotBlank()

    fun throttleOk(): Boolean = SystemClock.elapsedRealtime() - lastCallAt >= MIN_INTERVAL_MS

    fun analyze(bitmap: Bitmap, callback: (Result<AiVisionResult>) -> Unit) {
        val endpoint = prefs.getString("ai_endpoint", DEFAULT_ENDPOINT).orEmpty()
        val model = prefs.getString("ai_model", DEFAULT_MODEL).orEmpty()
        val key = AiKeyStore(context).read()
        if (key.isBlank()) {
            callback(Result.failure(IllegalStateException("请先配置 AI API Key")))
            return
        }
        lastCallAt = SystemClock.elapsedRealtime()
        executor.execute {
            try {
                val image = ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
                val prompt = """
                    你是手机游戏《天龙八部手游》界面状态分析器。只分析截图，不要猜测不可见内容。
                    返回严格 JSON，不要用 Markdown 代码块，字段：
                    scene(活动列表/任务详情/组队界面/副本战斗/副本结算/异常弹窗/未知),
                    task(识别出的活动名或空字符串),
                    completion(playing/completed/failed/unknown),
                    confidence(0到1的数字),
                    target([x1,y1,x2,y2]，目标按钮在图中的归一化坐标0到1；没有可靠目标则null),
                    reason(简短中文理由)。
                    只有明确出现通关、完成、胜利、结算等证据才判 completed；仅仅没有敌人或画面静止不能判完成。
                    target 只允许指向清楚可辨认的「参加/前往/进入/挑战/扫荡/自动战斗/领取/确定/关闭/返回」按钮；不确定时必须为 null。
                    禁止把充值、购买、礼包、设置、退出登录当作目标。
                """.trimIndent()
                val content = JSONArray()
                    .put(JSONObject().put("type", "text").put("text", prompt))
                    .put(JSONObject().put("type", "image_url").put("image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$image")))
                val body = JSONObject()
                    .put("model", model)
                    .put("max_tokens", 350)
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
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                check(code in 200..299) { "AI接口 HTTP $code: ${response.take(300)}" }
                val message = JSONObject(response).getJSONArray("choices")
                    .getJSONObject(0).getJSONObject("message").getString("content")
                val parsed = JSONObject(extractJson(message))
                val boxJson = parsed.optJSONArray("target")
                val box = if (boxJson != null && boxJson.length() == 4) {
                    (0..3).map { boxJson.optDouble(it, 0.0).coerceIn(0.0, 1.0) }
                        .takeIf { it[2] > it[0] && it[3] > it[1] }
                } else null
                callback(Result.success(AiVisionResult(
                    parsed.optString("scene", "未知"),
                    parsed.optString("task", ""),
                    parsed.optString("completion", "unknown"),
                    parsed.optDouble("confidence", 0.0).coerceIn(0.0, 1.0),
                    box,
                    parsed.optString("reason", "")
                )))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    /** Some v4-compatible providers ignore JSON-mode flags and wrap output in code fences. */
    private fun extractJson(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        return if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
    }
}
