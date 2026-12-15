package com.spectreos.social

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.spectreos.social.data.ChatMessage
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.MomentItem
import com.spectreos.social.data.UserProfile
import com.spectreos.social.ui.*
import com.spectreos.social.ui.theme.*
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AndroidColor.rgb(5, 6, 8)
        window.navigationBarColor = AndroidColor.rgb(5, 6, 8)
        setContent { SpectreSocialTheme { SpectreSocialApp() } }
    }
}

@Composable
fun SpectreSocialApp(vm: SpectreSocialViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showProfile by rememberSaveable { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF181108), Color(0xFF08090C), MatteBlack, Color(0xFF11100C))))
    ) {
        when {
            !state.signedIn -> AuthScreen(state, vm::signIn, vm::signUp, vm::checkUsernameAvailability)
            state.profile?.accountStatus == "dormant" -> DormantAccountScreen(
                state = state,
                onActivate = vm::requestAccountReactivation,
                onRefresh = vm::refreshAll,
                onSignOut = { showProfile = false; vm.signOut() }
            )
            state.activeConversation != null -> {
                val active = state.activeConversation!!
                ChatThreadScreen(
                    conv = active,
                    state = state,
                    onBack = vm::closeConversation,
                    onRefresh = { vm.refreshMessages(active.id) },
                    onExpiry = vm::setDisappearing,
                    onTyping = vm::setTyping,
                    onSend = vm::sendMessage,
                    onSendAttachment = vm::sendAttachment,
                    onEdit = vm::editMessage,
                    onDownload = vm::downloadAttachment,
                    onOpenGhost = vm::openGhostMedia,
                    onDeleteForMe = vm::deleteMessagesForMe,
                    onDeleteForEveryone = vm::deleteMessageForEveryone
                )
            }
            showProfile -> ProfileScreen(
                state = state,
                onBack = { showProfile = false },
                onUpdate = vm::updateProfile,
                onPhoto = vm::uploadProfilePhoto,
                onPresenceChanged = vm::setPresenceVisible,
                onReceiptsChanged = vm::setReadReceiptsVisible,
                onChangeUsername = vm::changeUsername,
                onChangeEmail = vm::updateEmail,
                onChangePassword = vm::updatePassword,
                onUnblock = vm::unblockUser,
                onClearCache = vm::clearLocalMediaCache,
                onCheckUpdates = vm::checkForUpdates,
                onSetDormant = { showProfile = false; vm.setAccountDormant() },
                onRequestDeletion = { reason -> showProfile = false; vm.requestAccountDeletion(reason) },
                onSignOut = { showProfile = false; vm.signOut() }
            )
            else -> {
                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = { SocialTopBar(state) { showProfile = true; vm.loadBlockedUsers() } },
                    bottomBar = {
                        NavigationBar(containerColor = Color(0xE80B0D12), tonalElevation = 0.dp) {
                            val labels = listOf("Chats", "Moments", "People")
                            val icons = listOf(Icons.Default.ChatBubbleOutline, Icons.Default.Timelapse, Icons.Default.People)
                            labels.forEachIndexed { i, label ->
                                NavigationBarItem(
                                    selected = selectedTab == i,
                                    onClick = { selectedTab = i; if (i < 2) vm.refreshAll() },
                                    icon = { Icon(icons[i], label) },
                                    label = { Text(label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MetallicGold, selectedTextColor = SoftGold,
                                        indicatorColor = MetallicGold.copy(alpha = .14f),
                                        unselectedIconColor = TextMuted, unselectedTextColor = TextMuted
                                    )
                                )
                            }
                        }
                    }
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        when (selectedTab) {
                            0 -> ChatsScreen(
                                state = state,
                                onOpen = vm::openConversation,
                                onTogglePin = vm::togglePinConversation,
                                onSetUnread = vm::setConversationUnread,
                                onClear = vm::clearConversation,
                                onDelete = vm::deleteConversation,
                                onBlock = vm::blockUser
                            )
                            1 -> MomentsScreen(
                                state = state,
                                onPost = vm::postMoment,
                                onDelete = vm::deleteMoment,
                                onLike = vm::toggleMomentLike,
                                onSeen = vm::recordMomentView,
                                onDownload = vm::downloadMoment,
                                onEngagement = vm::loadMomentEngagement,
                                onCloseEngagement = vm::closeMomentEngagement,
                                onReply = vm::replyToMoment,
                                onOpenComments = vm::openMomentComments,
                                onCloseComments = vm::closeMomentComments,
                                onAddComment = vm::addMomentComment,
                                onToggleCommentLike = vm::toggleCommentLike,
                                onToggleCommentHidden = vm::toggleCommentHidden,
                                onDeleteComment = vm::deleteMomentComment
                            )
                            else -> ConnectionsScreen(
                                state = state,
                                onSearch = vm::searchUsers,
                                onConnect = vm::requestConnection,
                                onStart = vm::startChatWith,
                                onRespond = vm::respondConnection
                            )
                        }
                    }
                }
            }
        }

        state.activeGhostMedia?.let { ghost ->
            GhostModeViewerDialog(active = ghost, onClose = vm::closeGhostMedia)
        }
        state.updateInfo?.let { info ->
            UpdateDialog(
                info = info,
                progress = state.updateDownloadProgress,
                onDownloadAndInstall = vm::downloadAndInstallUpdate,
                onDismiss = vm::dismissUpdateDialog
            )
        }
    }
}

@Composable
private fun SocialTopBar(state: SocialUiState, onProfile: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xD907080B)).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.drawable.spectre_logo), "Spectre", Modifier.size(34.dp))
            Text("Spectre Social", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Box(Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onProfile)) {
            UserAvatar(state.profile?.avatarUrl.orEmpty(), state.profile?.displayName ?: "Spectre", 38.dp)
        }
    }
}

