package ir.melipayamak.messenger.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.melipayamak.messenger.data.AppStorage
import ir.melipayamak.messenger.model.ApiConfig
import ir.melipayamak.messenger.model.ApkInfoConfig
import ir.melipayamak.messenger.model.AppPreferences
import ir.melipayamak.messenger.model.Contact
import ir.melipayamak.messenger.model.ConversationSummary
import ir.melipayamak.messenger.model.SmsMessage
import ir.melipayamak.messenger.model.calcSmsParts
import ir.melipayamak.messenger.model.normalizePhone
import ir.melipayamak.messenger.network.PanelSoap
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
    val panelCredit: String? = null,
    val credit: Int = 1450,
    val activePhone: String? = null,
    val statusMessage: String? = null,
    val isSyncing: Boolean = false
)

class MessengerViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = AppStorage(application)
    private val _state = MutableStateFlow(
        UiState(
            contacts = storage.loadContacts(),
            messages = storage.loadMessages().map { msg ->
                if (!msg.read && AppStorage.defaultMessages().contains(msg)) msg.copy(read = true) else msg
            },
            archivedPhones = storage.loadArchivedPhones(),
            apiConfig = storage.loadApiConfig(),
            appPrefs = storage.loadAppPrefs(),
            apkConfig = storage.loadApkConfig(),
            credit = storage.loadCredit()
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    init {
        SmsNotifier.ensureChannel(application)
        clearStaleAlerts()
    }

    private fun clearStaleAlerts() {
        val unread = _state.value.messages.filter { !it.isOutgoing && !it.read }.map { normalizePhone(it.phone) }.toSet()
        SmsNotifier.clearStale(getApplication(), unread)
    }

    private fun nowTime(): String = timeFormat.format(Date())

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
            if (filter == "out" && !msg.isOutgoing || filter == "in" && msg.isOutgoing) return@forEach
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
        _state.update { it.copy(activePhone = p, messages = updated) }
        clearStaleAlerts()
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
        SmsNotifier.clearStale(getApplication(), updatedMessages.filter { !it.isOutgoing && !it.read }.map { normalizePhone(it.phone) }.toSet())
        storage.saveMessages(updatedMessages)
        storage.saveArchivedPhones(updatedArchived)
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

    private fun notifyIncomingIfEnabled(phone: String, body: String, test: Boolean = false) {
        val p = _state.value.appPrefs
        if (!p.notificationsEnabled) return
        val senderTitle = getContactForPhone(phone)?.name ?: phone
        SmsNotifier.showIncomingNotification(
            context = getApplication(),
            senderTitle = senderTitle,
            phone = phone,
            body = body,
            soundEnabled = p.soundEnabled,
            test = test,
            vibrateEnabled = p.vibrateEnabled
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
        val nextCredit = if (apiCfg.demoMode) (_state.value.credit - parts).coerceAtLeast(0) else _state.value.credit
        storage.saveMessages(nextMsgs)
        storage.saveCredit(nextCredit)
        _state.update { it.copy(messages = nextMsgs, credit = nextCredit) }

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
                    val retStatus = resp.get("RetStatus")?.asInt ?: 0
                    val value = resp.get("Value")?.asString ?: ""
                    if (retStatus == 1) {
                        updateMessageStatus(msgId, "sent", value)
                        _state.update { it.copy(panelCredit = null) }
                    } else {
                        updateMessageStatus(msgId, "failed", value)
                        _state.update { it.copy(statusMessage = "خطای پنل: ${resp.get("StrRetStatus")?.asString ?: value}") }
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

    private var sentJob: kotlinx.coroutines.Job? = null
    private fun syncSent(cfg: ApiConfig, silent: Boolean) {
        if (sentJob?.isActive == true) return
        sentJob = viewModelScope.launch {
            try {
                val rows = PanelSoap.sent(cfg)
                if (_state.value.apiConfig != cfg) return@launch
                val existing = _state.value.messages
                val seen = existing.filter { it.isOutgoing && it.panelOwner == cfg.username }
                    .map { it.panelMsgId to normalizePhone(it.phone) }.toMutableSet()
                val added = mutableListOf<SmsMessage>()
                var missing = 0
                for (row in rows) {
                    val phones = row.receiver.split(',', ';', '،', '\n').map { normalizePhone(it) }.filter { it.isNotBlank() }
                    if (phones.isEmpty()) missing++
                    for (phone in phones) {
                        if (!seen.add(row.id to phone)) continue
                        added.add(SmsMessage(id = "out_${row.id}_$phone", phone = phone, isOutgoing = true,
                            text = row.body, time = row.date.substringAfter('T', "").take(5), date = row.date.take(10),
                            status = "sent", line = row.sender, read = true, panelMsgId = row.id, panelOwner = cfg.username))
                    }
                }
                val merged = existing + added
                if (added.isNotEmpty()) storage.saveMessages(merged)
                _state.update { it.copy(messages = merged, statusMessage = if (silent) it.statusMessage else
                    "ارسالی پنل: ${added.size} پیام جدید" + if (missing > 0) "؛ $missing پیام بدون شماره گیرنده" else "") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!silent) _state.update { it.copy(statusMessage = "دریافت پیام‌های ارسالی پنل ناموفق بود") }
            }
        }
    }

    fun syncIncomingMessages(silentIfEmpty: Boolean = false) {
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
            if (_state.value.activePhone != samplePhone) notifyIncomingIfEnabled(samplePhone, sampleBody)
            return
        }

        syncSent(cfg, silentIfEmpty)
        viewModelScope.launch {
            _state.update { it.copy(isSyncing = true) }
            runCatching {
                MelipayamakClient.api.getMessages(
                    username = cfg.username,
                    password = cfg.password,
                    location = 1,
                    index = 0,
                    count = 20,
                    from = ""
                )
            }.onSuccess { resp ->
                if (_state.value.apiConfig != cfg) return@onSuccess
                val data = listOf("Data", "Value").mapNotNull { resp.get(it) }.firstOrNull { it.isJsonArray }?.asJsonArray
                val verified = mutableMapOf<String, Long>()
                val existingIds = _state.value.messages.map { it.recId }.toSet()
                val incoming = mutableListOf<SmsMessage>()
                data?.forEach { elem ->
                    val obj = elem.asJsonObject
                    fun field(name: String) = obj.entrySet().firstOrNull { it.key.equals(name, true) }?.value?.takeIf { it.isJsonPrimitive }?.asString
                    val msgId = field("MsgID")?.toLongOrNull()?.takeIf { it > 0 }
                    val recId = msgId?.toString() ?: field("RecID") ?: ""
                    val sender = normalizePhone(field("Sender") ?: "")
                    val body = field("Body") ?: ""
                    if (msgId != null) verified[recId] = msgId
                    if (sender.isNotBlank() && body.isNotBlank() && !existingIds.contains(recId)) {
                        incoming.add(
                            SmsMessage(
                                id = "in_${recId.ifBlank { System.currentTimeMillis().toString() }}",
                                phone = sender,
                                isOutgoing = false,
                                text = body,
                                time = nowTime(),
                                status = "delivered",
                                recId = recId,
                                line = cfg.senderLine,
                                read = _state.value.activePhone == sender
                            )
                        )
                    }
                }
                val merged = (_state.value.messages + incoming.reversed()).map { m ->
                    val id = verified[m.recId]
                    if (id != null && !m.isOutgoing && m.id == "in_$id" && (m.panelOwner == null || m.panelOwner == cfg.username))
                        m.copy(panelMsgId = id, panelOwner = cfg.username) else m
                }
                storage.saveMessages(merged)
                _state.update {
                    it.copy(
                        isSyncing = false,
                        messages = merged,
                        statusMessage = when {
                            incoming.isNotEmpty() -> "${incoming.size} پیامک جدید دریافت شد."
                            silentIfEmpty -> it.statusMessage
                            else -> "پیامک جدیدی وجود ندارد."
                        }
                    )
                }
                incoming.filterNot { it.read }.distinctBy { it.phone }.forEach { newest ->
                    notifyIncomingIfEnabled(newest.phone, newest.text)
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isSyncing = false,
                        statusMessage = if (silentIfEmpty) it.statusMessage else "خطا در دریافت: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun sendTestNotification() {
        val samplePhone = "09123456789"
        notifyIncomingIfEnabled(samplePhone, "این یک اعلان آزمایشی از پیام‌رسان ملی پیامک است.", test = true)
        _state.update { it.copy(statusMessage = "اعلان آزمایشی ارسال شد (نوار اعلان گوشی را بررسی کنید).") }
    }

    private val removing = mutableSetOf<Long>()
    fun removeInbox(msg: SmsMessage) {
        val cfg = _state.value.apiConfig
        val id = msg.panelMsgId ?: return
        if (cfg.demoMode || msg.isOutgoing || msg.panelOwner != cfg.username || msg !in _state.value.messages || !removing.add(id)) return
        viewModelScope.launch {
            try {
                PanelSoap.removeInbox(cfg, id)
                val next = _state.value.messages.filterNot { it.panelMsgId == id && it.panelOwner == cfg.username && !it.isOutgoing }
                storage.saveMessages(next)
                _state.update { it.copy(messages = next, statusMessage = "پیام از صندوق پنل حذف شد") }
                clearStaleAlerts()
            } catch (e: Exception) {
                _state.update { it.copy(statusMessage = "حذف تأیید نشد: ${e.localizedMessage}") }
            } finally { removing.remove(id) }
        }
    }

    private var creditRequest = 0
    fun testConnection(cfg: ApiConfig) {
        if (cfg.demoMode) {
            _state.update { it.copy(statusMessage = "حالت دمو روشن است؛ برای تست واقعی آن را خاموش کنید.") }
            return
        }
        val ticket = ++creditRequest
        viewModelScope.launch {
            _state.update { it.copy(isSyncing = true) }
            runCatching {
                require(cfg.username.isNotBlank() && cfg.password.isNotBlank()) { "نام کاربری و رمز وب‌سرویس را وارد کنید" }
                fun amount(raw: String): String {
                    val n = raw.trim().toBigDecimalOrNull() ?: error("اعتبار نامعتبر")
                    check(n.signum() >= 0) { "خطای اعتبار: $raw" }
                    return n.stripTrailingZeros().toPlainString()
                }
                val creditVal = runCatching { amount(PanelSoap.credit(cfg)) }.getOrElse {
                val resp = MelipayamakClient.api.getCredit(mapOf("username" to cfg.username, "password" to cfg.password))
                fun field(key: String) = resp.get(key)?.takeIf { it.isJsonPrimitive }?.asString
                val ret = field("RetStatus")
                check(ret == "1") { "پاسخ پنل (${ret ?: "نامشخص"}): ${field("StrRetStatus") ?: "پاسخ نامعتبر"}" }
                val value = field("Value") ?: error("اعتبار در پاسخ نیست")
                    amount(value)
                }
                if (ticket != creditRequest) return@launch
                val saved = _state.value.apiConfig
                if (!saved.demoMode && saved.username == cfg.username && saved.password == cfg.password) {
                    _state.update { it.copy(panelCredit = creditVal) }
                }
                _state.update { it.copy(isSyncing = false, statusMessage = "اتصال موفق! اعتبار: $creditVal") }
            }.onFailure { err ->
                if (ticket == creditRequest) _state.update { it.copy(isSyncing = false, panelCredit = null, statusMessage = "خطا در اتصال: ${err.localizedMessage}") }
            }
        }
    }

    fun saveApiConfig(config: ApiConfig) {
        storage.saveApiConfig(config)
        _state.update { it.copy(apiConfig = config, panelCredit = null, statusMessage = "تنظیمات وب‌سرویس ذخیره شد.") }
        if (!config.demoMode && config.username.isNotBlank() && config.password.isNotBlank()) testConnection(config)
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
        _state.update {
            UiState(
                contacts = AppStorage.defaultContacts(),
                messages = AppStorage.defaultMessages(),
                apiConfig = ApiConfig(),
                appPrefs = AppPreferences(),
                apkConfig = ApkInfoConfig(),
                credit = 1450,
                statusMessage = "داده‌های نمونه بازنشانی شدند."
            )
        }
    }
}
