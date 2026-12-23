package ir.melipayamak.messenger.model

data class Contact(
    val id: String,
    val name: String,
    val phone: String,
    val group: String = "مشتریان",
    val note: String = "",
    val colorIndex: Int = 0
)

data class SmsMessage(
    val id: String,
    val phone: String,
    val isOutgoing: Boolean,
    val text: String,
    val time: String,
    val date: String = "امروز",
    val status: String = "delivered", // sending, sent, delivered, failed
    val recId: String = "",
    val line: String = "",
    val read: Boolean = true,
    val panelMsgId: Long? = null,
    val panelOwner: String? = null
)

data class ApiConfig(
    val username: String = "",
    val password: String = "",
    val senderLine: String = "50004001234567",
    val pollIntervalSeconds: Int = 30, // 0 = manual
    val defaultBodyId: String = "",
    val demoMode: Boolean = true
)

data class AppPreferences(
    val notificationsEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val messageFontSizeSp: Float = 14f // 12f..20f
)

data class ApkInfoConfig(
    val appName: String = "ملی‌مسنجر",
    val packageName: String = "ir.melipayamak.messenger",
    val versionName: String = "1.3.0",
    val versionCode: Int = 4,
    val minSdk: Int = 24,
    val targetSdk: Int = 34
)

data class ConversationSummary(
    val phone: String,
    val contact: Contact?,
    val lastMessage: SmsMessage,
    val unreadCount: Int
)

fun normalizePhone(raw: String): String {
    val digits = raw.replace(Regex("[^0-9+]"), "").trim()
    return when {
        digits.startsWith("+98") -> "0" + digits.removePrefix("+98")
        digits.startsWith("98") && digits.length == 12 -> "0" + digits.removePrefix("98")
        else -> digits
    }
}

data class SmsPartInfo(val length: Int, val parts: Int, val limit: Int)

fun calcSmsParts(text: String): SmsPartInfo {
    val len = text.length
    if (len == 0) return SmsPartInfo(0, 1, 70)
    val isPersian = text.any { it.code > 127 }
    return if (isPersian) {
        val parts = if (len <= 70) 1 else (len + 66) / 67
        val limit = if (len <= 70) 70 else parts * 67
        SmsPartInfo(len, parts, limit)
    } else {
        val parts = if (len <= 160) 1 else (len + 152) / 153
        val limit = if (len <= 160) 160 else parts * 153
        SmsPartInfo(len, parts, limit)
    }
}
