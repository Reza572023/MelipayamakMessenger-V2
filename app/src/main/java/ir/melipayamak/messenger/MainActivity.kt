package ir.melipayamak.messenger

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.melipayamak.messenger.model.*
import ir.melipayamak.messenger.notify.SmsNotifier
import ir.melipayamak.messenger.ui.theme.MelipayamakTheme
import ir.melipayamak.messenger.viewmodel.MessengerViewModel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val AvatarPalette = listOf(
    Color(0xFF2563EB),
    Color(0xFF059669),
    Color(0xFF7C3AED),
    Color(0xFFD97706),
    Color(0xFFE11D48),
    Color(0xFF0D9488)
)

class MainActivity : ComponentActivity() {
    private var openPhoneFromIntent by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openPhoneFromIntent = intent?.getStringExtra(SmsNotifier.EXTRA_PHONE)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MelipayamakTheme {
                    MelipayamakApp(
                        initialOpenPhone = openPhoneFromIntent,
                        onConsumedOpenPhone = { openPhoneFromIntent = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openPhoneFromIntent = intent.getStringExtra(SmsNotifier.EXTRA_PHONE)
    }
}

@Composable
fun MelipayamakApp(
    vm: MessengerViewModel = viewModel(),
    initialOpenPhone: String? = null,
    onConsumedOpenPhone: () -> Unit = {}
) {
    val state by vm.state.collectAsState()
    val balance = if (state.apiConfig.demoMode) "${state.credit} پیامک (دمو)" else state.panelCredit ?: "استعلام نشده"
    LaunchedEffect(Unit) {
        val cfg = state.apiConfig
        if (!cfg.demoMode && cfg.username.isNotBlank() && cfg.password.isNotBlank()) vm.testConnection(cfg)
    }
    var currentTab by remember { mutableStateOf(0) } // 0=Chats, 1=Contacts, 2=Settings
    var showNewSmsDialog by remember { mutableStateOf(false) }
    var editingContact by remember { mutableStateOf<Contact?>(null) }
    var showContactDialog by remember { mutableStateOf(false) }
    var prefillPhone by remember { mutableStateOf("") }

    // Request POST_NOTIFICATIONS permission on Android 13+
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Open chat when user taps a notification
    LaunchedEffect(initialOpenPhone) {
        if (!initialOpenPhone.isNullOrBlank()) {
            vm.openChat(initialOpenPhone)
            currentTab = 0
            onConsumedOpenPhone()
        }
    }

    // Automatic periodic polling for incoming SMS when app is open
    LaunchedEffect(state.apiConfig.pollIntervalSeconds, state.apiConfig.demoMode, state.apiConfig.username) {
        val intervalSec = state.apiConfig.pollIntervalSeconds
        if (intervalSec > 0 && !state.apiConfig.demoMode && state.apiConfig.username.isNotBlank()) {
            while (true) {
                delay(intervalSec * 1000L)
                vm.syncIncomingMessages(silentIfEmpty = true)
            }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearStatusMessage()
        }
    }

    val activePhone = state.activePhone
    val unreadTotal = state.messages.count { !it.isOutgoing && !it.read }
    val fontSizeSp = state.appPrefs.messageFontSizeSp

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (activePhone == null) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = {
                            BadgedBox(badge = {
                                if (unreadTotal > 0) Badge { Text("$unreadTotal") }
                            }) {
                                Icon(Icons.Default.Chat, contentDescription = "گفتگوها")
                            }
                        },
                        label = { Text("گفتگوها") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        icon = { Icon(Icons.Default.People, contentDescription = "مخاطبین") },
                        label = { Text("مخاطبین") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 2,
                        onClick = { currentTab = 2 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "تنظیمات") },
                        label = { Text("تنظیمات") }
                    )
                }
            }
        },
        floatingActionButton = {
            if (activePhone == null && currentTab == 0) {
                FloatingActionButton(onClick = { showNewSmsDialog = true }) {
                    Icon(Icons.Default.Edit, contentDescription = "پیامک جدید")
                }
            } else if (activePhone == null && currentTab == 1) {
                FloatingActionButton(onClick = {
                    editingContact = null
                    prefillPhone = ""
                    showContactDialog = true
                }) {
                    Icon(Icons.Default.PersonAdd, contentDescription = "مخاطب جدید")
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (activePhone != null) {
                val isThreadArchived = state.archivedPhones.contains(normalizePhone(activePhone))
                ChatThreadScreen(
                    phone = activePhone,
                    contact = vm.getContactForPhone(activePhone),
                    messages = state.messages.filter { normalizePhone(it.phone) == normalizePhone(activePhone) },
                    senderLine = state.apiConfig.senderLine,
                    fontSizeSp = fontSizeSp,
                    isArchived = isThreadArchived,
                    onBack = { vm.closeChat() },
                    onSend = { text -> vm.sendSms(activePhone, text) },
                    onSaveContactClick = {
                        editingContact = vm.getContactForPhone(activePhone)
                        prefillPhone = activePhone
                        showContactDialog = true
                    },
                    onToggleArchive = {
                        if (isThreadArchived) vm.unarchiveConversation(activePhone)
                        else vm.archiveConversation(activePhone)
                    },
                    panel = state.apiConfig,
                    onRemoveInbox = vm::removeInbox,
                    onDeleteConversation = { vm.deleteConversation(activePhone) }
                )
            } else {
                when (currentTab) {
                    0 -> ChatsScreen(
                        vm = vm,
                        appName = state.apkConfig.appName,
                        senderLine = state.apiConfig.senderLine,
                        credit = balance,
                        fontSizeSp = fontSizeSp,
                        archivedCount = state.archivedPhones.size,
                        isSyncing = state.isSyncing,
                        onSync = { vm.syncIncomingMessages(silentIfEmpty = false) },
                        onOpenChat = { vm.openChat(it) }
                    )
                    1 -> ContactsScreen(
                        contacts = state.contacts,
                        fontSizeSp = fontSizeSp,
                        onOpenChat = { vm.openChat(it) },
                        onEdit = {
                            editingContact = it
                            prefillPhone = it.phone
                            showContactDialog = true
                        }
                    )
                    2 -> SettingsScreen(
                        apiConfig = state.apiConfig,
                        appPrefs = state.appPrefs,
                        apkConfig = state.apkConfig,
                        credit = balance,
                        onSaveApi = { vm.saveApiConfig(it) },
                        onUpdateAppPrefs = { vm.saveAppPrefs(it) },
                        onSaveApk = { vm.saveApkConfig(it) },
                        onTestConnection = { vm.testConnection(it) },
                        onTestNotification = { vm.sendTestNotification() },
                        onSyncNow = { vm.syncIncomingMessages(silentIfEmpty = false) },
                        onResetDemo = { vm.resetDemoData() }
                    )
                }
            }
        }
    }

    if (showContactDialog) {
        ContactDialog(
            initial = editingContact,
            prefillPhone = prefillPhone,
            onDismiss = { showContactDialog = false },
            onSave = { name, phone, group, note ->
                vm.saveContact(editingContact?.id, name, phone, group, note)
                showContactDialog = false
            },
            onDelete = editingContact?.let { c ->
                {
                    vm.deleteContact(c.id)
                    showContactDialog = false
                }
            }
        )
    }

    if (showNewSmsDialog) {
        NewSmsDialog(
            contacts = state.contacts,
            onDismiss = { showNewSmsDialog = false },
            onStart = { phone, text ->
                if (text.isNotBlank()) vm.sendSms(phone, text)
                vm.openChat(phone)
                showNewSmsDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatsScreen(
    vm: MessengerViewModel,
    appName: String,
    senderLine: String,
    credit: String,
    fontSizeSp: Float,
    archivedCount: Int,
    isSyncing: Boolean,
    onSync: () -> Unit,
    onOpenChat: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var pendingDeletePhone by remember { mutableStateOf<String?>(null) }
    var menuForPhone by remember { mutableStateOf<String?>(null) }

    val conversations = vm.getConversations(filter, search)
    val archiveLabel = if (archivedCount > 0) "بایگانی ($archivedCount)" else "بایگانی"
    val filters = listOf(
        "all" to "همه",
        "unread" to "خوانده‌نشده",
        "in" to "دریافتی",
        "out" to "ارسالی",
        "archived" to archiveLabel
    )

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(appName, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("خط فعال: $senderLine", fontSize = 11.sp, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.primary,
                titleContentColor = MaterialTheme.colorScheme.onPrimary,
                actionIconContentColor = MaterialTheme.colorScheme.onPrimary
            ),
            actions = {
                IconButton(onClick = onSync, enabled = !isSyncing) {
                    Icon(Icons.Default.Refresh, contentDescription = "همگام‌سازی پیام‌های ارسالی و دریافتی")
                }
            }
        )
        Text("اعتبار پنل: $credit", modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("جستجو در نام، شماره یا متن پیام...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            items(filters) { (id, label) ->
                FilterChip(
                    selected = filter == id,
                    onClick = { filter = id },
                    label = { Text(label) }
                )
            }
        }

        HorizontalDivider()

        if (conversations.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (filter == "archived") "هیچ گفتگویی در بایگانی نیست." else "گفتگویی پیدا نشد.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(conversations, key = { it.phone }) { conv ->
                    val title = conv.contact?.name ?: conv.phone
                    val bg = conv.contact?.let { AvatarPalette[it.colorIndex % AvatarPalette.size] } ?: Color(0xFF94A3B8)
                    val isArchived = filter == "archived"

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenChat(conv.phone) }
                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(46.dp).clip(CircleShape).background(bg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (conv.contact != null) conv.contact.name.take(2) else "SMS",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(title, fontWeight = FontWeight.Bold, fontSize = fontSizeSp.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(conv.lastMessage.time, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(3.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = (if (conv.lastMessage.isOutgoing) "شما: " else "") + conv.lastMessage.text,
                                    fontSize = (fontSizeSp - 1.5f).coerceAtLeast(11f).sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (conv.unreadCount > 0) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier.size(22.dp).clip(CircleShape).background(Color(0xFF059669)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("${conv.unreadCount}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        Box {
                            IconButton(onClick = { menuForPhone = conv.phone }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "گزینه‌های گفتگو")
                            }
                            DropdownMenu(
                                expanded = menuForPhone == conv.phone,
                                onDismissRequest = { menuForPhone = null }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (isArchived) "برگرداندن از بایگانی" else "بایگانی گفتگو") },
                                    leadingIcon = {
                                        Icon(
                                            if (isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuForPhone = null
                                        if (isArchived) vm.unarchiveConversation(conv.phone)
                                        else vm.archiveConversation(conv.phone)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("حذف گفتگو", color = Color(0xFFE11D48)) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFE11D48))
                                    },
                                    onClick = {
                                        menuForPhone = null
                                        pendingDeletePhone = conv.phone
                                    }
                                )
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 72.dp))
                }
            }
        }
    }

    pendingDeletePhone?.let { targetPhone ->
        val displayName = vm.getContactForPhone(targetPhone)?.name ?: targetPhone
        AlertDialog(
            onDismissRequest = { pendingDeletePhone = null },
            title = { Text("حذف گفتگو؟") },
            text = { Text("تمام پیام‌های گفتگو با «$displayName» حذف خواهد شد.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                    onClick = {
                        vm.deleteConversation(targetPhone)
                        pendingDeletePhone = null
                    }
                ) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePhone = null }) { Text("انصراف") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatThreadScreen(
    phone: String,
    contact: Contact?,
    messages: List<SmsMessage>,
    senderLine: String,
    fontSizeSp: Float,
    isArchived: Boolean,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onSaveContactClick: () -> Unit,
    onToggleArchive: () -> Unit,
    panel: ApiConfig,
    onRemoveInbox: (SmsMessage) -> Unit,
    onDeleteConversation: () -> Unit
) {
    var selected by remember(panel) { mutableStateOf<SmsMessage?>(null) }
    selected?.let { item ->
        MessagePanelDialog(item, panel, onRemoveInbox) { selected = null }
    }
    var draft by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val partInfo = calcSmsParts(draft)
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                }
            },
            title = {
                Column {
                    Text(contact?.name ?: phone, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (contact != null) "$phone · ${contact.group}" else "شماره ذخیره‌نشده · خط $senderLine", fontSize = 11.sp, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
                }
            },
            actions = {
                TextButton(
                    onClick = onSaveContactClick,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary)
                ) {
                    Text(if (contact == null) "+ ذخیره" else "ویرایش", fontSize = 12.sp)
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "گزینه‌ها", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (isArchived) "برگرداندن از بایگانی" else "بایگانی گفتگو") },
                            leadingIcon = {
                                Icon(if (isArchived) Icons.Default.Unarchive else Icons.Default.Archive, null)
                            },
                            onClick = {
                                showMenu = false
                                onToggleArchive()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("حذف گفتگو", color = Color(0xFFE11D48)) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, null, tint = Color(0xFFE11D48))
                            },
                            onClick = {
                                showMenu = false
                                showDeleteConfirm = true
                            }
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.primary,
                titleContentColor = MaterialTheme.colorScheme.onPrimary,
                navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
            )
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val align = if (msg.isOutgoing) Alignment.End else Alignment.Start
                val bubbleColor = if (msg.isOutgoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
                val textColor = if (msg.isOutgoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                Column(Modifier.fillMaxWidth(), horizontalAlignment = align) {
                    Surface(
                        color = bubbleColor,
                        shape = RoundedCornerShape(
                            topStart = 16.dp,
                            topEnd = 16.dp,
                            bottomStart = if (msg.isOutgoing) 16.dp else 4.dp,
                            bottomEnd = if (msg.isOutgoing) 4.dp else 16.dp
                        ),
                        shadowElevation = 1.dp,
                        modifier = Modifier.widthIn(max = 300.dp).clickable { selected = msg }
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = msg.text,
                                color = textColor,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * 1.45f).sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (msg.recId.isNotBlank()) {
                                    Text("#${msg.recId}", fontSize = 10.sp, color = textColor.copy(alpha = 0.7f))
                                }
                                Text(msg.time, fontSize = 10.sp, color = textColor.copy(alpha = 0.75f))
                                if (msg.isOutgoing) {
                                    val mark = when (msg.status) {
                                        "sending" -> "◷"
                                        "sent" -> "✓"
                                        "delivered" -> "✓✓"
                                        else -> "!"
                                    }
                                    Text(mark, fontSize = 10.sp, color = textColor.copy(alpha = 0.9f))
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                    "${partInfo.length} / ${partInfo.limit} کاراکتر (${partInfo.parts} پیامک)",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("متن پیامک خود را بنویسید...", fontSize = fontSizeSp.sp) },
                        textStyle = LocalTextStyle.current.copy(fontSize = fontSizeSp.sp),
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 4,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = {
                            if (draft.isNotBlank()) {
                                onSend(draft)
                                draft = ""
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "ارسال")
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("حذف گفتگو؟") },
            text = { Text("تمام پیام‌های این گفتگو حذف خواهد شد.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteConversation()
                    }
                ) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("انصراف") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactsScreen(
    contacts: List<Contact>,
    fontSizeSp: Float,
    onOpenChat: (String) -> Unit,
    onEdit: (Contact) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("همه") }
    val groups = listOf("همه", "مشتریان", "همکاران", "پشتیبانی", "ویژه", "عمومی")

    val filtered = contacts.filter { c ->
        (selectedGroup == "همه" || c.group == selectedGroup) &&
            (search.isBlank() || c.name.contains(search, true) || c.phone.contains(search) || c.note.contains(search, true))
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("دفترچه مخاطبین (${contacts.size})", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.primary,
                titleContentColor = MaterialTheme.colorScheme.onPrimary
            )
        )

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("جستجو در نام، شماره یا یادداشت...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            items(groups) { grp ->
                FilterChip(
                    selected = selectedGroup == grp,
                    onClick = { selectedGroup = grp },
                    label = { Text(grp) }
                )
            }
        }

        HorizontalDivider()

        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered, key = { it.id }) { contact ->
                val bg = AvatarPalette[contact.colorIndex % AvatarPalette.size]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenChat(contact.phone) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(bg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(contact.name.take(2), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${contact.name} · ${contact.group}", fontWeight = FontWeight.Bold, fontSize = fontSizeSp.sp)
                        Text(contact.phone, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (contact.note.isNotBlank()) {
                            Text(contact.note, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = { onEdit(contact) }) {
                        Icon(Icons.Default.Edit, contentDescription = "ویرایش")
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(start = 68.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    apiConfig: ApiConfig,
    appPrefs: AppPreferences,
    apkConfig: ApkInfoConfig,
    credit: String,
    onSaveApi: (ApiConfig) -> Unit,
    onUpdateAppPrefs: (AppPreferences) -> Unit,
    onSaveApk: (ApkInfoConfig) -> Unit,
    onTestConnection: (ApiConfig) -> Unit,
    onTestNotification: () -> Unit,
    onSyncNow: () -> Unit,
    onResetDemo: () -> Unit
) {
    var username by remember(apiConfig) { mutableStateOf(apiConfig.username) }
    var password by remember(apiConfig) { mutableStateOf(apiConfig.password) }
    var showPass by remember { mutableStateOf(false) }
    var line by remember(apiConfig) { mutableStateOf(apiConfig.senderLine) }
    var bodyId by remember(apiConfig) { mutableStateOf(apiConfig.defaultBodyId) }
    var pollSec by remember(apiConfig) { mutableStateOf(apiConfig.pollIntervalSeconds) }
    val browser = androidx.compose.ui.platform.LocalUriHandler.current
    var demoMode by remember(apiConfig) { mutableStateOf(apiConfig.demoMode) }

    var appName by remember(apkConfig) { mutableStateOf(apkConfig.appName) }
    var pkgName by remember(apkConfig) { mutableStateOf(apkConfig.packageName) }
    var versionName by remember(apkConfig) { mutableStateOf(apkConfig.versionName) }

    val fontPresets = listOf(12f to "کوچک", 14f to "معمولی", 16f to "بزرگ", 18f to "خیلی بزرگ")
    val pollOptions = listOf(0 to "دستی", 15 to "۱۵ ثانیه", 30 to "۳۰ ثانیه", 60 to "۶۰ ثانیه")

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("تنظیمات پنل، اعلان و فونت", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.primary,
                titleContentColor = MaterialTheme.colorScheme.onPrimary
            )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Notifications & Display Font Size Card
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("اعلان پیامک جدید و نمایش", fontWeight = FontWeight.Bold, fontSize = 15.sp)

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("اعلان پیامک دریافتی (Notification)", fontSize = 13.sp)
                        Switch(
                            checked = appPrefs.notificationsEnabled,
                            onCheckedChange = { onUpdateAppPrefs(appPrefs.copy(notificationsEnabled = it)) }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("پخش صدای اعلان", fontSize = 13.sp)
                        Switch(
                            checked = appPrefs.soundEnabled,
                            enabled = appPrefs.notificationsEnabled,
                            onCheckedChange = { onUpdateAppPrefs(appPrefs.copy(soundEnabled = it)) }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("لرزش هنگام دریافت پیام", fontSize = 13.sp)
                        Switch(
                            checked = appPrefs.vibrateEnabled,
                            enabled = appPrefs.notificationsEnabled,
                            onCheckedChange = { onUpdateAppPrefs(appPrefs.copy(vibrateEnabled = it)) }
                        )
                    }

                    OutlinedButton(onClick = onTestNotification, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ارسال اعلان آزمایشی")
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    Text("اندازه فونت پیام‌ها: ${appPrefs.messageFontSizeSp.roundToInt()} sp", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Slider(
                        value = appPrefs.messageFontSizeSp,
                        onValueChange = { onUpdateAppPrefs(appPrefs.copy(messageFontSizeSp = it)) },
                        valueRange = 11f..20f,
                        steps = 8
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(fontPresets) { (spVal, label) ->
                            FilterChip(
                                selected = appPrefs.messageFontSizeSp.roundToInt() == spVal.toInt(),
                                onClick = { onUpdateAppPrefs(appPrefs.copy(messageFontSizeSp = spVal)) },
                                label = { Text(label) }
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "پیش‌نمایش متن پیامک فارسی با اندازه انتخاب‌شده شما.",
                            fontSize = appPrefs.messageFontSizeSp.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            // API Config Card
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("اتصال به وب‌سرویس ملی پیامک", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    if (demoMode == apiConfig.demoMode && username.trim() == apiConfig.username && password.trim() == apiConfig.password) {
                        Text("آخرین اعتبار: $credit", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    if (!demoMode) {
                        Text("واحد اعتبار طبق تنظیمات پنل است. پس از شارژ، تست اتصال را بزنید.", fontSize = 12.sp)
                        OutlinedButton(onClick = { browser.openUri("https://login.melipayamak.com/") }) {
                            Text("ورود به پنل برای شارژ")
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("حالت شبیه‌ساز (بدون ارسال واقعی)", fontSize = 13.sp)
                        Switch(checked = demoMode, onCheckedChange = { demoMode = it })
                    }

                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("نام کاربری پنل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("رمز عبور یا کلید API") },
                        singleLine = true,
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showPass = !showPass }) {
                                Text(if (showPass) "مخفی" else "نمایش", fontSize = 11.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = line, onValueChange = { line = it }, label = { Text("شماره خط فرستنده") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = bodyId, onValueChange = { bodyId = it }, label = { Text("کد پترن پیش‌فرض (bodyId)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                    Text("بازه بررسی خودکار ارسالی و دریافتی:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(pollOptions) { (sec, label) ->
                            FilterChip(
                                selected = pollSec == sec,
                                onClick = { pollSec = sec },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                onSaveApi(
                                    apiConfig.copy(
                                        username = username.trim(),
                                        password = password.trim(),
                                        senderLine = line.trim(),
                                        defaultBodyId = bodyId.trim(),
                                        pollIntervalSeconds = pollSec,
                                        demoMode = demoMode
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("ذخیره تنظیمات") }
                        OutlinedButton(onClick = {
                            onTestConnection(apiConfig.copy(username = username.trim(), password = password.trim(), demoMode = demoMode))
                        }, modifier = Modifier.weight(1f)) {
                            Text("تست اتصال")
                        }
                    }
                    OutlinedButton(onClick = onSyncNow, modifier = Modifier.fillMaxWidth()) {
                        Text("همگام‌سازی ارسالی و دریافتی")
                    }
                }
            }

            // APK Metadata Card
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("مشخصات پروژه و APK اندروید", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    OutlinedTextField(value = appName, onValueChange = { appName = it }, label = { Text("نام برنامه") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pkgName, onValueChange = { pkgName = it }, label = { Text("Package Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = versionName, onValueChange = { versionName = it }, label = { Text("نسخه (Version Name)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Min SDK: API ${apkConfig.minSdk}  |  Target SDK: API ${apkConfig.targetSdk}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = { onSaveApk(apkConfig.copy(appName = appName.trim(), packageName = pkgName.trim(), versionName = versionName.trim())) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ذخیره مشخصات APK") }
                }
            }

            OutlinedButton(
                onClick = onResetDemo,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE11D48)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("بازنشانی داده‌های نمونه")
            }
        }
    }
}

@Composable
private fun ContactDialog(
    initial: Contact?,
    prefillPhone: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit,
    onDelete: (() -> Unit)?
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: prefillPhone) }
    var group by remember { mutableStateOf(initial?.group ?: "مشتریان") }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    val groups = listOf("مشتریان", "همکاران", "پشتیبانی", "ویژه", "عمومی")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "افزودن مخاطب جدید" else "ویرایش مخاطب") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("نام و نام خانوادگی") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("شماره موبایل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(groups) { g ->
                        FilterChip(selected = group == g, onClick = { group = g }, label = { Text(g) })
                    }
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("یادداشت") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { if (name.isNotBlank() && phone.isNotBlank()) onSave(name, phone, group, note) }) {
                Text("ذخیره")
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFE11D48))) {
                        Text("حذف")
                    }
                }
                TextButton(onClick = onDismiss) { Text("انصراف") }
            }
        }
    )
}

@Composable
private fun NewSmsDialog(
    contacts: List<Contact>,
    onDismiss: () -> Unit,
    onStart: (String, String) -> Unit
) {
    var phone by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ارسال پیامک جدید") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("شماره گیرنده") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(contacts) { c ->
                        AssistChip(onClick = { phone = c.phone }, label = { Text(c.name) })
                    }
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("متن پیامک (اختیاری)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { if (phone.isNotBlank()) onStart(phone, text) }) {
                Text("باز کردن گفتگو")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