@Composable
private fun AuthScreen(
    state: SocialUiState,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String, String, String) -> Unit,
    onCheckUsername: (String) -> Unit
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var emailOrUsername by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val validName = Regex("^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$").matches(username) && listOf("..", "._", "_.").none(username::contains)
    val usernameBlocked = creating && (state.checkingUsername || state.usernameAvailability == false)

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 23.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Spacer(Modifier.height(16.dp))
        Image(painterResource(R.drawable.spectre_logo), "Spectre Social", Modifier.size(74.dp))
        Spacer(Modifier.height(12.dp))
        Text("Your people. Your Spectre ID.", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text("A quieter space for the Spectre community.", color = TextMuted, fontSize = 13.sp)
        Spacer(Modifier.height(22.dp))
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeChip("Sign in", !creating) { creating = false }
                    ModeChip("Create account", creating) { creating = true }
                }
                Text(if (creating) "Claim your Spectre ID" else "Welcome back", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
                Text(if (creating) "Choose a unique handle people can find you by." else "Sign in with your username or email.", color = TextMuted, fontSize = 13.sp)
                if (creating) {
                    val userHint = when {
                        username.isBlank() -> "3-24 characters · letters, numbers, dots, underscores"
                        !validName -> "Start and end with a letter or number; use single dots or underscores."
                        state.checkingUsername -> "Checking availability for @$username..."
                        state.usernameAvailability == true -> "@$username is available"
                        state.usernameAvailability == false -> "@$username is already taken — choose another"
                        else -> "3-24 characters · letters, numbers, dots, underscores"
                    }
                    SpectreField(
                        username,
                        { raw ->
                            val clean = raw.trim().removePrefix("@").lowercase(Locale.ROOT)
                                .filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(24)
                            username = clean
                            onCheckUsername(clean)
                        },
                        "Username", leading = "@",
                        supporting = userHint
                    )
                    SpectreField(displayName, { displayName = it.take(48) }, "Display name")
                }
                SpectreField(
                    emailOrUsername,
                    { emailOrUsername = it },
                    if (creating) "Email address" else "Username or email",
                    keyboard = if (creating) KeyboardType.Email else KeyboardType.Text
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text("Password") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Toggle password visibility", tint = TextMuted)
                        }
                    }, colors = fieldColors()
                )
                if (state.statusMessage.isNotBlank()) StatusMessage(state.statusMessage)
                GoldButton(
                    text = if (state.loading) "Working..." else if (creating) "Create Spectre ID" else "Sign in securely",
                    enabled = !state.loading && emailOrUsername.isNotBlank() && password.isNotBlank() && (!creating || (validName && displayName.isNotBlank() && !usernameBlocked)),
                    onClick = { if (creating) onSignUp(emailOrUsername, password, username, displayName) else onSignIn(emailOrUsername, password) }
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, null, tint = MetallicGold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Protected by Spectre Auth", color = TextMuted, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("SPECTRE SOCIAL  ·  LIMITLESS BY DESIGN", color = TextMuted.copy(alpha = .75f), fontSize = 10.sp, letterSpacing = 1.2.sp)
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(50),
        color = if (selected) MetallicGold.copy(alpha = .14f) else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) MetallicGold.copy(alpha = .5f) else Color.White.copy(alpha = .09f))
    ) { Text(label, Modifier.padding(horizontal = 13.dp, vertical = 8.dp), color = if (selected) SoftGold else TextMuted, fontSize = 12.sp) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatsScreen(
    state: SocialUiState,
    onOpen: (ConversationItem) -> Unit,
    onTogglePin: (ConversationItem) -> Unit,
    onSetUnread: (ConversationItem, Boolean) -> Unit,
    onClear: (ConversationItem) -> Unit,
    onDelete: (ConversationItem) -> Unit,
    onBlock: (String) -> Unit
) {
    var menuConvId by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 17.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("Chats", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                    Text("Your private Spectre conversations.", color = TextMuted, fontSize = 13.sp)
                }
                Text("${state.conversations.size} chats", color = TextMuted, fontSize = 12.sp)
            }
        }
        if (state.statusMessage.isNotBlank()) item { StatusMessage(state.statusMessage) }
        if (state.conversations.isEmpty()) item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.ChatBubbleOutline, null, tint = MetallicGold, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(9.dp))
                    Text("No conversations yet", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("Open People and tap + to add connections and start chatting.", color = TextMuted, fontSize = 12.sp)
                }
            }
        } else items(state.conversations, key = { it.id }) { conv ->
            Box {
                GlassPanel(
                    Modifier.fillMaxWidth().combinedClickable(
                        onClick = { onOpen(conv) },
                        onLongClick = { menuConvId = conv.id }
                    )
                ) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        UserAvatar(conv.peerAvatarUrl, conv.title.removePrefix("@"), 46.dp)
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(conv.title, color = if (conv.peerUnavailable) TextMuted else TextPrimary, fontWeight = FontWeight.SemiBold)
                                if (conv.isPinned) Icon(Icons.Default.PushPin, "Pinned", tint = MetallicGold, modifier = Modifier.size(14.dp))
                                if (conv.markedUnread) Box(Modifier.size(8.dp).clip(CircleShape).background(MetallicGold))
                            }
                            Text(
                                conv.lastMessage.ifBlank { if (conv.isPrivateMode) "Private chat · disappearing messages" else "Spectre conversation" },
                                color = TextMuted, fontSize = 12.sp, maxLines = 1
                            )
                        }
                        if (conv.isPrivateMode) Icon(Icons.Default.Lock, null, tint = MetallicGold, modifier = Modifier.size(16.dp))
                        IconButton(onClick = { menuConvId = conv.id }) {
                            Icon(Icons.Default.MoreVert, "Chat options", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                DropdownMenu(expanded = menuConvId == conv.id, onDismissRequest = { menuConvId = null }) {
                    DropdownMenuItem(
                        text = { Text(if (conv.isPinned) "Unpin chat" else "Pin chat (max 3)") },
                        leadingIcon = { Icon(Icons.Default.PushPin, null) },
                        onClick = { onTogglePin(conv); menuConvId = null }
                    )
                    DropdownMenuItem(
                        text = { Text(if (conv.markedUnread) "Mark as read" else "Mark as unread") },
                        leadingIcon = { Icon(Icons.Default.MarkChatUnread, null) },
                        onClick = { onSetUnread(conv, !conv.markedUnread); menuConvId = null }
                    )
                    DropdownMenuItem(
                        text = { Text("Clear chat") },
                        leadingIcon = { Icon(Icons.Default.CleaningServices, null) },
                        onClick = { onClear(conv); menuConvId = null }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete chat") },
                        leadingIcon = { Icon(Icons.Default.Delete, null, tint = DangerRed) },
                        onClick = { onDelete(conv); menuConvId = null }
                    )
                    if (conv.peerId != null && !conv.isGroup) {
                        DropdownMenuItem(
                            text = { Text("Block user", color = DangerRed) },
                            leadingIcon = { Icon(Icons.Default.Block, null, tint = DangerRed) },
                            onClick = { onBlock(conv.peerId); menuConvId = null }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionsScreen(
    state: SocialUiState,
    onSearch: (String) -> Unit,
    onConnect: (UserProfile) -> Unit,
    onStart: (UserProfile, Boolean) -> Unit,
    onRespond: (UserProfile, Boolean) -> Unit
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 17.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            item {
                Column {
                    Text("People", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                    Text("Connection requests and people you have connected with.", color = TextMuted, fontSize = 13.sp)
                }
            }
            if (state.connectionRequests.isNotEmpty()) {
                item { Text("REQUESTS", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold) }
                items(state.connectionRequests, key = { "request-${it.id}" }) { person ->
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            UserAvatar(person.avatarUrl, person.displayName.ifBlank { person.username }, 42.dp)
                            Column(Modifier.weight(1f)) {
                                Text(person.displayName.ifBlank { person.username }, color = TextPrimary, fontWeight = FontWeight.Medium)
                                Text("@${person.username}", color = SoftGold, fontSize = 12.sp)
                            }
                            TextButton(onClick = { onRespond(person, false) }) { Text("Ignore", color = TextMuted, fontSize = 11.sp) }
                            TextButton(onClick = { onRespond(person, true) }) { Text("Accept", color = MetallicGold, fontSize = 11.sp) }
                        }
                    }
                }
            }
            item { Text("YOUR CONNECTIONS · ${state.connections.size}", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold) }
            if (state.connections.isEmpty()) item {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(
                        "Your connections will appear here. Tap the + button below to find and add people by username.",
                        Modifier.padding(16.dp), color = TextMuted, fontSize = 13.sp
                    )
                }
            } else items(state.connections, key = { "connection-${it.id}" }) { person ->
                GlassPanel(Modifier.fillMaxWidth().clickable { onStart(person, false) }) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UserAvatar(person.avatarUrl, person.displayName.ifBlank { person.username }, 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(person.displayName.ifBlank { person.username }, color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text("@${person.username}", color = SoftGold, fontSize = 12.sp)
                        }
                        Icon(Icons.Default.ChatBubbleOutline, "Start chat", tint = MetallicGold)
                    }
                }
            }
            if (state.statusMessage.isNotBlank()) item { StatusMessage(state.statusMessage) }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = MetallicGold,
            contentColor = MatteBlack,
            shape = CircleShape,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
        ) {
            Icon(Icons.Default.PersonAdd, "Add people")
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false; search = ""; onSearch("") },
            containerColor = Color(0xFF121318),
            titleContentColor = TextPrimary,
            title = { Text("Add people", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it; onSearch(it) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = MetallicGold) },
                        placeholder = { Text("Search by username...", color = TextMuted) },
                        colors = fieldColors()
                    )
                    if (search.isNotBlank()) {
                        when {
                            state.loading && state.searchResults.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = MetallicGold, trackColor = ObsidianCard)
                            state.searchResults.isEmpty() -> Text(
                                "No users found for @${search.trim().removePrefix("@")}.",
                                color = TextMuted, fontSize = 12.sp
                            )
                            else -> LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(state.searchResults, key = { it.id }) { person ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                                    ) {
                                        UserAvatar(person.avatarUrl, person.displayName.ifBlank { person.username }, 38.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(person.displayName.ifBlank { person.username }, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                            Text("@${person.username}", color = SoftGold, fontSize = 11.sp)
                                        }
                                        when (person.connectionState) {
                                            "connected" -> IconButton(onClick = { showAddDialog = false; search = ""; onSearch(""); onStart(person, false) }) {
                                                Icon(Icons.Default.ChatBubbleOutline, "Start chat", tint = MetallicGold)
                                            }
                                            "incoming" -> TextButton(onClick = { onRespond(person, true) }) { Text("Accept", color = SoftGold, fontSize = 11.sp) }
                                            "outgoing" -> Text("Requested", color = TextMuted, fontSize = 10.sp)
                                            else -> TextButton(onClick = { onConnect(person) }) { Text("Add", color = MetallicGold, fontSize = 11.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddDialog = false; search = ""; onSearch("") }) {
                    Text("Done", color = MetallicGold)
                }
            }
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ChatThreadScreen(
    conv: ConversationItem,
    state: SocialUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onExpiry: (Int?) -> Unit,
    onTyping: (Boolean) -> Unit,
    onSend: (String, String?, String?) -> Unit,
    onSendAttachment: (String, String, ByteArray, String?, Boolean, String?) -> Unit,
    onEdit: (String, String) -> Unit,
    onDownload: (ChatMessage, Boolean) -> Unit,
    onOpenGhost: (ChatMessage) -> Unit,
    onDeleteForMe: (List<String>) -> Unit,
    onDeleteForEveryone: (ChatMessage) -> Unit
) {
    val context = LocalContext.current
    var draft by rememberSaveable(conv.id) { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
    var editing by remember { mutableStateOf<ChatMessage?>(null) }
    var menuMessage by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var ghostModeNext by rememberSaveable(conv.id) { mutableStateOf(false) }
    var scheduledIso by remember { mutableStateOf<String?>(null) }
    var showSchedulePicker by remember { mutableStateOf(false) }
    var deleteDialogMsg by remember { mutableStateOf<ChatMessage?>(null) }

    // Voice note recording state
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(isRecording) {
        recordSeconds = 0
        while (isRecording) {
            delay(1000)
            recordSeconds++
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
        }
    }

    fun startRecordingVoice() {
        val outFile = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        runCatching {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(96000)
            rec.setAudioSamplingRate(44100)
            rec.setOutputFile(outFile.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            recordingFile = outFile
            isRecording = true
        }.onFailure {
            runCatching { rec.release() }
            isRecording = false
        }
    }

    fun stopRecordingVoice(send: Boolean) {
        val rec = recorder
        val file = recordingFile
        recorder = null
        recordingFile = null
        isRecording = false
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        if (send && file != null && file.exists() && file.length() > 0) {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes != null) {
                onSendAttachment("voice_${System.currentTimeMillis()}.m4a", "audio/mp4", bytes, replyTo?.id, ghostModeNext, scheduledIso)
                ghostModeNext = false
                scheduledIso = null
                replyTo = null
            }
        }
        runCatching { file?.delete() }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecordingVoice()
    }

    val list = rememberLazyListState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else "attachment"
                } ?: "attachment"
            }.getOrDefault("attachment")
            val data = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (data != null) {
                onSendAttachment(name, mime, data, replyTo?.id, ghostModeNext, scheduledIso)
                ghostModeNext = false
                scheduledIso = null
                replyTo = null
            }
        }
    }
    LaunchedEffect(state.messages.size) { if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.lastIndex) }

    fun formatMessagesForExport(msgs: List<ChatMessage>): String {
        return msgs.joinToString("\n") { m ->
            val who = if (m.senderId == state.profile?.id) "You" else conv.title
            val content = when {
                m.deletedForEveryone -> "[Deleted message]"
                m.viewOnce -> "[Ghost Mode media]"
                m.attachment != null -> "[File: ${m.attachment.fileName}]"
                else -> m.body
            }
            "$who: $content"
        }
    }

    fun copyToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Spectre Messages", text))
    }

    fun shareText(text: String, title: String) {
        if (text.isBlank()) return
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }, title))
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        if (selectedIds.isNotEmpty()) {
            // Multi-select action bar
            Row(
                Modifier.fillMaxWidth().background(Color(0xF0151412)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { selectedIds = emptySet() }) { Icon(Icons.Default.Close, "Cancel selection", tint = TextPrimary) }
                Text("${selectedIds.size} selected", color = SoftGold, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    selectedIds = if (selectedIds.size == state.messages.size) emptySet() else state.messages.map { it.id }.toSet()
                }) { Text(if (selectedIds.size == state.messages.size) "None" else "All", color = TextPrimary, fontSize = 12.sp) }
                IconButton(onClick = {
                    val chosen = state.messages.filter { it.id in selectedIds }
                    copyToClipboard(formatMessagesForExport(chosen))
                    selectedIds = emptySet()
                }) { Icon(Icons.Default.ContentCopy, "Copy selected", tint = MetallicGold) }
                IconButton(onClick = {
                    val chosen = state.messages.filter { it.id in selectedIds }
                    shareText(formatMessagesForExport(chosen), "Share Spectre messages")
                    selectedIds = emptySet()
                }) { Icon(Icons.Default.Share, "Share selected", tint = MetallicGold) }
                IconButton(onClick = {
                    onDeleteForMe(selectedIds.toList())
                    selectedIds = emptySet()
                }) { Icon(Icons.Default.Delete, "Delete for me", tint = DangerRed) }
            }
        } else {
            Row(Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = TextPrimary) }
                UserAvatar(conv.peerAvatarUrl, conv.title, 38.dp)
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(conv.title, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (conv.peerUnavailable) "User unavailable"
                        else if (state.peerTyping) "Typing..."
                        else activityLabel(state.peerPresence),
                        color = if (state.peerTyping || state.peerPresence?.isOnline == true) Color(0xFF8EE3A1) else TextMuted,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = {
                    shareText(formatMessagesForExport(state.messages), "Share chat with ${conv.title}")
                }) { Icon(Icons.Default.Share, "Share chat", tint = TextMuted) }
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Sync", tint = MetallicGold) }
                TextButton(onClick = { onExpiry(when (state.disappearingSeconds) { null -> 300; 300 -> 3600; 3600 -> 86400; else -> null }) }) {
                    Text(
                        when (state.disappearingSeconds) {
                            300 -> "5m"
                            3600 -> "1h"
                            86400 -> "24h"
                            else -> "Timer"
                        },
                        color = SoftGold, fontSize = 12.sp
                    )
                }
            }
        }

        if (state.statusMessage.isNotBlank()) StatusMessage(state.statusMessage, Modifier.padding(horizontal = 12.dp, vertical = 5.dp))

        LazyColumn(
            state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.messages.isEmpty()) item {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("A new conversation", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text("Send a message, voice note, or Ghost Mode photo to get started.", color = TextMuted, fontSize = 12.sp)
                    }
                }
            }
            items(state.messages, key = { it.id }) { msg ->
                val mine = msg.senderId == state.profile?.id
                val isSelected = msg.id in selectedIds
                val quoted = state.messages.firstOrNull { it.id == msg.replyToId }
                val canEdit = mine && !msg.deletedForEveryone && msg.attachment == null && runCatching {
                    Instant.parse(msg.createdAt).plusSeconds(30 * 60).isAfter(Instant.now())
                }.getOrDefault(false)
                val canDeleteForEveryone = mine && !msg.deletedForEveryone && runCatching {
                    Instant.parse(msg.createdAt).plusSeconds(7L * 24 * 3600).isAfter(Instant.now())
                }.getOrDefault(false)
                val isScheduledPending = msg.scheduledFor != null && runCatching {
                    Instant.parse(msg.scheduledFor).isAfter(Instant.now())
                }.getOrDefault(false)

                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) MetallicGold.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp)),
                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                ) {
                    Box {
                        Surface(
                            color = if (mine) MetallicGold.copy(alpha = .17f) else Color(0xB21B1E24),
                            shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 5.dp else 18.dp, if (mine) 18.dp else 5.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MetallicGold else if (mine) MetallicGold.copy(alpha = .34f) else Color.White.copy(alpha = .08f)
                            ),
                            modifier = Modifier.widthIn(max = 320.dp).combinedClickable(
                                onClick = {
                                    if (selectedIds.isNotEmpty()) {
                                        selectedIds = if (isSelected) selectedIds - msg.id else selectedIds + msg.id
                                    } else {
                                        menuMessage = msg.id
                                    }
                                },
                                onLongClick = {
                                    selectedIds = selectedIds + msg.id
                                }
                            )
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                if (quoted != null) {
                                    Surface(color = Color.Black.copy(alpha = .18f), shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            "Replying to ${if (quoted.senderId == state.profile?.id) "You" else conv.title}: ${quoted.attachment?.fileName ?: quoted.body}",
                                            Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = SoftGold, fontSize = 11.sp, maxLines = 1
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }

                                if (msg.deletedForEveryone) {
                                    Text("This message was deleted", color = TextMuted, fontSize = 13.sp, fontStyle = FontStyle.Italic)
                                } else {
                                    val attachment = msg.attachment
                                    if (attachment != null && msg.viewOnce) {
                                        // Ghost Mode media bubble
                                        val consumed = state.profile?.id in msg.ghostConsumedBy || !attachment.remoteAvailable
                                        val isAudio = attachment.mimeType.startsWith("audio/")
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Default.VisibilityOff, null, tint = if (consumed) TextMuted else MetallicGold, modifier = Modifier.size(18.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    if (isAudio) "Ghost Mode voice note" else "Ghost Mode photo",
                                                    color = if (consumed) TextMuted else SoftGold,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp
                                                )
                                                Text(
                                                    when {
                                                        consumed -> "Opened and permanently destroyed"
                                                        mine -> "Sent in Ghost Mode"
                                                        else -> "Tap Open to view once"
                                                    },
                                                    color = TextMuted,
                                                    fontSize = 11.sp
                                                )
                                            }
                                            if (!mine && !consumed) {
                                                TextButton(
                                                    onClick = { onOpenGhost(msg) },
                                                    enabled = state.downloadingMessageId != msg.id
                                                ) {
                                                    Text(if (state.downloadingMessageId == msg.id) "Opening..." else "Open", color = MetallicGold, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    } else if (attachment != null) {
                                        val localFile = msg.localFilePath?.let { File(it) }?.takeIf { it.exists() }
                                        val imageModel: Any? = when {
                                            localFile != null && attachment.mimeType.startsWith("image/") -> Uri.fromFile(localFile)
                                            attachment.mimeType.startsWith("image/") && attachment.signedUrl.isNotBlank() -> attachment.signedUrl
                                            else -> null
                                        }
                                        if (imageModel != null) {
                                            AsyncImage(
                                                imageModel, "Image attachment",
                                                Modifier.fillMaxWidth().heightIn(max = 250.dp).clip(RoundedCornerShape(12.dp)),
                                                contentScale = ContentScale.Crop
                                            )
                                            Spacer(Modifier.height(6.dp))
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Icon(Icons.Default.AttachFile, null, tint = MetallicGold, modifier = Modifier.size(17.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(attachment.fileName, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                                Text("${attachment.mimeType} · ${(attachment.sizeBytes / 1024).coerceAtLeast(1)} KB", color = TextMuted, fontSize = 10.sp)
                                            }
                                        }
                                        val audioSource = when {
                                            localFile != null && attachment.mimeType.startsWith("audio/") -> localFile.absolutePath
                                            attachment.mimeType.startsWith("audio/") && attachment.signedUrl.isNotBlank() -> attachment.signedUrl
                                            else -> null
                                        }
                                        if (audioSource != null) {
                                            AudioAttachmentPlayer(audioSource)
                                        }
                                        when {
                                            !mine && attachment.remoteAvailable -> {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    TextButton(
                                                        onClick = { onDownload(msg, false) },
                                                        enabled = state.downloadingMessageId != msg.id
                                                    ) {
                                                        Icon(Icons.Default.Download, null, tint = MetallicGold, modifier = Modifier.size(15.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(if (state.downloadingMessageId == msg.id) "Downloading..." else "Download", color = SoftGold, fontSize = 11.sp)
                                                    }
                                                    TextButton(
                                                        onClick = { onDownload(msg, true) },
                                                        enabled = state.downloadingMessageId != msg.id
                                                    ) {
                                                        Text("Save to phone", color = TextMuted, fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                            localFile != null -> {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text("Stored on this phone", color = TextMuted, fontSize = 10.sp)
                                                    TextButton(onClick = { onDownload(msg, true) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                                        Text("Save to Downloads", color = SoftGold, fontSize = 10.sp)
                                                    }
                                                }
                                            }
                                            !attachment.remoteAvailable -> {
                                                Text(
                                                    "Media unavailable on this device · Ask user to resend",
                                                    color = SoftGold,
                                                    fontSize = 11.sp,
                                                    fontStyle = FontStyle.Italic
                                                )
                                            }
                                        }
                                    } else {
                                        Text(msg.body, color = TextPrimary, fontSize = 14.sp)
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    if (isScheduledPending && msg.scheduledFor != null) {
                                        val pretty = runCatching {
                                            LocalDateTime.ofInstant(Instant.parse(msg.scheduledFor), ZoneId.systemDefault())
                                                .format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
                                        }.getOrDefault("Scheduled")
                                        Text("Scheduled · $pretty", color = MetallicGold, fontSize = 9.sp)
                                    }
                                    if (msg.editedAt != null && !msg.deletedForEveryone) Text("Edited", color = TextMuted, fontSize = 9.sp)
                                    if (msg.expiresAt != null) Text("Disappearing", color = SoftGold, fontSize = 9.sp)
                                    val latestMine = state.messages.lastOrNull { it.senderId == state.profile?.id }
                                    val readAt = state.peerLastReadAt
                                    if (mine && latestMine?.id == msg.id && readAt != null && runCatching {
                                            Instant.parse(msg.createdAt).isBefore(Instant.parse(readAt)) || msg.createdAt == readAt
                                        }.getOrDefault(false)
                                    ) {
                                        Text("Seen", color = SoftGold, fontSize = 9.sp)
                                    }
                                }
                            }
                        }
                        DropdownMenu(expanded = menuMessage == msg.id, onDismissRequest = { menuMessage = null }) {
                            if (!msg.deletedForEveryone) {
                                DropdownMenuItem(
                                    text = { Text("Reply") }, leadingIcon = { Icon(Icons.Default.Reply, null) },
                                    onClick = { replyTo = msg; editing = null; menuMessage = null }
                                )
                                DropdownMenuItem(
                                    text = { Text("Copy") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                    onClick = { copyToClipboard(msg.body); menuMessage = null }
                                )
                                DropdownMenuItem(
                                    text = { Text("Select messages") }, leadingIcon = { Icon(Icons.Default.CheckBox, null) },
                                    onClick = { selectedIds = selectedIds + msg.id; menuMessage = null }
                                )
                            }
                            if (canEdit) DropdownMenuItem(
                                text = { Text("Edit message") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                onClick = { editing = msg; replyTo = null; draft = msg.body; menuMessage = null }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete", color = DangerRed) }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = DangerRed) },
                                onClick = { deleteDialogMsg = msg; menuMessage = null }
                            )
                        }
                    }
                }
            }
        }

        // Active composer badges (Ghost Mode / Scheduled)
        if (ghostModeNext || scheduledIso != null) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF141310)).padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (ghostModeNext) {
                    Text("Ghost Mode ON for next photo/voice", color = MetallicGold, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
                if (scheduledIso != null) {
                    val pretty = runCatching {
                        LocalDateTime.ofInstant(Instant.parse(scheduledIso), ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
                    }.getOrDefault("Scheduled")
                    Text("Scheduled: $pretty", color = SoftGold, fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scheduledIso = null }, contentPadding = PaddingValues(0.dp)) {
                        Text("Clear", color = TextMuted, fontSize = 11.sp)
                    }
                }
            }
        }

        if (isRecording) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xF018110B)).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Mic, null, tint = DangerRed)
                Text(
                    if (ghostModeNext) "Recording Ghost voice note · ${recordSeconds}s" else "Recording voice note · ${recordSeconds}s",
                    color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { stopRecordingVoice(send = false) }) { Text("Cancel", color = TextMuted) }
                Button(
                    onClick = { stopRecordingVoice(send = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
                ) { Text("Send", fontWeight = FontWeight.SemiBold) }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                IconButton(onClick = { picker.launch("*/*") }, enabled = !state.sendingMessage, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.AttachFile, "Attach file", tint = MetallicGold, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { ghostModeNext = !ghostModeNext }, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.VisibilityOff, "Toggle Ghost Mode", tint = if (ghostModeNext) MetallicGold else TextMuted, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { showSchedulePicker = true }, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.Schedule, "Schedule message", tint = if (scheduledIso != null) MetallicGold else TextMuted, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    val target = editing ?: replyTo
                    if (target != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (editing != null) "Editing message" else "Replying to ${if (target.senderId == state.profile?.id) "yourself" else conv.title}",
                                Modifier.weight(1f), color = SoftGold, fontSize = 10.sp
                            )
                            IconButton(onClick = { editing = null; replyTo = null; draft = "" }, modifier = Modifier.size(22.dp)) {
                                Icon(Icons.Default.Close, "Cancel", tint = TextMuted, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it.take(4000); onTyping(it.isNotBlank()) }, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Write a message...", color = TextMuted, fontSize = 13.sp) }, colors = fieldColors(), maxLines = 4
                    )
                }
                if (draft.isBlank() && editing == null) {
                    IconButton(
                        enabled = !state.sendingMessage,
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                startRecordingVoice()
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.size(44.dp).background(MetallicGold.copy(alpha = .16f), CircleShape)
                    ) { Icon(Icons.Default.Mic, "Record voice note", tint = MetallicGold) }
                } else {
                    IconButton(
                        enabled = (draft.isNotBlank() || editing != null) && !state.sendingMessage,
                        onClick = {
                            val edit = editing
                            onTyping(false)
                            if (edit != null) onEdit(edit.id, draft) else onSend(draft, replyTo?.id, scheduledIso)
                            draft = ""; editing = null; replyTo = null; scheduledIso = null
                        },
                        modifier = Modifier.size(44.dp).shadow(6.dp, CircleShape).background(MetallicGold.copy(alpha = .18f), CircleShape)
                    ) { Icon(Icons.Default.Send, "Send", tint = MetallicGold) }
                }
            }
        }
    }

    if (showSchedulePicker) {
        SchedulePickerDialog(
            title = "Schedule message",
            onDismiss = { showSchedulePicker = false },
            onConfirm = { iso -> scheduledIso = iso; showSchedulePicker = false }
        )
    }

    deleteDialogMsg?.let { target ->
        val mine = target.senderId == state.profile?.id
        val within7Days = runCatching { Instant.parse(target.createdAt).plusSeconds(7L * 24 * 3600).isAfter(Instant.now()) }.getOrDefault(false)
        AlertDialog(
            onDismissRequest = { deleteDialogMsg = null },
            containerColor = Color(0xFF121318),
            title = { Text("Delete message?", color = TextPrimary) },
            text = {
                Text(
                    if (mine && within7Days && !target.deletedForEveryone) {
                        "Delete for yourself only, or delete for everyone in this chat (available within 7 days of sending)."
                    } else {
                        "This message will be removed from your view of the chat."
                    },
                    color = TextMuted, fontSize = 13.sp
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onDeleteForMe(listOf(target.id)); deleteDialogMsg = null }) {
                        Text("Delete for me", color = SoftGold)
                    }
                    if (mine && within7Days && !target.deletedForEveryone) {
                        TextButton(onClick = { onDeleteForEveryone(target); deleteDialogMsg = null }) {
                            Text("Delete for everyone", color = DangerRed)
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { deleteDialogMsg = null }) { Text("Cancel", color = TextMuted) } }
        )
    }
}

@Composable
private fun AudioAttachmentPlayer(source: String) {
    val player = remember(source) { MediaPlayer() }
    var ready by remember(source) { mutableStateOf(false) }
    var playing by remember(source) { mutableStateOf(false) }
    var failed by remember(source) { mutableStateOf(false) }
    DisposableEffect(player, source) {
        player.setOnPreparedListener { ready = true }
        player.setOnCompletionListener { playing = false; runCatching { it.seekTo(0) } }
        player.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
        runCatching { player.setDataSource(source); player.prepareAsync() }.onFailure { failed = true }
        onDispose { runCatching { player.release() } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        IconButton(
            onClick = { runCatching { if (playing) player.pause() else player.start(); playing = !playing }.onFailure { failed = true } },
            enabled = ready && !failed,
            modifier = Modifier.size(36.dp).background(MetallicGold.copy(alpha = .15f), CircleShape)
        ) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause audio" else "Play audio", tint = MetallicGold) }
        Text(when { failed -> "Audio playback unavailable"; ready -> if (playing) "Playing voice/audio" else "Play voice/audio"; else -> "Loading audio..." }, color = TextMuted, fontSize = 11.sp)
    }
}

private fun activityLabel(info: com.spectreos.social.data.PresenceInfo?): String {
    if (info == null) return "Activity status unavailable"
    if (info.isHidden) return "Activity hidden"
    if (info.isOnline) return "Online now"
    val seen = info.lastSeenAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return "Offline"
    val minutes = ((Instant.now().epochSecond - seen.epochSecond).coerceAtLeast(0) / 60)
    return when {
        minutes < 1 -> "Last seen just now"
        minutes < 60 -> "Last seen ${minutes}m ago"
        minutes < 1440 -> "Last seen ${minutes / 60}h ago"
        else -> "Last seen ${minutes / 1440}d ago"
    }
}

@Composable
private fun MomentsScreen(
    state: SocialUiState,
    onPost: (String, String, ByteArray?, String?, Boolean, Boolean, Boolean, Boolean, String, String?) -> Unit,
    onDelete: (String) -> Unit,
    onLike: (MomentItem) -> Unit,
    onSeen: (MomentItem) -> Unit,
    onDownload: (MomentItem) -> Unit,
    onEngagement: (MomentItem) -> Unit,
    onCloseEngagement: () -> Unit,
    onReply: (MomentItem, String) -> Unit,
    onOpenComments: (MomentItem) -> Unit,
    onCloseComments: () -> Unit,
    onAddComment: (String, String) -> Unit,
    onToggleCommentLike: (com.spectreos.social.data.MomentCommentItem) -> Unit,
    onToggleCommentHidden: (com.spectreos.social.data.MomentCommentItem) -> Unit,
    onDeleteComment: (com.spectreos.social.data.MomentCommentItem) -> Unit
) {
    val context = LocalContext.current
    var caption by rememberSaveable { mutableStateOf("") }
    var visibility by rememberSaveable { mutableStateOf("friends") }
    var allowDownload by rememberSaveable { mutableStateOf(false) }
    var allowReshare by rememberSaveable { mutableStateOf(false) }
    var allowReplies by rememberSaveable { mutableStateOf(true) }
    var allowComments by rememberSaveable { mutableStateOf(true) }
    var commentsVisibility by rememberSaveable { mutableStateOf("public") }
    var scheduledIso by remember { mutableStateOf<String?>(null) }
    var showSchedulePicker by remember { mutableStateOf(false) }
    var selectedPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    var photoError by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    var replyTarget by remember { mutableStateOf<MomentItem?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> selectedPhoto = uri?.toString(); photoError = "" }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(17.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        item {
            Column {
                Text("Moments", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text("Share or schedule a photo or thought. Moments expire after 24 hours.", color = TextMuted, fontSize = 13.sp)
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Share a moment", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(caption, { caption = it.take(500) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Add a caption...", color = TextMuted) }, colors = fieldColors(), minLines = 2, maxLines = 4)
                    selectedPhoto?.let { photo ->
                        Box {
                            AsyncImage(Uri.parse(photo), "Moment image preview", Modifier.fillMaxWidth().heightIn(max = 230.dp).clip(RoundedCornerShape(15.dp)), contentScale = ContentScale.Crop)
                            IconButton(onClick = { selectedPhoto = null }, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).background(Color.Black.copy(alpha = .65f), CircleShape)) {
                                Icon(Icons.Default.Close, "Remove image", tint = TextPrimary)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("friends" to "Connections", "private" to "Only me").forEach { (value, label) ->
                            FilterChip(
                                selected = visibility == value, onClick = { visibility = value }, label = { Text(label, fontSize = 10.sp) },
                                leadingIcon = if (visibility == value) ({ Icon(Icons.Default.Check, null, Modifier.size(14.dp)) }) else null,
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = .15f), selectedLabelColor = SoftGold)
                            )
                        }
                        FilterChip(
                            selected = scheduledIso != null,
                            onClick = { if (scheduledIso != null) scheduledIso = null else showSchedulePicker = true },
                            label = { Text(if (scheduledIso != null) "Scheduled" else "Schedule", fontSize = 10.sp) },
                            leadingIcon = { Icon(Icons.Default.Schedule, null, Modifier.size(14.dp)) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = .15f), selectedLabelColor = SoftGold)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowReplies, onCheckedChange = { allowReplies = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                        Text("Inbox replies", color = TextMuted, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Checkbox(checked = allowComments, onCheckedChange = { allowComments = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                        Text("Comments", color = TextMuted, fontSize = 11.sp)
                    }
                    if (allowComments) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Comment visibility:", color = TextMuted, fontSize = 11.sp)
                            ModeChip("Public", commentsVisibility == "public") { commentsVisibility = "public" }
                            ModeChip("Only me", commentsVisibility == "private") { commentsVisibility = "private" }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowDownload, onCheckedChange = { allowDownload = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                        Text("Downloads", color = TextMuted, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Checkbox(checked = allowReshare, onCheckedChange = { allowReshare = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                        Text("Reshare", color = TextMuted, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Default.PhotoCamera, null, tint = MetallicGold, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp))
                            Text(if (selectedPhoto == null) "Add photo" else "Change photo", color = TextPrimary)
                        }
                        GoldButton(if (scheduledIso != null) "Schedule" else "Share", enabled = !state.loading && (caption.isNotBlank() || selectedPhoto != null), compact = true) {
                            val uri = selectedPhoto?.let { Uri.parse(it) }
                            val mime = uri?.let { context.contentResolver.getType(it) }
                            val bytes = try { uri?.let { context.contentResolver.openInputStream(it)?.use { stream -> stream.readBytes() } } } catch (_: Exception) { null }
                            if (uri != null && bytes == null) photoError = "Could not read that image. Choose it again."
                            else {
                                onPost(caption, visibility, bytes, mime, allowDownload, allowReshare, allowReplies, allowComments, commentsVisibility, scheduledIso)
                                caption = ""; selectedPhoto = null; scheduledIso = null
                            }
                        }
                    }
                    if (photoError.isNotBlank()) Text(photoError, color = DangerRed, fontSize = 12.sp)
                    if (state.statusMessage.isNotBlank()) StatusMessage(state.statusMessage)
                }
            }
        }
        item { Text("Recent moments", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        if (state.moments.isEmpty()) item {
            GlassPanel(Modifier.fillMaxWidth()) { Text("No Moments yet. Share the first one with your circle.", Modifier.padding(17.dp), color = TextMuted, fontSize = 13.sp) }
        } else items(state.moments, key = { it.id }) { moment ->
            LaunchedEffect(moment.id, moment.viewedByMe) {
                if (moment.userId != state.profile?.id && !moment.viewedByMe) onSeen(moment)
            }
            val isFuture = moment.scheduledFor != null && runCatching { Instant.parse(moment.scheduledFor).isAfter(Instant.now()) }.getOrDefault(false)
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        UserAvatar(moment.authorAvatarUrl, moment.authorDisplayName.ifBlank { moment.authorUsername }, 38.dp)
                        Column(Modifier.weight(1f)) {
                            Text(moment.authorDisplayName.ifBlank { moment.authorUsername }, color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text(
                                if (isFuture) "@${moment.authorUsername} · Scheduled" else "@${moment.authorUsername} · ${moment.visibility}",
                                color = if (isFuture) MetallicGold else TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        if (moment.userId == state.profile?.id) {
                            TextButton(onClick = { deleteCandidate = moment.id }) { Text("Delete", color = DangerRed, fontSize = 11.sp) }
                        }
                    }
                    if (moment.mediaType == "image" && moment.mediaUrl.isNotBlank()) {
                        AsyncImage(moment.mediaUrl, "Moment photo", Modifier.fillMaxWidth().heightIn(max = 290.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                    }
                    if (moment.contentText.isNotBlank()) Text(moment.contentText, color = TextPrimary, fontSize = 14.sp)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onLike(moment) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Icon(if (moment.likedByMe) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (moment.likedByMe) DangerRed else MetallicGold, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp)); Text("${moment.likeCount}", color = TextMuted, fontSize = 11.sp)
                        }
                        if (moment.allowComments) {
                            TextButton(onClick = { onOpenComments(moment) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Icon(Icons.Default.ModeComment, null, tint = SoftGold, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp)); Text("${moment.commentCount}", color = TextMuted, fontSize = 11.sp)
                            }
                        }
                        if (moment.allowReplies && moment.userId != state.profile?.id) {
                            TextButton(onClick = { replyTarget = moment }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Icon(Icons.Default.Reply, null, tint = MetallicGold, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp)); Text("Reply", color = SoftGold, fontSize = 11.sp)
                            }
                        }
                        TextButton(onClick = { if (moment.userId == state.profile?.id) onEngagement(moment) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("${moment.viewCount} views", color = TextMuted, fontSize = 10.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        if (moment.allowDownload && moment.mediaType == "image") {
                            IconButton(onClick = { onDownload(moment) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Download, "Save", tint = MetallicGold, modifier = Modifier.size(17.dp))
                            }
                        }
                        if (moment.allowReshare) {
                            IconButton(onClick = { shareMoment(context, moment.contentText, moment.mediaUrl) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Share, "Share", tint = MetallicGold, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSchedulePicker) {
        SchedulePickerDialog(
            title = "Schedule Moment",
            onDismiss = { showSchedulePicker = false },
            onConfirm = { iso -> scheduledIso = iso; showSchedulePicker = false }
        )
    }

    replyTarget?.let { target ->
        MomentReplyDialog(
            moment = target,
            onDismiss = { replyTarget = null },
            onSendReply = { text -> onReply(target, text); replyTarget = null }
        )
    }

    state.momentCommentsTarget?.let { target ->
        MomentCommentsDialog(
            moment = target,
            currentUserId = state.profile?.id,
            comments = state.momentComments,
            loading = state.loadingMomentComments,
            onDismiss = onCloseComments,
            onAddComment = { body -> onAddComment(target.id, body) },
            onToggleLike = onToggleCommentLike,
            onToggleHidden = onToggleCommentHidden,
            onDeleteComment = onDeleteComment
        )
    }

    if (deleteCandidate != null) AlertDialog(
        onDismissRequest = { deleteCandidate = null },
        title = { Text("Delete this Moment?") },
        text = { Text("It will be removed from Spectre Social and cloud storage permanently.") },
        confirmButton = { TextButton(onClick = { deleteCandidate?.let(onDelete); deleteCandidate = null }) { Text("Delete", color = DangerRed) } },
        dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") } }
    )

    val engagementMoment = state.moments.firstOrNull { it.id == state.momentEngagementId }
    if (engagementMoment != null) AlertDialog(
        onDismissRequest = onCloseEngagement,
        title = { Text("Moment activity · ${engagementMoment.viewCount} views") },
        text = {
            when {
                state.loadingMomentEngagement -> CircularProgressIndicator(color = MetallicGold)
                state.momentEngagement.isEmpty() -> Text("No visible views or likes yet.", color = TextMuted)
                else -> LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(state.momentEngagement, key = { it.userId }) { person ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            UserAvatar(person.avatarUrl, person.displayName.ifBlank { person.username }, 38.dp)
                            Column(Modifier.weight(1f)) {
                                Text(person.displayName.ifBlank { person.username }, color = TextPrimary, fontWeight = FontWeight.Medium)
                                Text("@${person.username}", color = TextMuted, fontSize = 11.sp)
                            }
                            Text(listOfNotNull(if (person.viewed) "Viewed" else null, if (person.liked) "Liked" else if (person.viewed) "No like" else null).joinToString(" · "), color = if (person.liked) MetallicGold else TextMuted, fontSize = 10.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCloseEngagement) { Text("Done", color = MetallicGold) } }
    )
}

private fun shareMoment(context: Context, caption: String, mediaUrl: String) {
    val text = listOf(caption.trim(), mediaUrl).filter { it.isNotBlank() }.joinToString("\n\n")
    if (text.isBlank()) return
    runCatching {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }, "Share Moment"))
    }
}

@Composable
private fun ProfileScreen(
    state: SocialUiState,
    onBack: () -> Unit,
    onUpdate: (String, String, String) -> Unit,
    onPhoto: (ByteArray, String) -> Unit,
    onPresenceChanged: (Boolean) -> Unit,
    onReceiptsChanged: (Boolean) -> Unit,
    onChangeUsername: (String) -> Unit,
    onChangeEmail: (String) -> Unit,
    onChangePassword: (String) -> Unit,
    onUnblock: (String) -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdates: () -> Unit,
    onSetDormant: () -> Unit,
    onRequestDeletion: (String) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var name by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.displayName.orEmpty()) }
    var about by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.about.orEmpty()) }
    var phone by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.phoneNumber.orEmpty()) }
    var photoError by remember { mutableStateOf("") }

    var showUsernameDialog by remember { mutableStateOf(false) }
    var showEmailDialog by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showDormantDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val bytes = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }
            if (bytes == null) photoError = "Could not read that image. Choose it again." else { photoError = ""; onPhoto(bytes, mime) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = TextPrimary) }
            Spacer(Modifier.width(4.dp))
            Text("Profile & Settings", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Your identity, privacy, storage, and updates across Spectre.", color = TextMuted, fontSize = 13.sp)

        GlassPanel(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    UserAvatar(state.profile?.avatarUrl.orEmpty(), state.profile?.displayName ?: "Spectre", 68.dp)
                    IconButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.align(Alignment.BottomEnd).size(27.dp).background(MetallicGold, CircleShape)
                    ) { Icon(Icons.Default.PhotoCamera, "Change profile picture", tint = MatteBlack, modifier = Modifier.size(14.dp)) }
                }
                Column(Modifier.weight(1f)) {
                    Text(state.profile?.displayName ?: "Spectre User", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("@${state.profile?.username ?: "loading"}", color = MetallicGold, fontSize = 13.sp)
                    Text("${state.connections.size} connections · v${BuildConfig.VERSION_NAME}", color = TextMuted, fontSize = 11.sp)
                }
                TextButton(onClick = { showUsernameDialog = true }) { Text("Edit @", color = SoftGold, fontSize = 12.sp) }
            }
        }

        if (photoError.isNotBlank()) Text(photoError, color = DangerRed, fontSize = 12.sp)
        if (state.statusMessage.isNotBlank()) StatusMessage(state.statusMessage)

        SpectreField(name, { name = it.take(48) }, "Display name")
        SpectreField(about, { about = it.take(160) }, "About you", singleLine = false)
        SpectreField(phone, { phone = it.take(24) }, "Phone number (optional)", keyboard = KeyboardType.Phone)
        GoldButton("Save profile", enabled = !state.loading) { onUpdate(name, about, phone) }

        Text("PRIVACY", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 15.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Read & Moment view receipts", color = TextPrimary, fontWeight = FontWeight.Medium)
                        Text("When off, your chat seen markers and Moment views are hidden.", color = TextMuted, fontSize = 11.sp)
                    }
                    Switch(checked = state.readReceiptsVisible, onCheckedChange = onReceiptsChanged)
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Activity status", color = TextPrimary, fontWeight = FontWeight.Medium)
                        Text("Let connections see when you are online and your last seen time.", color = TextMuted, fontSize = 11.sp)
                    }
                    Switch(checked = state.presenceVisible, onCheckedChange = onPresenceChanged, enabled = !state.loading)
                }
            }
        }

        if (state.blockedUsers.isNotEmpty()) {
            Text("BLOCKED USERS", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.blockedUsers.forEach { u ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("@${u.username}", color = TextPrimary, modifier = Modifier.weight(1f), fontSize = 13.sp)
                            TextButton(onClick = { onUnblock(u.id) }) { Text("Unblock", color = SoftGold, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }

        Text("SECURITY, STORAGE & UPDATES", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showEmailDialog = true }, modifier = Modifier.weight(1f)) { Text("Change email", color = TextPrimary, fontSize = 12.sp) }
                    OutlinedButton(onClick = { showPasswordDialog = true }, modifier = Modifier.weight(1f)) { Text("Password", color = TextPrimary, fontSize = 12.sp) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onClearCache, modifier = Modifier.weight(1f)) { Text("Clear media cache", color = TextPrimary, fontSize = 12.sp) }
                    OutlinedButton(onClick = onCheckUpdates, enabled = !state.checkingUpdate, modifier = Modifier.weight(1f)) {
                        Text(if (state.checkingUpdate) "Checking..." else "Check updates", color = SoftGold, fontSize = 12.sp)
                    }
                }
            }
        }

        Text("ACCOUNT LIFECYCLE", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showDormantDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.35f))
                ) { Text("Set Account Dormant", color = SoftGold) }
                OutlinedButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.45f))
                ) { Text("Request Account Deletion", color = DangerRed) }
            }
        }

        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, Color.White.copy(alpha = .13f))) {
            Text("Sign out", color = TextMuted)
        }
        Spacer(Modifier.height(16.dp))
        }
    }

    if (showUsernameDialog) {
        var nextUser by remember { mutableStateOf(state.profile?.username.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showUsernameDialog = false },
            title = { Text("Change username") },
            text = {
                SpectreField(
                    nextUser,
                    { raw -> nextUser = raw.trim().removePrefix("@").lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(24) },
                    "New username", leading = "@"
                )
            },
            confirmButton = { TextButton(onClick = { onChangeUsername(nextUser); showUsernameDialog = false }) { Text("Save", color = MetallicGold) } },
            dismissButton = { TextButton(onClick = { showUsernameDialog = false }) { Text("Cancel") } }
        )
    }

    if (showEmailDialog) {
        var nextEmail by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showEmailDialog = false },
            title = { Text("Change account email") },
            text = { SpectreField(nextEmail, { nextEmail = it }, "New email address", keyboard = KeyboardType.Email) },
            confirmButton = { TextButton(onClick = { onChangeEmail(nextEmail); showEmailDialog = false }) { Text("Update", color = MetallicGold) } },
            dismissButton = { TextButton(onClick = { showEmailDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPasswordDialog) {
        var nextPass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPasswordDialog = false },
            title = { Text("Change password") },
            text = { SpectreField(nextPass, { nextPass = it }, "New password (min 8 chars)", keyboard = KeyboardType.Password) },
            confirmButton = { TextButton(onClick = { onChangePassword(nextPass); showPasswordDialog = false }) { Text("Update", color = MetallicGold) } },
            dismissButton = { TextButton(onClick = { showPasswordDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDormantDialog) {
        AlertDialog(
            onDismissRequest = { showDormantDialog = false },
            title = { Text("Set account dormant?") },
            text = {
                Text("Your account will immediately become unavailable and hidden from other Spectre Social users. When you sign back in and tap Activate Account, it will reactivate within 1 hour.")
            },
            confirmButton = { TextButton(onClick = { onSetDormant(); showDormantDialog = false }) { Text("Go Dormant", color = MetallicGold) } },
            dismissButton = { TextButton(onClick = { showDormantDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteDialog) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Request account deletion?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your account will be hidden immediately and queued for permanent removal by a Spectre administrator.")
                    SpectreField(reason, { reason = it.take(200) }, "Optional reason", singleLine = false)
                }
            },
            confirmButton = { TextButton(onClick = { onRequestDeletion(reason); showDeleteDialog = false }) { Text("Request Deletion", color = DangerRed) } },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun UserAvatar(url: String, label: String, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(MetallicGold.copy(alpha = .32f), ObsidianCard))), contentAlignment = Alignment.Center) {
        if (url.isNotBlank()) AsyncImage(url, "$label profile photo", Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Text(label.trim().take(1).uppercase().ifBlank { "S" }, color = SoftGold, fontWeight = FontWeight.Bold, fontSize = (size.value * .38f).sp)
    }
}

@Composable
private fun GlassPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        modifier = modifier, shape = shape, color = Color.Transparent,
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .2f), MetallicGold.copy(alpha = .24f), Color.White.copy(alpha = .05f))))
    ) {
        Column(
            Modifier.background(Brush.linearGradient(listOf(Color(0xD51C1B19), Color(0xB20E1015), Color(0xD40C0D11))), shape),
            content = content
        )
    }
}

