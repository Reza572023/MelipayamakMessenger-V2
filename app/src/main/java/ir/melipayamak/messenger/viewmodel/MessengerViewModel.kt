package ir.melipayamak.messenger.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import ir.melipayamak.messenger.data.AppStorage
import ir.melipayamak.messenger.model.ApiConfig
import ir.melipayamak.messenger.model.ApkInfoConfig
import ir.melipayamak.messenger.model.AppPreferences
import ir.melipayamak.messenger.model.Contact
import ir.melipayamak.messenger.model.ConversationSummary
import ir.melipayamak.messenger.model.SmsMessage
import ir.melipayamak.messenger.model.calcSmsParts
import ir.melipayamak.messenger.model.normalizePhone
import ir.melipayamak.messenger.network.MelipayamakClient
import ir.melipayamak.messenger.notify.SmsNotifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UiState(
    val contacts: List<Contact> = emptyList(),
    val messages: List<SmsMessage> = emptyList(),
    val archivedPhones: Set<String> = emptySet(),
    val apiConfig: ApiConfig = ApiConfig(),
    val appPrefs: AppPreferences = AppPreferences(),
    val apkConfig: ApkInfoConfig = ApkInfoConfig(),
    val credit: Int = 1450,
    val creditDisplay: String = "1,450",
    val basePriceDisplay: String? = null,
    val rialBalanceDisplay: String? = null,
    val activePhone: String? = null,
    val statusMessage: String? = null,
    val isSyncing: Boolean = false
)

class MessengerViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = AppStorage(application)
    private val initialCredit = storage.loadCredit()
    private val _state = MutableStateFlow(
        UiState(
            contacts = storage.loadContacts(),
            messages = storage.loadMessages(),
            archivedPhones = storage.loadArchivedPhones(),
            apiConfig = storage.loadApiConfig(),
            appPrefs = storage.loadAppPrefs(),
            apkConfig = storage.loadApkConfig(),
            credit = initialCredit,
            creditDisplay = formatCreditDisplay(initialCredit.toDouble())
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    init {
        SmsNotifier.ensureChannel(application)
        syncNotificationBadge()
        val cfg = _state.value.apiConfig
        if (!cfg.demoMode && cfg.username.isNotBlank() && cfg.password.isNotBlank()) {
            refreshCredit(silent = true)
            syncAllMessages(silentIfEmpty = true)
        }
    }

    private fun nowTime(): String = timeFormat.format(Date())

    private fun unreadVisibleCount(
        messages: List<SmsMessage> = _state.value.messages,
        archived: Set<String> = _state.value.archivedPhones
    ): Int {
        return messages.count { !it.isOutgoing && !it.read && !archived.contains(normalizePhone(it.phone)) }
    }

    private fun syncNotificationBadge(
        messages: List<SmsMessage> = _state.value.messages,
        archived: Set<String> = _state.value.archivedPhones
    ) {
        if (unreadVisibleCount(messages, archived) == 0) {
            SmsNotifier.cancelAll(getApplication())
        }
    }

    private fun JsonObject.getIgnoreCase(key: String): JsonElement? {
        for ((k, v) in entrySet()) {
            if (k.equals(key, ignoreCase = true)) return v
        }
        return null
    }

    private fun JsonObject.getStringAny(vararg keys: String): String {
        for (k in keys) {
            val el = getIgnoreCase(k)
            if (el != null && !el.isJsonNull) {
                val s = runCatching { el.asString }.getOrNull()
                if (!s.isNullOrBlank()) return s.trim()
            }
        }
        return ""
    }

    private fun JsonObject.getIntAny(vararg keys: String): Int? {
        for (k in keys) {
            val el = getIgnoreCase(k)
            if (el != null && !el.isJsonNull) {
                val v = runCatching { el.asString.trim().toIntOrNull() }.getOrNull()
                if (v != null) return v
            }
        }
        return null
    }

    private fun parseCreditDouble(raw: String): Double? {
        val cleaned = raw
            .replace(",", "")
            .replace("،", "")
            .trim()
            .replace(Regex("[^0-9.-]"), "")
        return cleaned.toDoubleOrNull()
    }

    private fun formatCreditDisplay(value: Double): String {
        val whole = value.toLong()
        return if (kotlin.math.abs(value - whole) < 0.005) {
            String.format(Locale.US, "%,d", whole)
        } else {
            val rounded = kotlin.math.round(value * 100.0) / 100.0
            val parts = String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
            val dotIdx = parts.indexOf('.')
            if (dotIdx >= 0) {
                val intPart = parts.substring(0, dotIdx).toLongOrNull() ?: whole
                val fracPart = parts.substring(dotIdx + 1)
                String.format(Locale.US, "%,d", intPart) + "." + fracPart
            } else {
                String.format(Locale.US, "%,d", rounded.toLong())
            }
        }
    }

    private fun extractMessagesArray(resp: JsonObject): JsonArray? {
        val candidateKeys = listOf("Data", "Messages", "data", "messages", "Value", "value")
        for (k in candidateKeys) {
            val el = resp.getIgnoreCase(k) ?: continue
            if (el.isJsonNull) continue
            if (el.isJsonArray) return el.asJsonArray
            if (el.isJsonPrimitive && el.asJsonPrimitive.isString) {
                val str = el.asString.trim()
                if (str.startsWith("[")) {
                    val parsed = runCatching { JsonParser.parseString(str) }.getOrNull()
                    if (parsed != null && parsed.isJsonArray) return parsed.asJsonArray
                }
            }
        }
        return null
    }

    private fun parsePanelMessage(obj: JsonObject, fallbackIsOutgoing: Boolean, senderLine: String): SmsMessage? {
        val body = obj.getStringAny("Body", "Message", "Text", "body", "text")
        if (body.isBlank()) return null

        val msgType = obj.getIntAny("Type", "Location", "IsSent")
        val isOutgoing = when {
            msgType == 2 -> true
            msgType == 1 -> false
            else -> fallbackIsOutgoing
        }

        val peerRaw = if (isOutgoing) {
            obj.getStringAny("Receiver", "To", "Mobile", "Recipient", "Sender")
        } else {
            obj.getStringAny("Sender", "From", "Mobile", "Receiver")
        }
        val peerPhone = normalizePhone(peerRaw)
        if (peerPhone.isBlank()) return null

        val recId = obj.getStringAny("MsgID", "RecID", "RecId", "ID", "Id")
        val rawDate = obj.getStringAny("SendDate", "Date", "InsertDate", "CreateDate")
        val displayTime = if (rawDate.isNotBlank()) {
            // Try showing HH:mm or concise date string from panel
            val match = Regex("\\b(\\d{1,2}:\\d{2})\\b").find(rawDate)
            match?.value ?: rawDate.take(10)
        } else {
            nowTime()
        }
        val displayDate = if (rawDate.isNotBlank()) rawDate.take(10) else "پنل"

        val idKey = if (recId.isNotBlank()) {
            "${if (isOutgoing) "out" else "in"}_$recId"
        } else {
            "${if (isOutgoing) "out" else "in"}_${peerPhone}_${body.hashCode()}_${rawDate.hashCode()}"
        }

        return SmsMessage(
            id = idKey,
            phone = peerPhone,
            isOutgoing = isOutgoing,
            text = body,
            time = displayTime,
            date = displayDate,
            status = if (isOutgoing) "delivered" else "delivered",
            recId = recId,
            line = obj.getStringAny("LineNumber", "From").ifBlank { senderLine },
            read = isOutgoing || _state.value.activePhone == peerPhone
        )
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    fun getContactForPhone(phone: String): Contact? {
        val target = normalizePhone(phone)
        return _state.value.contacts.firstOrNull { normalizePhone(it.phone) == target }
    }

    fun getConversations(filter: String, query: String): List<ConversationSummary> {
        val st = _state.value
        val grouped = LinkedHashMap<String, MutableList<SmsMessage>>()
        st.messages.forEach { msg ->
            val p = normalizePhone(msg.phone)
            grouped.getOrPut(p) { mutableListOf() }.add(msg)
        }
        val q = query.trim().lowercase()
        return grouped.entries.map { (phone, list) ->
            val contact = st.contacts.firstOrNull { normalizePhone(it.phone) == phone }
            val unread = list.count { !it.isOutgoing && !it.read }
            ConversationSummary(phone, contact, list.last(), unread)
        }.reversed().filter { conv ->
            val isArchived = st.archivedPhones.contains(conv.phone)
            val matchesFilter = when (filter) {
                "archived" -> isArchived
                "unread" -> !isArchived && conv.unreadCount > 0
                "in" -> !isArchived && !conv.lastMessage.isOutgoing
                "out" -> !isArchived && conv.lastMessage.isOutgoing
                else -> !isArchived
            }
            val matchesQuery = q.isEmpty() ||
                (conv.contact?.name?.lowercase()?.contains(q) == true) ||
                conv.phone.contains(q) ||
                conv.lastMessage.text.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    fun openChat(phone: String) {
        val p = normalizePhone(phone)
        val updated = _state.value.messages.map {
            if (normalizePhone(it.phone) == p && !it.isOutgoing && !it.read) it.copy(read = true) else it
        }
        storage.saveMessages(updated)
        SmsNotifier.cancelForPhone(getApplication(), p)
        syncNotificationBadge(updated, _state.value.archivedPhones)
        _state.update { it.copy(activePhone = p, messages = updated) }
    }

    fun closeChat() {
        _state.update { it.copy(activePhone = null) }
    }

    fun isPhoneArchived(phone: String): Boolean {
        return _state.value.archivedPhones.contains(normalizePhone(phone))
    }

    fun archiveConversation(phone: String) {
        val clean = normalizePhone(phone)
        val updated = _state.value.archivedPhones + clean
        storage.saveArchivedPhones(updated)
        SmsNotifier.cancelForPhone(getApplication(), clean)
        syncNotificationBadge(_state.value.messages, updated)
        _state.update {
            it.copy(
                archivedPhones = updated,
                activePhone = if (it.activePhone == clean) null else it.activePhone,
                statusMessage = "گفتگو به بایگانی منتقل شد."
            )
        }
    }

    fun unarchiveConversation(phone: String) {
        val clean = normalizePhone(phone)
        val updated = _state.value.archivedPhones - clean
        storage.saveArchivedPhones(updated)
        SmsNotifier.cancelForPhone(getApplication(), clean)
        syncNotificationBadge(_state.value.messages, updated)
        _state.update {
            it.copy(
                archivedPhones = updated,
                statusMessage = "گفتگو از بایگانی بازگردانده شد."
            )
        }
    }

    fun deleteConversation(phone: String) {
        val clean = normalizePhone(phone)
        val updatedMessages = _state.value.messages.filterNot { normalizePhone(it.phone) == clean }
        val updatedArchived = _state.value.archivedPhones - clean
        storage.saveMessages(updatedMessages)
        storage.saveArchivedPhones(updatedArchived)
        SmsNotifier.cancelForPhone(getApplication(), clean)
        syncNotificationBadge(updatedMessages, updatedArchived)
        _state.update {
            it.copy(
                messages = updatedMessages,
                archivedPhones = updatedArchived,
                activePhone = if (it.activePhone == clean) null else it.activePhone,
                statusMessage = "گفتگو حذف شد."
            )
        }
    }

    fun saveContact(existingId: String?, name: String, phone: String, group: String, note: String) {
        val cleanPhone = normalizePhone(phone)
        if (name.isBlank() || cleanPhone.isBlank()) return
        val current = _state.value.contacts.toMutableList()
        if (existingId != null) {
            val idx = current.indexOfFirst { it.id == existingId }
            if (idx >= 0) {
                current[idx] = current[idx].copy(name = name.trim(), phone = cleanPhone, group = group, note = note.trim())
            }
        } else {
            val samePhoneIdx = current.indexOfFirst { normalizePhone(it.phone) == cleanPhone }
            if (samePhoneIdx >= 0) {
                current[samePhoneIdx] = current[samePhoneIdx].copy(name = name.trim(), group = group, note = note.trim())
            } else {
                current.add(
                    Contact(
                        id = "c_${System.currentTimeMillis()}",
                        name = name.trim(),
                        phone = cleanPhone,
                        group = group,
                        note = note.trim(),
                        colorIndex = current.size % 6
                    )
                )
            }
        }
        storage.saveContacts(current)
        _state.update { it.copy(contacts = current, statusMessage = "مخاطب ذخیره شد.") }
    }

    fun deleteContact(contactId: String) {
        val updated = _state.value.contacts.filterNot { it.id == contactId }
        storage.saveContacts(updated)
        _state.update { it.copy(contacts = updated, statusMessage = "مخاطب حذف شد.") }
    }

    private fun notifyIncomingIfEnabled(phone: String, body: String) {
        val p = _state.value.appPrefs
        if (!p.notificationsEnabled) return
        val senderTitle = getContactForPhone(phone)?.name ?: phone
        SmsNotifier.showIncomingNotification(
            context = getApplication(),
            senderTitle = senderTitle,
            phone = phone,
            body = body,
            soundEnabled = p.soundEnabled,
            vibrateEnabled = p.vibrateEnabled,
            unreadCount = unreadVisibleCount().coerceAtLeast(1)
        )
    }

    fun sendSms(phone: String, text: String) {
        val cleanPhone = normalizePhone(phone)
        val body = text.trim()
        if (cleanPhone.isBlank() || body.isBlank()) return

        val msgId = "m_${System.currentTimeMillis()}"
        val apiCfg = _state.value.apiConfig
        val parts = calcSmsParts(body).parts

        val newMsg = SmsMessage(
            id = msgId,
            phone = cleanPhone,
            isOutgoing = true,
            text = body,
            time = nowTime(),
            status = "sending",
            line = apiCfg.senderLine,
            read = true
        )
        val nextMsgs = _state.value.messages + newMsg
        val nextCredit = (_state.value.credit - parts).coerceAtLeast(0)
        storage.saveMessages(nextMsgs)
        storage.saveCredit(nextCredit)
        _state.update { it.copy(messages = nextMsgs, credit = nextCredit, creditDisplay = formatCreditDisplay(nextCredit.toDouble())) }

        viewModelScope.launch {
            if (apiCfg.demoMode || apiCfg.username.isBlank() || apiCfg.password.isBlank()) {
                delay(500)
                updateMessageStatus(msgId, "sent", (18493000..18499999).random().toString())
                delay(900)
                updateMessageStatus(msgId, "delivered", null)
            } else {
                runCatching {
                    MelipayamakClient.api.sendSms(
                        username = apiCfg.username,
                        password = apiCfg.password,
                        to = cleanPhone,
                        from = apiCfg.senderLine,
                        text = body
                    )
                }.onSuccess { resp ->
                    val retStatus = resp.getIntAny("RetStatus", "retStatus") ?: 0
                    val value = resp.getStringAny("Value", "value")
                    if (retStatus == 1) {
                        updateMessageStatus(msgId, "sent", value)
                        refreshCredit(silent = true)
                    } else {
                        updateMessageStatus(msgId, "failed", value)
                        _state.update { it.copy(statusMessage = "خطای پنل: ${resp.getStringAny("StrRetStatus", "strRetStatus").ifBlank { value }}") }
                    }
                }.onFailure { err ->
                    updateMessageStatus(msgId, "failed", "")
                    _state.update { it.copy(statusMessage = "خطای اتصال: ${err.localizedMessage}") }
                }
            }
        }
    }

    private fun updateMessageStatus(msgId: String, status: String, recId: String?) {
        val updated = _state.value.messages.map { m ->
            if (m.id == msgId) m.copy(status = status, recId = recId ?: m.recId) else m
        }
        storage.saveMessages(updated)
        _state.update { it.copy(messages = updated) }
    }

    fun refreshCredit(silent: Boolean = false) {
        val cfg = _state.value.apiConfig
        if (cfg.demoMode) {
            if (!silent) {
                _state.update { it.copy(statusMessage = "تست حالت دمو موفق بود (اعتبار: ${it.creditDisplay} پیامک).") }
            }
            return
        }
        if (cfg.username.isBlank() || cfg.password.isBlank()) {
            if (!silent) {
                _state.update { it.copy(statusMessage = "ابتدا نام کاربری و رمز/کلید API را وارد کنید.") }
            }
            return
        }
        viewModelScope.launch {
            runCatching {
                MelipayamakClient.api.getCredit(cfg.username, cfg.password)
            }.onSuccess { resp ->
                val rawValue = resp.getStringAny("Value", "value", "Credit", "credit")
                val ret = resp.getIntAny("RetStatus", "retStatus") ?: -99
                val parsedDouble = parseCreditDouble(rawValue)
                if (ret == 1 || (ret == -99 && parsedDouble != null)) {
                    val creditInt = parsedDouble?.toInt() ?: _state.value.credit
                    val display = parsedDouble?.let { formatCreditDisplay(it) } ?: creditInt.toString()
                    storage.saveCredit(creditInt)
                    // Also fetch GetBasePrice (Rial tariff per SMS) to compute approximate Rial balance
                    val basePriceDouble = runCatching {
                        val bpResp = MelipayamakClient.api.getBasePrice(cfg.username, cfg.password)
                        val bpRaw = bpResp.getStringAny("Value", "value", "Price", "price")
                        val bpRet = bpResp.getIntAny("RetStatus", "retStatus") ?: -99
                        val bpVal = parseCreditDouble(bpRaw)
                        if ((bpRet == 1 || bpRet == -99) && bpVal != null && bpVal > 0.0) bpVal else null
                    }.getOrNull()

                    val rialDisp = if (basePriceDouble != null && parsedDouble != null) {
                        val rialTotal = kotlin.math.round(parsedDouble * basePriceDouble).toLong()
                        String.format(Locale.US, "%,d ریال", rialTotal)
                    } else {
                        null
                    }
                    val bpDisp = basePriceDouble?.let { formatCreditDisplay(it) + " ریال" }

                    val summaryText = if (rialDisp != null) {
                        "اعتبار: $display پیامک (≈ $rialDisp)"
                    } else {
                        "اعتبار پنل به‌روز شد: $display پیامک"
                    }

                    _state.update {
                        it.copy(
                            credit = creditInt,
                            creditDisplay = display,
                            basePriceDisplay = bpDisp,
                            rialBalanceDisplay = rialDisp,
                            statusMessage = if (silent) it.statusMessage else summaryText
                        )
                    }
                } else if (!silent) {
                    val msg = resp.getStringAny("StrRetStatus", "strRetStatus").ifBlank { rawValue }
                    _state.update { it.copy(statusMessage = "خطا در دریافت اعتبار: $msg") }
                }
            }.onFailure { err ->
                if (!silent) {
                    _state.update { it.copy(statusMessage = "خطا در اتصال برای دریافت اعتبار: ${err.localizedMessage}") }
                }
            }
        }
    }

    fun syncIncomingMessages(silentIfEmpty: Boolean = false) {
        syncAllMessages(silentIfEmpty = silentIfEmpty)
    }

    fun syncAllMessages(silentIfEmpty: Boolean = false) {
        val cfg = _state.value.apiConfig
        if (cfg.demoMode || cfg.username.isBlank() || cfg.password.isBlank()) {
            if (silentIfEmpty) return
            val samplePhone = "09354445566"
            val sampleBody = "سلام، پیامک دریافتی جدید از طریق شبیه‌ساز ملی پیامک."
            val sample = SmsMessage(
                id = "m_in_${System.currentTimeMillis()}",
                phone = samplePhone,
                isOutgoing = false,
                text = sampleBody,
                time = nowTime(),
                status = "delivered",
                recId = (18495000..18499999).random().toString(),
                line = cfg.senderLine,
                read = _state.value.activePhone == samplePhone
            )
            val updated = _state.value.messages + sample
            storage.saveMessages(updated)
            _state.update { it.copy(messages = updated, statusMessage = "یک پیامک دریافتی جدید (دمو) اضافه شد.") }
            notifyIncomingIfEnabled(samplePhone, sampleBody)
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isSyncing = true) }

            val newlyAdded = mutableListOf<SmsMessage>()
            val existingIds = _state.value.messages.map { it.id }.toMutableSet()
            val existingRecKeys = _state.value.messages
                .filter { it.recId.isNotBlank() }
                .map { "${if (it.isOutgoing) "out" else "in"}_${it.recId}" }
                .toMutableSet()

            var lastError: String? = null

            // Fetch BOTH received (location = 1) AND sent (location = 2) from Melipayamak panel
            val locations = listOf(1 to false, 2 to true)
            for ((loc, isOutDefault) in locations) {
                runCatching {
                    MelipayamakClient.api.getMessages(
                        username = cfg.username,
                        password = cfg.password,
                        location = loc,
                        index = 0,
                        count = 100,
                        from = ""
                    )
                }.onSuccess { resp ->
                    val arr = extractMessagesArray(resp)
                    if (arr == null) {
                        val ret = resp.getIntAny("RetStatus", "retStatus")
                        if (ret != null && ret != 1) {
                            lastError = resp.getStringAny("StrRetStatus", "strRetStatus", "Value")
                        }
                    } else {
                        arr.forEach { el ->
                            if (!el.isJsonObject) return@forEach
                            val msg = parsePanelMessage(el.asJsonObject, isOutDefault, cfg.senderLine) ?: return@forEach
                            val recKey = if (msg.recId.isNotBlank()) "${if (msg.isOutgoing) "out" else "in"}_${msg.recId}" else ""
                            val isDup = existingIds.contains(msg.id) || (recKey.isNotBlank() && existingRecKeys.contains(recKey))
                            if (!isDup) {
                                existingIds.add(msg.id)
                                if (recKey.isNotBlank()) existingRecKeys.add(recKey)
                                newlyAdded.add(msg)
                            }
                        }
                    }
                }.onFailure { err ->
                    lastError = err.localizedMessage ?: "خطای شبکه"
                }
            }

            if (newlyAdded.isNotEmpty()) {
                val merged = _state.value.messages + newlyAdded.reversed()
                storage.saveMessages(merged)
                val inCount = newlyAdded.count { !it.isOutgoing }
                val outCount = newlyAdded.count { it.isOutgoing }
                _state.update {
                    it.copy(
                        isSyncing = false,
                        messages = merged,
                        statusMessage = "همگام‌سازی انجام شد: $inCount دریافتی و $outCount ارسالی جدید."
                    )
                }
                val newestIncoming = newlyAdded.firstOrNull { !it.isOutgoing }
                if (newestIncoming != null) {
                    notifyIncomingIfEnabled(newestIncoming.phone, newestIncoming.text)
                }
            } else {
                _state.update {
                    it.copy(
                        isSyncing = false,
                        statusMessage = when {
                            lastError != null && !silentIfEmpty -> "خطا در دریافت از پنل: $lastError"
                            silentIfEmpty -> it.statusMessage
                            else -> "پیام جدیدی در پنل پیدا نشد."
                        }
                    )
                }
            }

            // Always refresh panel credit after sync
            refreshCredit(silent = true)
        }
    }

    fun sendTestNotification() {
        val samplePhone = "09123456789"
        notifyIncomingIfEnabled(samplePhone, "این یک اعلان آزمایشی از پیام‌رسان ملی پیامک است.")
        _state.update { it.copy(statusMessage = "اعلان آزمایشی ارسال شد (نوار اعلان گوشی را بررسی کنید).") }
    }

    fun testConnection() {
        refreshCredit(silent = false)
    }

    fun saveApiConfig(config: ApiConfig) {
        storage.saveApiConfig(config)
        _state.update { it.copy(apiConfig = config, statusMessage = "تنظیمات وب‌سرویس ذخیره شد.") }
        if (!config.demoMode && config.username.isNotBlank() && config.password.isNotBlank()) {
            refreshCredit(silent = false)
            syncAllMessages(silentIfEmpty = true)
        }
    }

    fun saveAppPrefs(prefs: AppPreferences) {
        storage.saveAppPrefs(prefs)
        _state.update { it.copy(appPrefs = prefs) }
    }

    fun saveApkConfig(config: ApkInfoConfig) {
        storage.saveApkConfig(config)
        _state.update { it.copy(apkConfig = config, statusMessage = "مشخصات APK ذخیره شد.") }
    }

    fun resetDemoData() {
        storage.resetDefaults()
        SmsNotifier.cancelAll(getApplication())
        _state.update {
            UiState(
                contacts = AppStorage.defaultContacts(),
                messages = AppStorage.defaultMessages(),
                archivedPhones = emptySet(),
                apiConfig = ApiConfig(),
                appPrefs = AppPreferences(),
                apkConfig = ApkInfoConfig(),
                credit = 1450,
                creditDisplay = "1450",
                statusMessage = "داده‌های نمونه بازنشانی شدند."
            )
        }
    }
}
