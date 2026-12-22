package ir.melipayamak.messenger.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import ir.melipayamak.messenger.model.ApiConfig
import ir.melipayamak.messenger.model.ApkInfoConfig
import ir.melipayamak.messenger.model.AppPreferences
import ir.melipayamak.messenger.model.Contact
import ir.melipayamak.messenger.model.SmsMessage

class AppStorage(context: Context) {
    private val prefs = context.getSharedPreferences("melipayamak_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun loadContacts(): List<Contact> {
        val json = prefs.getString(KEY_CONTACTS, null) ?: return defaultContacts()
        return runCatching {
            val type = object : TypeToken<List<Contact>>() {}.type
            gson.fromJson<List<Contact>>(json, type) ?: defaultContacts()
        }.getOrElse { defaultContacts() }
    }

    fun saveContacts(list: List<Contact>) {
        prefs.edit().putString(KEY_CONTACTS, gson.toJson(list)).apply()
    }

    fun loadMessages(): List<SmsMessage> {
        val json = prefs.getString(KEY_MESSAGES, null) ?: return defaultMessages()
        return runCatching {
            val type = object : TypeToken<List<SmsMessage>>() {}.type
            gson.fromJson<List<SmsMessage>>(json, type) ?: defaultMessages()
        }.getOrElse { defaultMessages() }
    }

    fun saveMessages(list: List<SmsMessage>) {
        prefs.edit().putString(KEY_MESSAGES, gson.toJson(list)).apply()
    }

    fun loadApiConfig(): ApiConfig {
        val json = prefs.getString(KEY_API, null) ?: return ApiConfig()
        return runCatching {
            gson.fromJson(json, ApiConfig::class.java) ?: ApiConfig()
        }.getOrElse { ApiConfig() }
    }

    fun saveApiConfig(config: ApiConfig) {
        prefs.edit().putString(KEY_API, gson.toJson(config)).apply()
    }

    fun loadAppPrefs(): AppPreferences {
        val json = prefs.getString(KEY_APP_PREFS, null) ?: return AppPreferences()
        return runCatching {
            gson.fromJson(json, AppPreferences::class.java) ?: AppPreferences()
        }.getOrElse { AppPreferences() }
    }

    fun saveAppPrefs(appPrefs: AppPreferences) {
        prefs.edit().putString(KEY_APP_PREFS, gson.toJson(appPrefs)).apply()
    }

    fun loadApkConfig(): ApkInfoConfig {
        val json = prefs.getString(KEY_APK, null) ?: return ApkInfoConfig()
        return runCatching {
            gson.fromJson(json, ApkInfoConfig::class.java) ?: ApkInfoConfig()
        }.getOrElse { ApkInfoConfig() }
    }

    fun saveApkConfig(config: ApkInfoConfig) {
        prefs.edit().putString(KEY_APK, gson.toJson(config)).apply()
    }

    fun loadArchivedPhones(): Set<String> {
        return prefs.getStringSet(KEY_ARCHIVED, emptySet())?.toSet() ?: emptySet()
    }

    fun saveArchivedPhones(phones: Set<String>) {
        prefs.edit().putStringSet(KEY_ARCHIVED, phones).apply()
    }

    fun loadCredit(): Int = prefs.getInt(KEY_CREDIT, 1450)

    fun saveCredit(credit: Int) {
        prefs.edit().putInt(KEY_CREDIT, credit).apply()
    }

    fun resetDefaults() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_CONTACTS = "contacts_json"
        private const val KEY_MESSAGES = "messages_json"
        private const val KEY_API = "api_config_json"
        private const val KEY_APP_PREFS = "app_prefs_json"
        private const val KEY_APK = "apk_config_json"
        private const val KEY_CREDIT = "demo_credit"
        private const val KEY_ARCHIVED = "archived_phones"

        fun defaultContacts(): List<Contact> = listOf(
            Contact("c1", "علی رضایی", "09123456789", "مشتریان", "مشتری عمده تهران", 0),
            Contact("c2", "سارا محمدی", "09129876543", "همکاران", "پشتیبانی پنل پیامک", 1),
            Contact("c3", "فروشگاه بهار", "09351112233", "ویژه", "ارسال فاکتور و کد رهگیری", 2),
            Contact("c4", "حسین کریمی", "09012223344", "پشتیبانی", "تکنسین شبکه", 3)
        )

        fun defaultMessages(): List<SmsMessage> = listOf(
            SmsMessage("m1", "09123456789", true, "سلام جناب رضایی، سفارش شماره ۴۸۲۰ با موفقیت ثبت شد.", "09:15", "امروز", "delivered", "18492031", "50004001234567", true),
            SmsMessage("m2", "09123456789", false, "ممنون، لطفاً کد رهگیری پست را هم همینجا پیامک کنید.", "09:42", "امروز", "delivered", "18492104", "50004001234567", true),
            SmsMessage("m3", "09129876543", false, "گزارش ارسال‌های صبح آماده شد؛ خط ۵۰۰۰ فعال است.", "10:05", "امروز", "delivered", "18492219", "50004001234567", false),
            SmsMessage("m4", "09351112233", true, "فاکتور دوره جدید صادر شد. برای تایید عدد ۱ را ارسال کنید.", "دیروز", "دیروز", "delivered", "18480112", "50004001234567", true),
            SmsMessage("m5", "09351112233", false, "۱ - تایید است، ممنون.", "دیروز", "دیروز", "delivered", "18480409", "50004001234567", true),
            SmsMessage("m6", "09197778899", false, "سلام وقت بخیر، قیمت بسته‌های پیامکی شرکتی را می‌خواستم بپرسم.", "10:18", "امروز", "delivered", "18492451", "50004001234567", false)
        )
    }
}
