package com.survivalai.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

object GroqClient {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
    private fun systemPrompt() = "أنت Minecraft Survival AI، مساعد عربي خبير في Minecraft Bedrock. قدم خطوات عملية قصيرة، ولا تخلط معلومات Java مع Bedrock. حلل فقط ما يظهر بالصورة، وميّز بين المؤكد والمحتمل، ولا تخترع إحداثيات أو عناصر غير واضحة."
    suspend fun ask(apiKey:String,model:String,prompt:String):Result<String> = withContext(Dispatchers.IO) { runCatching {
        require(apiKey.startsWith("gsk_")){"تحقق من مفتاح Groq."};require(model.isNotBlank()){"اسم النموذج مطلوب."}
        val payload=JSONObject().apply{put("model",model);put("messages",org.json.JSONArray().put(JSONObject().apply{put("role","system");put("content",systemPrompt())}).put(JSONObject().apply{put("role","user");put("content",prompt)}));put("temperature",0.6);put("max_completion_tokens",900)}
        execute(apiKey,payload)
    }}
    suspend fun analyzeScreenshot(apiKey:String,imageFile:File,context:String):Result<String> = withContext(Dispatchers.IO) { runCatching {
        require(apiKey.startsWith("gsk_")){"تحقق من مفتاح Groq."};require(imageFile.exists() && imageFile.length()>0){"ملف لقطة الشاشة غير موجود."}
        require(imageFile.length()<15L*1024*1024){"حجم الصورة كبير للتحليل؛ أعد الالتقاط."}
        val encoded=Base64.encodeToString(imageFile.readBytes(),Base64.NO_WRAP)
        val content=org.json.JSONArray()
            .put(JSONObject().put("type","text").put("text","حلل لقطة Minecraft Bedrock التالية. استخرج ما يمكن قراءته بوضوح: الإحداثيات إن ظهرت، القلوب، الطعام، الشريط السفلي، الأدوات، الأخطار، الموارد، والبيئة. اذكر درجة الثقة، ثم أعطني خطوة واحدة تالية. لا تخمّن القيم المخفية. سياق العالم:\n$context"))
            .put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url","data:image/jpeg;base64,$encoded")))
        val payload=JSONObject().put("model","qwen/qwen3.8-27b").put("messages",org.json.JSONArray().put(JSONObject().put("role","system").put("content",systemPrompt())).put(JSONObject().put("role","user").put("content",content))).put("temperature",0.3).put("max_completion_tokens",1200)
        execute(apiKey,payload)
    }}
    /**
     * One-step autonomous control decision. The model must return a single allow-listed
     * action as JSON; the Android accessibility service validates it again before use.
     */
    suspend fun decideAction(apiKey: String, imageFile: File, context: String, memory: String): Result<JSONObject> =
        withContext(Dispatchers.IO) { runCatching {
            require(apiKey.startsWith("gsk_")) { "أدخل مفتاح Groq API صالحاً." }
            require(imageFile.exists() && imageFile.length() > 0L) { "إطار الشاشة غير موجود." }
            require(imageFile.length() < 8L * 1024 * 1024) { "حجم إطار الشاشة كبير للتحليل." }
            val encoded = Base64.encodeToString(imageFile.readBytes(), Base64.NO_WRAP)
            val instruction = """
                أنت متحكم آلي في Minecraft Bedrock على هاتف يعمل باللمس.
                حلل الصورة الحالية والسياق والذاكرة، ثم اختر فعلاً واحداً فقط من القائمة:
                WAIT, MOVE_FORWARD, MOVE_BACKWARD, MOVE_LEFT, MOVE_RIGHT,
                LOOK_LEFT, LOOK_RIGHT, JUMP, ATTACK, USE,
                MOVE_FORWARD_LOOK_LEFT, MOVE_FORWARD_LOOK_RIGHT.
                أعد JSON فقط دون Markdown وبالشكل:
                {"action":"WAIT","duration_ms":400,"stage":"SURVIVAL","objective":"هدف واضح قصير","observation":"ملاحظة مرئية","reason":"سبب قصير بالعربية","confidence":0.5}
                المدة بين 180 و850 ملي ثانية. أعد أيضاً stage وobjective وobservation كسلاسل قصيرة لتحديث خطة اللاعب. لا تخترع عناصر أو إحداثيات أو حالة مخزون غير ظاهرة.
                أعط الأولوية لتجنب الموت والسقوط والحمم، ثم الطعام والمأوى والتقدم.
                لا تكرر الفعل نفسه بلا نهاية؛ إذا لم يتغير المشهد فاختر نظرة أو حركة استكشاف مختلفة.
                هذه النسخة تنفذ إيماءة واحدة في كل دورة، وليست مخططاً مضموناً لإنهاء اللعبة.
                سياق اللاعب: $context
                الذاكرة القريبة: $memory
            """.trimIndent()
            val content = org.json.JSONArray()
                .put(JSONObject().put("type", "text").put("text", instruction))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$encoded")))
            val payload = JSONObject()
                .put("model", "qwen/qwen3.8-27b")
                .put("messages", org.json.JSONArray()
                    .put(JSONObject().put("role", "system").put("content", "Return exactly one JSON object. Never output prose outside JSON."))
                    .put(JSONObject().put("role", "user").put("content", content)))
                .put("temperature", 0.2)
                .put("max_completion_tokens", 220)
                .put("response_format", JSONObject().put("type", "json_object"))
            val raw = execute(apiKey, payload).trim()
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            require(start >= 0 && end > start) { "رد نموذج الرؤية ليس JSON صالحاً: $raw" }
            JSONObject(raw.substring(start, end + 1))
        }}

    private fun execute(apiKey:String,payload:JSONObject):String {
        val request=Request.Builder().url("https://api.groq.com/openai/v1/chat/completions").header("Authorization","Bearer $apiKey").header("Content-Type","application/json").post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        return http.newCall(request).execute().use{response->val body=response.body?.string().orEmpty();if(!response.isSuccessful){val message=runCatching{JSONObject(body).optJSONObject("error")?.optString("message")}.getOrNull();error(message?.takeIf{it.isNotBlank()}?:"Groq HTTP ${response.code}")};JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").ifBlank{"لم يصل رد نصي من النموذج."}}
    }
}