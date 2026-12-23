package ir.melipayamak.messenger

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import ir.melipayamak.messenger.model.ApiConfig
import ir.melipayamak.messenger.model.SmsMessage
import ir.melipayamak.messenger.network.PanelSoap
import kotlinx.coroutines.launch

@Composable
fun MessagePanelDialog(msg: SmsMessage, cfg: ApiConfig, remove: (SmsMessage) -> Unit, close: () -> Unit) {
    val verified = !cfg.demoMode && msg.panelOwner == cfg.username && msg.panelMsgId != null
    var confirm by remember { mutableStateOf(false) }
    var id by remember { mutableStateOf(if (verified) msg.panelMsgId.toString() else "") }
    var start by remember { mutableStateOf("0") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = close, title = { Text(if (confirm) "حذف از پنل؟" else "مشخصات پیام") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("${msg.phone} · ${msg.time}")
            Text(msg.text)
            if (confirm) {
                Text("این پیام دریافتی از صندوق پنل و گوشی حذف می‌شود. شناسه: ${msg.panelMsgId}")
            } else if (!cfg.demoMode) {
                if (!verified) Text("برای استعلام، MsgID پنل را وارد کنید. کد پیگیری ارسال (RecID) لزوماً شناسه پیام نیست.")
                OutlinedTextField(value = id, onValueChange = { id = it; result = "" }, enabled = !busy && !verified, label = { Text("شناسه پیام (MsgID)") }, singleLine = true)
                OutlinedTextField(value = start, onValueChange = { start = it; result = "" }, enabled = !busy, label = { Text("ردیف شروع") }, singleLine = true)
                TextButton(enabled = !busy && (id.toLongOrNull() ?: 0L) > 0 && (start.toIntOrNull() ?: -1) >= 0, onClick = {
                    busy = true
                    scope.launch {
                        result = runCatching { PanelSoap.receptions(cfg, id.toLong(), start.toInt()) }.getOrElse { "خطا در دریافت مشخصات: ${it.localizedMessage}" }
                        busy = false
                    }
                }) { Text(if (busy) "در حال استعلام…" else "استعلام گیرندگان و تحویل") }
                Text(result)
                if (verified && !msg.isOutgoing) TextButton(onClick = { confirm = true }) { Text("حذف از صندوق پنل", color = MaterialTheme.colorScheme.error) }
            }
        }
    }, confirmButton = {
        if (confirm) TextButton(onClick = { remove(msg); close() }) { Text("تأیید حذف") }
        else TextButton(onClick = close) { Text("بستن") }
    }, dismissButton = {
        if (confirm) TextButton(onClick = { confirm = false }) { Text("انصراف") }
    })
}
