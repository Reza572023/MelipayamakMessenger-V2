package ir.melipayamak.messenger.network

import android.util.Xml
import ir.melipayamak.messenger.model.ApiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.StringWriter
import java.util.concurrent.TimeUnit

object PanelSoap {
    private const val ns = "http://tempuri.org/"
    private const val env = "http://schemas.xmlsoap.org/soap/envelope/"
    private val http = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(20, TimeUnit.SECONDS).build()

    data class Sent(val id: Long, val receiver: String, val sender: String, val body: String, val date: String)

    suspend fun sent(cfg: ApiConfig): List<Sent> {
        val rows = mutableListOf<Sent>()
        call(cfg, "GetMessages", "location" to "2", "from" to "", "index" to "0", "count" to "100", sentRows = rows)
        return rows.sortedBy { it.date }
    }

    private suspend fun call(cfg: ApiConfig, method: String, vararg params: Pair<String, String>, sentRows: MutableList<Sent>? = null) = withContext(Dispatchers.IO) {
        require(!cfg.demoMode && cfg.username.isNotBlank() && cfg.password.isNotBlank()) { "ابتدا تنظیمات واقعی پنل را ذخیره کنید" }
        val out = StringWriter()
        Xml.newSerializer().apply {
            setOutput(out)
            setPrefix("soap", env)
            setPrefix("m", ns)
            startTag(env, "Envelope").startTag(env, "Body").startTag(ns, method)
            for ((key, value) in listOf("username" to cfg.username, "password" to cfg.password) + params) {
                startTag(ns, key).text(value).endTag(ns, key)
            }
            endTag(ns, method).endTag(env, "Body").endTag(env, "Envelope")
            flush()
        }
        val service = if (method == "GetCredit") "send" else "receive"
        val request = Request.Builder().url("https://api.payamak-panel.com/post/$service.asmx")
            .header("SOAPAction", "\"$ns$method\"")
            .post(out.toString().toRequestBody("text/xml; charset=utf-8".toMediaType())).build()
        http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "خطای پنل HTTP ${response.code}" }
            val parser = Xml.newPullParser()
            parser.setInput(response.body!!.byteStream(), null)
            val lines = mutableListOf<String>()
            val labels = mapOf("RecNumber" to "گیرنده", "SendDate" to "زمان ارسال", "RecStatus" to "وضعیت", "DeliveryStatus" to "تحویل", "RecID" to "کد پیگیری")
            var found = false
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                val key = parser.name
                if (key == "${method}Result" && parser.namespace == ns) {
                    found = true
                    if (sentRows == null && method != "GetMessagesReceptions") return@withContext parser.nextText().trim()
                } else if (found && key == "MessagesBL" && sentRows != null) {
                    val fields = mutableMapOf<String, String>()
                    val depth = parser.depth
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType == XmlPullParser.END_TAG && parser.depth == depth) break
                        if (parser.eventType == XmlPullParser.START_TAG && parser.name in setOf("MsgID", "Receiver", "Sender", "Body", "SendDate")) {
                            val name = parser.name
                            fields[name] = parser.nextText()
                        }
                    }
                    val id = fields["MsgID"]?.toLongOrNull() ?: continue
                    val body = fields["Body"].orEmpty()
                    if (id > 0 && body.isNotBlank()) sentRows.add(Sent(id, fields["Receiver"].orEmpty(), fields["Sender"].orEmpty(), body, fields["SendDate"].orEmpty()))
                } else if (found && key in labels) lines.add("${labels[key]}: ${parser.nextText()}")
                else if (found && key == "MsgReceptions" && lines.isNotEmpty()) lines.add("")
            }
            check(found) { "پاسخ نامعتبر پنل" }
            lines.joinToString("\n").ifBlank { "اطلاعات گیرندگان یافت نشد" }
        }
    }

    suspend fun credit(cfg: ApiConfig) = call(cfg, "GetCredit")
    suspend fun receptions(cfg: ApiConfig, id: Long, start: Int) = call(cfg, "GetMessagesReceptions", "msgId" to id.toString(), "fromRows" to start.toString())
    suspend fun removeInbox(cfg: ApiConfig, id: Long) {
        require(id > 0)
        val code = call(cfg, "RemoveMessages2", "location" to "1", "msgIds" to id.toString())
        check(code == "1") { "حذف تأیید نشد؛ کد پنل: $code" }
    }
}
