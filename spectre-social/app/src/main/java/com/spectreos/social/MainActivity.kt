package com.spectreos.social

import android.graphics.Color as AndroidColor
import android.media.MediaPlayer
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.ChatMessage
import com.spectreos.social.data.UserProfile
import com.spectreos.social.ui.SocialUiState
import com.spectreos.social.ui.SpectreSocialViewModel
import com.spectreos.social.ui.theme.*
import java.time.Instant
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
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF181108), Color(0xFF08090C), MatteBlack, Color(0xFF11100C))))) {
        if (!state.signedIn) {
            AuthScreen(state, vm::signIn, vm::signUp)
        } else if (state.activeConversation != null) {
            val active = state.activeConversation!!
            ChatThreadScreen(
                conv = active, state = state, onBack = vm::closeConversation,
                onRefresh = { vm.refreshMessages(active.id) }, onExpiry = vm::setDisappearing,
                onTyping = vm::setTyping,
                onSend = vm::sendMessage, onSendAttachment = vm::sendAttachment,
                onEdit = vm::editMessage, onDownload = vm::downloadAttachment
            )
        } else {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = { SocialTopBar(state, vm::refreshAll) { selectedTab = 3 } },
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
                        0 -> ChatsScreen(state, vm::searchUsers, vm::requestConnection, vm::respondConnection, vm::startChatWith, vm::openConversation)
                        1 -> MomentsScreen(state, vm::postMoment, vm::deleteMoment, vm::toggleMomentLike, vm::recordMomentView, vm::downloadMoment, vm::loadMomentEngagement, vm::closeMomentEngagement)
                        2 -> ConnectionsScreen(state, vm::startChatWith, vm::respondConnection)
                        else -> ProfileScreen(state, vm::updateProfile, vm::uploadProfilePhoto, vm::setPresenceVisible, vm::setReadReceiptsVisible, vm::signOut)
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialTopBar(state: SocialUiState, onRefresh: () -> Unit, onProfile: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xD907080B)).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.drawable.spectre_logo), "Spectre", Modifier.size(34.dp))
            Text("Spectre Social", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Refresh", tint = TextMuted) }
            Box(Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onProfile)) {
                UserAvatar(state.profile?.avatarUrl.orEmpty(), state.profile?.displayName ?: "Spectre", 38.dp)
            }
        }
    }
}

@Composable
private fun AuthScreen(state: SocialUiState, onSignIn: (String, String) -> Unit, onSignUp: (String, String, String, String) -> Unit) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val validName = Regex("^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$").matches(username) && listOf("..", "._", "_.").none(username::contains)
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
                Text(if (creating) "Choose a handle people can find you by." else "Sign in with your account email.", color = TextMuted, fontSize = 13.sp)
                if (creating) {
                    SpectreField(
                        username,
                        { raw -> username = raw.trim().removePrefix("@").lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(24) },
                        "Username", leading = "@",
                        supporting = if (username.isBlank() || validName) "3–24 characters · letters, numbers, dots, underscores" else "Start and end with a letter or number; use single dots or underscores."
                    )
                    SpectreField(displayName, { displayName = it.take(48) }, "Display name")
                }
                SpectreField(email, { email = it }, "Email address", keyboard = KeyboardType.Email)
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
                    text = if (state.loading) "Working…" else if (creating) "Create Spectre ID" else "Sign in securely",
                    enabled = !state.loading && email.isNotBlank() && password.isNotBlank() && (!creating || validName && displayName.isNotBlank()),
                    onClick = { if (creating) onSignUp(email, password, username, displayName) else onSignIn(email, password) }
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