@Composable
private fun SpectreField(
    value: String, onValueChange: (String) -> Unit, label: String,
    leading: String? = null, supporting: String? = null,
    keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true
) {
    OutlinedTextField(
        value, onValueChange, modifier = Modifier.fillMaxWidth(), label = { Text(label) },
        leadingIcon = if (leading == null) null else ({ Text(leading, color = MetallicGold, fontWeight = FontWeight.Bold) }),
        singleLine = singleLine, minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        supportingText = if (supporting == null) null else ({ Text(supporting, color = TextMuted, fontSize = 10.sp) }),
        colors = fieldColors()
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
    focusedContainerColor = Color.White.copy(alpha = .055f), unfocusedContainerColor = Color.White.copy(alpha = .025f),
    focusedBorderColor = MetallicGold.copy(alpha = .72f), unfocusedBorderColor = Color.White.copy(alpha = .14f),
    focusedLabelColor = SoftGold, unfocusedLabelColor = TextMuted, cursorColor = MetallicGold
)

@Composable
private fun GoldButton(text: String, enabled: Boolean = true, compact: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.then(if (compact) Modifier else Modifier.fillMaxWidth()).height(if (compact) 42.dp else 50.dp),
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MetallicGold, contentColor = MatteBlack,
            disabledContainerColor = ObsidianCard, disabledContentColor = TextMuted
        )
    ) { Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (compact) 12.sp else 14.sp) }
}

@Composable
private fun StatusMessage(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(), color = MetallicGold.copy(alpha = .10f),
        shape = RoundedCornerShape(13.dp), border = BorderStroke(1.dp, MetallicGold.copy(alpha = .22f))
    ) { Text(text, Modifier.padding(horizontal = 12.dp, vertical = 9.dp), color = SoftGold, fontSize = 12.sp) }
}