@Composable
private fun ChatsScreen(
    state: SocialUiState,
    onSearch: (String) -> Unit,
    onConnect: (UserProfile) -> Unit,
    onRespond: (UserProfile, Boolean) -> Unit,
    onStart: (UserProfile, Boolean) -> Unit,
    onOpen: (ConversationItem) -> Unit
) {
    var search by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 17.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text("Your circle", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text("Find a Spectre ID or pick up a conversation.", color = TextMuted, fontSize = 13.sp)
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(13.dp)) {
                    OutlinedTextField(
                        value = search, onValueChange = { search = it; onSearch(it) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = MetallicGold) },
                        placeholder = { Text("Search usernames…", color = TextMuted) }, colors = fieldColors()
                    )
                    if (search.isNotBlank()) {
                        Spacer(Modifier.height(9.dp))
                        Text("SPECTRE IDS", color = MetallicGold, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
                        when {
                            state.loading && state.searchResults.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp), color = MetallicGold, trackColor = ObsidianCard)
                            state.searchResults.isEmpty() -> Text(
                                state.statusMessage.ifBlank { "No users found for @${search.trim().removePrefix("@")}." },
                                color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 9.dp)
                            )
                            else -> state.searchResults.forEach { person ->
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 10.dp).clickable(enabled = person.connectionState == "none") { onConnect(person) },
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    UserAvatar(person.avatarUrl, person.displayName.ifBlank { person.username }, 42.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(person.displayName.ifBlank { person.username }, color = TextPrimary, fontWeight = FontWeight.Medium)
                                        Text("@${person.username}", color = SoftGold, fontSize = 12.sp)
                                    }
                                    when (person.connectionState) {
                                        "connected" -> IconButton(onClick = { onStart(person, false) }) { Icon(Icons.Default.ChatBubbleOutline, "Start chat", tint = MetallicGold) }
                                        "incoming" -> TextButton(onClick = { onRespond(person, true) }) {
                                            Icon(Icons.Default.Check, null, tint = MetallicGold, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(3.dp)); Text("Accept", color = SoftGold, fontSize = 11.sp)
                                        }
                                        "outgoing" -> Text("Requested", color = TextMuted, fontSize = 10.sp)
                                        else -> TextButton(onClick = { onConnect(person) }) {
                                            Icon(Icons.Default.PersonAdd, null, tint = MetallicGold, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(3.dp)); Text("Add", color = SoftGold, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Conversations", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("${state.conversations.size} chats", color = TextMuted, fontSize = 12.sp)
            }
        }
        if (state.statusMessage.isNotBlank() && search.isBlank()) item { StatusMessage(state.statusMessage) }
        if (state.conversations.isEmpty()) item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.ChatBubbleOutline, null, tint = MetallicGold, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(9.dp))
                    Text("Start with someone you know", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("Search a username above. Your chats are saved on this phone.", color = TextMuted, fontSize = 12.sp)
                }
            }
        } else items(state.conversations, key = { it.id }) { conv ->
            GlassPanel(Modifier.fillMaxWidth().clickable { onOpen(conv) }) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(MetallicGold.copy(alpha = .2f)), contentAlignment = Alignment.Center) {
                        Text(conv.title.removePrefix("@").take(1).uppercase(), color = SoftGold, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(conv.title, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(if (conv.isPrivateMode) "Private chat · disappearing messages" else "Spectre conversation", color = TextMuted, fontSize = 12.sp)
                    }
                    if (conv.isPrivateMode) Icon(Icons.Default.Lock, null, tint = MetallicGold, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun ConnectionsScreen(
    state: SocialUiState,
    onStart: (UserProfile, Boolean) -> Unit,
    onRespond: (UserProfile, Boolean) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(17.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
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
            GlassPanel(Modifier.fillMaxWidth()) { Text("Your connections will appear here after you accept a request. Search a Spectre username in Chats to connect.", Modifier.padding(16.dp), color = TextMuted, fontSize = 13.sp) }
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
    onSend: (String, String?) -> Unit,
    onSendAttachment: (String, String, ByteArray, String?) -> Unit,
    onEdit: (String, String) -> Unit,
    onDownload: (ChatMessage) -> Unit
) {
    val context = LocalContext.current
    var draft by rememberSaveable(conv.id) { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
    var editing by remember { mutableStateOf<ChatMessage?>(null) }
    var menuMessage by remember { mutableStateOf<String?>(null) }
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
            if (data != null) onSendAttachment(name, mime, data, replyTo?.id)
        }
    }
    LaunchedEffect(state.messages.size) { if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.lastIndex) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = TextPrimary) }
            UserAvatar(conv.peerAvatarUrl, conv.title, 38.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(conv.title, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(if (state.peerTyping) "Typing…" else activityLabel(state.peerPresence), color = if (state.peerTyping || state.peerPresence?.isOnline == true) Color(0xFF8EE3A1) else TextMuted, fontSize = 11.sp)
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Sync", tint = MetallicGold) }
            TextButton(onClick = { onExpiry(when (state.disappearingSeconds) { null -> 300; 300 -> 3600; 3600 -> 86400; else -> null }) }) {
                Text("Timer", color = SoftGold)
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
                        Text("Send a message to get started.", color = TextMuted, fontSize = 12.sp)
                    }
                }
            }
            items(state.messages, key = { it.id }) { msg ->
                val mine = msg.senderId == state.profile?.id
                val quoted = state.messages.firstOrNull { it.id == msg.replyToId }
                val canEdit = mine && msg.attachment == null && runCatching {
                    Instant.parse(msg.createdAt).plusSeconds(30 * 60).isAfter(Instant.now())
                }.getOrDefault(false)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Box {
                        Surface(
                            color = if (mine) MetallicGold.copy(alpha = .17f) else Color(0xB21B1E24),
                            shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 5.dp else 18.dp, if (mine) 18.dp else 5.dp),
                            border = BorderStroke(1.dp, if (mine) MetallicGold.copy(alpha = .34f) else Color.White.copy(alpha = .08f)),
                            modifier = Modifier.widthIn(max = 320.dp).combinedClickable(
                                onClick = { menuMessage = msg.id },
                                onLongClick = { menuMessage = msg.id }
                            )
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                if (quoted != null) {
                                    Surface(color = Color.Black.copy(alpha = .18f), shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            "↳ ${if (quoted.senderId == state.profile?.id) "You" else conv.title}: ${quoted.attachment?.fileName ?: quoted.body}",
                                            Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = SoftGold, fontSize = 11.sp, maxLines = 1
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }
                                val attachment = msg.attachment
                                if (attachment != null) {
                                    if (attachment.mimeType.startsWith("image/") && attachment.signedUrl.isNotBlank()) {
                                        AsyncImage(
                                            attachment.signedUrl, "Image attachment", Modifier.fillMaxWidth().heightIn(max = 250.dp).clip(RoundedCornerShape(12.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Icon(Icons.Default.AttachFile, null, tint = MetallicGold, modifier = Modifier.size(17.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(attachment.fileName, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                            Text("${attachment.mimeType} · ${(attachment.sizeBytes / 1024).coerceAtLeast(1)} KB", color = TextMuted, fontSize = 10.sp)
                                        }
                                    }
                                    if (attachment.mimeType.startsWith("audio/") && attachment.signedUrl.isNotBlank()) {
                                        AudioAttachmentPlayer(attachment.signedUrl)
                                    }
                                    if (!mine && attachment.remoteAvailable) {
                                        TextButton(
                                            onClick = { onDownload(msg) },
                                            enabled = state.downloadingMessageId != msg.id
                                        ) {
                                            Icon(Icons.Default.Download, null, tint = MetallicGold, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (state.downloadingMessageId == msg.id) "Saving…" else "Save to phone", color = SoftGold, fontSize = 12.sp)
                                        }
                                    } else if (!attachment.remoteAvailable) {
                                        Text("Temporary cloud copy removed after download", color = TextMuted, fontSize = 10.sp)
                                    }
                                } else {
                                    Text(msg.body, color = TextPrimary, fontSize = 14.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    if (msg.editedAt != null) Text("Edited", color = TextMuted, fontSize = 9.sp)
                                    if (msg.expiresAt != null) Text("Disappearing", color = SoftGold, fontSize = 9.sp)
                                    val latestMine = state.messages.lastOrNull { it.senderId == state.profile?.id }
                                    val readAt = state.peerLastReadAt
                                    if (mine && latestMine?.id == msg.id && readAt != null && runCatching { Instant.parse(msg.createdAt).isBefore(Instant.parse(readAt)) || msg.createdAt == readAt }.getOrDefault(false)) {
                                        Text("Seen", color = SoftGold, fontSize = 9.sp)
                                    }
                                }
                            }
                        }
                        DropdownMenu(expanded = menuMessage == msg.id, onDismissRequest = { menuMessage = null }) {
                            DropdownMenuItem(
                                text = { Text("Reply") }, leadingIcon = { Icon(Icons.Default.Reply, null) },
                                onClick = { replyTo = msg; editing = null; menuMessage = null }
                            )
                            if (canEdit) DropdownMenuItem(
                                text = { Text("Edit message") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                onClick = { editing = msg; replyTo = null; draft = msg.body; menuMessage = null }
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            IconButton(onClick = { picker.launch("*/*") }, enabled = !state.sendingMessage) {
                Icon(Icons.Default.AttachFile, "Attach a photo, audio, or document", tint = MetallicGold)
            }
            Column(Modifier.weight(1f)) {
                val target = editing ?: replyTo
                if (target != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (editing != null) "Editing message" else "Replying to ${if (target.senderId == state.profile?.id) "yourself" else conv.title}", Modifier.weight(1f), color = SoftGold, fontSize = 10.sp)
                        IconButton(onClick = { editing = null; replyTo = null; draft = "" }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, "Cancel", tint = TextMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it.take(4000); onTyping(it.isNotBlank()) }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Write a message…", color = TextMuted) }, colors = fieldColors(), maxLines = 4
                )
            }
            IconButton(
                enabled = (draft.isNotBlank() || editing != null) && !state.sendingMessage,
                onClick = {
                    val edit = editing
                    onTyping(false)
                    if (edit != null) onEdit(edit.id, draft) else onSend(draft, replyTo?.id)
                    draft = ""; editing = null; replyTo = null
                },
                modifier = Modifier.size(48.dp).shadow(6.dp, CircleShape).background(MetallicGold.copy(alpha = .18f), CircleShape)
            ) { Icon(Icons.Default.Send, "Send", tint = if (draft.isNotBlank()) MetallicGold else TextMuted) }
        }
    }
}

@Composable
private fun AudioAttachmentPlayer(url: String) {
    val player = remember(url) { MediaPlayer() }
    var ready by remember(url) { mutableStateOf(false) }
    var playing by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    DisposableEffect(player, url) {
        player.setOnPreparedListener { ready = true }
        player.setOnCompletionListener { playing = false; runCatching { it.seekTo(0) } }
        player.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
        runCatching { player.setDataSource(url); player.prepareAsync() }.onFailure { failed = true }
        onDispose { runCatching { player.release() } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        IconButton(
            onClick = { runCatching { if (playing) player.pause() else player.start(); playing = !playing }.onFailure { failed = true } },
            enabled = ready && !failed,
            modifier = Modifier.size(36.dp).background(MetallicGold.copy(alpha = .15f), CircleShape)
        ) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause audio" else "Play audio", tint = MetallicGold) }
        Text(when { failed -> "Audio playback unavailable"; ready -> if (playing) "Playing voice/audio" else "Play voice/audio"; else -> "Loading audio…" }, color = TextMuted, fontSize = 11.sp)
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
    onPost: (String, String, ByteArray?, String?, Boolean, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onLike: (com.spectreos.social.data.MomentItem) -> Unit,
    onSeen: (com.spectreos.social.data.MomentItem) -> Unit,
    onDownload: (com.spectreos.social.data.MomentItem) -> Unit,
    onEngagement: (com.spectreos.social.data.MomentItem) -> Unit,
    onCloseEngagement: () -> Unit
) {
    val context = LocalContext.current
    var caption by rememberSaveable { mutableStateOf("") }
    var visibility by rememberSaveable { mutableStateOf("friends") }
    var allowDownload by rememberSaveable { mutableStateOf(false) }
    var allowReshare by rememberSaveable { mutableStateOf(false) }
    var selectedPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    var photoError by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> selectedPhoto = uri?.toString(); photoError = "" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(17.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        item {
            Column {
                Text("Moments", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text("Share a photo or a thought. Moments expire after 24 hours.", color = TextMuted, fontSize = 13.sp)
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Share a moment", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(caption, { caption = it.take(500) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Add a caption…", color = TextMuted) }, colors = fieldColors(), minLines = 2, maxLines = 4)
                    selectedPhoto?.let { photo ->
                        Box {
                            AsyncImage(Uri.parse(photo), "Moment image preview", Modifier.fillMaxWidth().heightIn(max = 230.dp).clip(RoundedCornerShape(15.dp)), contentScale = ContentScale.Crop)
                            IconButton(onClick = { selectedPhoto = null }, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).background(Color.Black.copy(alpha = .65f), CircleShape)) {
                                Icon(Icons.Default.Close, "Remove image", tint = TextPrimary)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("friends" to "Connections", "private" to "Only me").forEach { (value, label) ->
                            FilterChip(
                                selected = visibility == value, onClick = { visibility = value }, label = { Text(label, fontSize = 10.sp) },
                                leadingIcon = if (visibility == value) ({ Icon(Icons.Default.Check, null, Modifier.size(14.dp)) }) else null,
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = .15f), selectedLabelColor = SoftGold)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowDownload, onCheckedChange = { allowDownload = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                        Text("Allow photo downloads", color = TextMuted, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Checkbox(checked = allowReshare, onCheckedChange = { allowReshare = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                        Text("Allow resharing", color = TextMuted, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Default.PhotoCamera, null, tint = MetallicGold, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp))
                            Text(if (selectedPhoto == null) "Add photo" else "Change photo", color = TextPrimary)
                        }
                        GoldButton("Share", enabled = !state.loading && (caption.isNotBlank() || selectedPhoto != null), compact = true) {
                            val uri = selectedPhoto?.let { Uri.parse(it) }
                            val mime = uri?.let { context.contentResolver.getType(it) }
                            val bytes = try { uri?.let { context.contentResolver.openInputStream(it)?.use { stream -> stream.readBytes() } } } catch (_: Exception) { null }
                            if (uri != null && bytes == null) photoError = "Could not read that image. Choose it again."
                            else { onPost(caption, visibility, bytes, mime, allowDownload, allowReshare); caption = ""; selectedPhoto = null }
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
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        UserAvatar(moment.authorAvatarUrl, moment.authorDisplayName.ifBlank { moment.authorUsername }, 38.dp)
                        Column(Modifier.weight(1f)) {
                            Text(moment.authorDisplayName.ifBlank { moment.authorUsername }, color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text("@${moment.authorUsername} · ${moment.visibility}", color = TextMuted, fontSize = 11.sp)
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
                        TextButton(onClick = { onLike(moment) }) {
                            Icon(if (moment.likedByMe) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (moment.likedByMe) DangerRed else MetallicGold, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp)); Text("${moment.likeCount}", color = TextMuted, fontSize = 11.sp)
                        }
                        TextButton(onClick = { if (moment.userId == state.profile?.id) onEngagement(moment) }) {
                            Text("${moment.viewCount} views · ${moment.likeCount} likes", color = TextMuted, fontSize = 10.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        if (moment.allowDownload && moment.mediaType == "image") {
                            TextButton(onClick = { onDownload(moment) }) { Icon(Icons.Default.Download, null, tint = MetallicGold, modifier = Modifier.size(16.dp)); Text("Save", color = SoftGold, fontSize = 11.sp) }
                        }
                        if (moment.allowReshare) {
                            TextButton(onClick = { shareMoment(context, moment.contentText, moment.mediaUrl) }) {
                                Icon(Icons.Default.Share, null, tint = MetallicGold, modifier = Modifier.size(16.dp)); Text("Share", color = SoftGold, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    if (deleteCandidate != null) AlertDialog(
        onDismissRequest = { deleteCandidate = null },
        title = { Text("Delete this Moment?") },
        text = { Text("It will be removed from Spectre Social for everyone who could see it.") },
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

private fun shareMoment(context: android.content.Context, caption: String, mediaUrl: String) {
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
    onUpdate: (String, String) -> Unit,
    onPhoto: (ByteArray, String) -> Unit,
    onPresenceChanged: (Boolean) -> Unit,
    onReceiptsChanged: (Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var name by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.displayName.orEmpty()) }
    var about by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.about.orEmpty()) }
    var photoError by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val bytes = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }
            if (bytes == null) photoError = "Could not read that image. Choose it again." else { photoError = ""; onPhoto(bytes, mime) }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Your Spectre ID", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
        Text("Your identity across the Spectre community.", color = TextMuted, fontSize = 13.sp)
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    UserAvatar(state.profile?.avatarUrl.orEmpty(), state.profile?.displayName ?: "Spectre", 68.dp)
                    IconButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.align(Alignment.BottomEnd).size(27.dp).background(MetallicGold, CircleShape)
                    ) { Icon(Icons.Default.PhotoCamera, "Change profile picture", tint = MatteBlack, modifier = Modifier.size(14.dp)) }
                }
                Column {
                    Text(state.profile?.displayName ?: "Spectre User", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("@${state.profile?.username ?: "loading"}", color = MetallicGold, fontSize = 13.sp)
                    Text("Spectre ID", color = TextMuted, fontSize = 11.sp)
                }
            }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Moment view receipts", color = TextPrimary, fontWeight = FontWeight.Medium)
                    Text("When off, your views are not added to other people's viewer counts.", color = TextMuted, fontSize = 11.sp)
                }
                Switch(checked = state.readReceiptsVisible, onCheckedChange = onReceiptsChanged)
            }
        }
        if (photoError.isNotBlank()) Text(photoError, color = DangerRed, fontSize = 12.sp)
        if (state.statusMessage.isNotBlank()) StatusMessage(state.statusMessage)
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Activity status", color = TextPrimary, fontWeight = FontWeight.Medium)
                    Text("Let connections see when you are online and your last seen time.", color = TextMuted, fontSize = 11.sp)
                }
                Switch(checked = state.presenceVisible, onCheckedChange = onPresenceChanged, enabled = !state.loading)
            }
        }
        SpectreField(name, { name = it.take(48) }, "Display name")
        SpectreField(about, { about = it.take(160) }, "About you", singleLine = false)
        GoldButton("Save profile", enabled = !state.loading) { onUpdate(name, about) }
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, Color.White.copy(alpha = .13f))) {
            Text("Sign out", color = TextMuted)
        }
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
