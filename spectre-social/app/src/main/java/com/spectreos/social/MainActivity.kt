package com.spectreos.social

import android.Manifest
import android.app.Activity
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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.statusBarColor = AndroidColor.rgb(5, 6, 8)
        @Suppress("DEPRECATION")
        window.navigationBarColor = AndroidColor.rgb(5, 6, 8)
        setContent { SpectreSocialTheme { SpectreSocialApp() } }
    }
}

@Composable
fun SpectreSocialApp(vm: SpectreSocialViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var authStartCreating by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showProfile by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showNotifications by rememberSaveable { mutableStateOf(false) }
    var showSupportChat by rememberSaveable { mutableStateOf(false) }
    var showCreateMoment by rememberSaveable { mutableStateOf(false) }
    var showPeerProfile by rememberSaveable { mutableStateOf(false) }
    var showChatSearch by rememberSaveable { mutableStateOf(false) }
    var chatSearchQuery by rememberSaveable { mutableStateOf("") }
    var activityMomentId by rememberSaveable { mutableStateOf<String?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(state.signedIn) {
        if (state.signedIn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // System Back on Moments/People tabs returns to Chats instead of closing app
    BackHandler(enabled = state.signedIn && !showProfile && !showSettings && !showNotifications && !showSupportChat && !showCreateMoment && activityMomentId == null && state.activeConversation == null && (selectedTab != 0 || showChatSearch)) {
        if (showChatSearch) { showChatSearch = false; chatSearchQuery = "" } else selectedTab = 0
    }

    // Chat Lock PIN state
    var pendingUnlockConv by remember { mutableStateOf<ConversationItem?>(null) }
    var pendingLockToggleConvId by remember { mutableStateOf<String?>(null) }

    fun requestOpenConversation(conv: ConversationItem) {
        if (conv.id in state.lockedConversationIds && state.hasChatLockPin) {
            pendingUnlockConv = conv
        } else {
            vm.openConversation(conv)
        }
    }

    fun requestToggleLock(convId: String) {
        if (!state.hasChatLockPin && convId !in state.lockedConversationIds) {
            pendingLockToggleConvId = convId
        } else {
            vm.toggleLockConversation(convId)
        }
    }

    SpectreSocialTheme(darkTheme = !state.appPrefs.isLightMode) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                if (state.appPrefs.isLightMode) Brush.linearGradient(listOf(IvoryBg, Color(0xFFEDE7DA), IvoryBg))
                else Brush.linearGradient(listOf(Color(0xFF23180A), Color(0xFF0E1017), Color(0xFF07080C), Color(0xFF16120B)))
            )
    ) {
        when {
            !state.signedIn && !state.hasSeenWelcome -> SpectreWelcomeScreen(
                onCreateAccount = { authStartCreating = true; vm.markWelcomeSeen() },
                onSignIn = { authStartCreating = false; vm.markWelcomeSeen() }
            )
            !state.signedIn -> AuthScreen(
                state = state,
                initialCreating = authStartCreating,
                onSignIn = vm::signIn,
                onSignUp = vm::signUp,
                onCheckUsername = vm::checkUsernameAvailability,
                onForgotPassword = vm::sendPasswordReset
            )
            state.profile?.accountStatus == "dormant" -> DormantAccountScreen(
                state = state,
                onActivate = vm::requestAccountReactivation,
                onRefresh = vm::refreshAll,
                onSignOut = { showProfile = false; showSettings = false; vm.signOut() }
            )
            showSupportChat -> SupportChatScreen(
                messages = state.supportMessages,
                onBack = { showSupportChat = false },
                onSend = vm::sendSupportMessage
            )
            activityMomentId != null && state.moments.any { it.id == activityMomentId } -> {
                val targetMoment = state.moments.first { it.id == activityMomentId }
                MomentActivityScreen(
                    moment = targetMoment,
                    engagement = state.momentEngagement,
                    loading = state.loadingMomentEngagement,
                    onBack = { activityMomentId = null; vm.closeMomentEngagement() },
                    onOpenComments = { vm.openMomentComments(targetMoment) }
                )
            }
            showSettings -> SettingsHubScreen(
                state = state,
                onBack = { showSettings = false },
                onUpdatePrivacy = vm::updateGranularPrivacy,
                onChangeUsername = vm::changeUsername,
                onRequestEmailChange = vm::requestEmailChangeVerified,
                onChangePasswordVerified = vm::updatePasswordVerified,
                onUnblock = vm::unblockUser,
                onUnarchive = { vm.setConversationArchived(it, false) },
                onSetChatLockPin = vm::setChatLockPin,
                onUpdatePrefs = vm::updateAppPrefs,
                onRefreshMedia = vm::refreshLocalMediaFiles,
                onDeleteMediaFile = vm::deleteLocalMediaFile,
                onClearCache = vm::clearLocalMediaCache,
                onCheckUpdates = vm::checkForUpdates,
                onOpenSupportChat = { vm.loadSupportMessages(); showSupportChat = true },
                onSubmitFeedback = vm::submitFeedback,
                onSetDormant = { showSettings = false; showProfile = false; vm.setAccountDormant() },
                onRequestDeletion = { reason -> showSettings = false; showProfile = false; vm.requestAccountDeletion(reason) },
                onSignOut = { showSettings = false; showProfile = false; vm.signOut() }
            )
            showProfile -> DedicatedProfileScreen(
                state = state,
                onBack = { showProfile = false },
                onOpenSettings = { vm.loadBlockedUsers(); showSettings = true },
                onUpdateProfile = vm::updateProfile,
                onUploadPhoto = vm::uploadProfilePhoto
            )
            showNotifications -> NotificationsScreen(
                notifications = state.notifications,
                availableUpdateVersion = state.availableUpdateVersion,
                onBack = { showNotifications = false },
                onTapUpdateBanner = { showNotifications = false; vm.checkForUpdates() },
                onTapNotification = { notif ->
                    showNotifications = false
                    when (notif.kind) {
                        "moment_like" -> {
                            val m = state.moments.firstOrNull { it.id == notif.targetId }
                            if (m != null) {
                                vm.loadMomentEngagement(m)
                                activityMomentId = m.id
                            } else selectedTab = 1
                        }
                        "moment_comment" -> {
                            selectedTab = 1
                            state.moments.firstOrNull { it.id == notif.targetId }?.let(vm::openMomentComments)
                        }
                        "connection_request", "connection_accepted" -> {
                            selectedTab = 2
                            vm.refreshAll()
                        }
                        "support_reply" -> {
                            vm.loadSupportMessages()
                            showSupportChat = true
                        }
                        "announcement" -> {
                            if (notif.title.contains("update", ignoreCase = true) || notif.body.contains("update", ignoreCase = true)) {
                                vm.checkForUpdates()
                            }
                        }
                    }
                }
            )
            showCreateMoment -> CreateMomentScreen(
                onBack = { showCreateMoment = false },
                onPublish = vm::postMoment
            )
            state.activeConversation != null && showPeerProfile -> {
                val active = state.activeConversation!!
                PeerProfileScreen(
                    conv = active,
                    messages = state.messages,
                    connections = state.connections,
                    isLocked = active.id in state.lockedConversationIds,
                    isMuted = vm.isChatMuted(active.id),
                    isVibrate = vm.isChatVibrate(active.id),
                    activeTheme = state.activeChatTheme,
                    onBack = { showPeerProfile = false },
                    onToggleMuteChat = { vm.setChatMuted(active.id, it) },
                    onToggleVibrate = { vm.setChatVibrate(active.id, it) },
                    onToggleMuteMoments = { active.peerId?.let(vm::toggleMuteMoments) },
                    onSelectTheme = { vm.setChatTheme(active.id, it) },
                    onSetExpiry = { vm.setChatExpiryForConversation(active, it) },
                    onToggleLock = { requestToggleLock(active.id) },
                    onToggleRestricted = { vm.setConversationRestricted(active, it) },
                    onCreateGroup = { title, members -> showPeerProfile = false; vm.createGroup(title, members) },
                    onShareChat = {
                        val exported = state.messages.joinToString("\n") { m ->
                            val who = if (m.senderId == state.profile?.id) "You" else active.title
                            "$who: ${if (m.deletedForEveryone) "[Deleted]" else m.body}"
                        }
                        if (exported.isNotBlank()) {
                            runCatching {
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, exported)
                                }, "Share chat"))
                            }
                        }
                    },
                    onReport = { reason -> active.peerId?.let { vm.reportUser(it, reason) } },
                    onBlock = { active.peerId?.let { showPeerProfile = false; vm.blockUser(it) } }
                )
            }
            state.activeConversation != null -> {
                val active = state.activeConversation!!
                ChatThreadScreen(
                    conv = active,
                    state = state,
                    isLocked = active.id in state.lockedConversationIds,
                    isMuted = vm.isChatMuted(active.id),
                    onBack = { showPeerProfile = false; vm.closeConversation() },
                    onOpenPeerProfile = { showPeerProfile = true },
                    onExpiry = { vm.setChatExpiryForConversation(active, it) },
                    onToggleMute = { vm.setChatMuted(active.id, !vm.isChatMuted(active.id)) },
                    onToggleLock = { requestToggleLock(active.id) },
                    onClearChat = { vm.clearConversation(active) },
                    onDeleteChat = { vm.deleteConversation(active) },
                    onBlockPeer = { active.peerId?.let(vm::blockUser) },
                    onTyping = vm::setTyping,
                    onSend = vm::sendMessage,
                    onSendAttachment = vm::sendAttachment,
                    onEdit = vm::editMessage,
                    onDownload = vm::downloadAttachment,
                    onOpenGhost = vm::openGhostMedia,
                    onDeleteForMe = vm::deleteMessagesForMe,
                    onDeleteForEveryone = vm::deleteMessageForEveryone,
                    onScreenshotDetected = { vm.logScreenshotTaken(active.id) }
                )
            }
            else -> {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        SocialTopBar(
                            state = state,
                            selectedTab = selectedTab,
                            searchOpen = showChatSearch,
                            onToggleChatSearch = { showChatSearch = !showChatSearch; if (!showChatSearch) chatSearchQuery = "" },
                            onProfile = { showProfile = true },
                            onNotifications = { vm.loadNotifications(); showNotifications = true }
                        )
                        Box(Modifier.weight(1f)) {
                            when (selectedTab) {
                                0 -> ChatsScreen(
                                    state = state,
                                    showSearch = showChatSearch,
                                    searchQuery = chatSearchQuery,
                                    onSearchQueryChange = { chatSearchQuery = it },
                                    onOpen = ::requestOpenConversation,
                                    onTogglePin = vm::togglePinConversation,
                                    onSetUnread = vm::setConversationUnread,
                                    onSetArchived = vm::setConversationArchived,
                                    onToggleLock = { requestToggleLock(it.id) },
                                    onClear = vm::clearConversation,
                                    onDelete = vm::deleteConversation,
                                    onBlock = vm::blockUser
                                )
                                1 -> MomentsScreen(
                                    state = state,
                                    onCreateMoment = { showCreateMoment = true },
                                    onDelete = vm::deleteMoment,
                                    onMuteUser = vm::toggleMuteMoments,
                                    onLike = vm::toggleMomentLike,
                                    onSeen = vm::recordMomentView,
                                    onDownload = vm::downloadMoment,
                                    onEngagement = { m -> vm.loadMomentEngagement(m); activityMomentId = m.id },
                                    onCloseEngagement = { activityMomentId = null; vm.closeMomentEngagement() },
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

                    // Floating transparent Liquid Glass navigation pill
                    FloatingGlassNavBar(
                        selectedTab = selectedTab,
                        onSelect = { i -> selectedTab = i; vm.refreshAll() },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp, start = 28.dp, end = 28.dp)
                    )
                }
            }
        }

        // Dialogs & overlays
        pendingUnlockConv?.let { lockedConv ->
            ChatLockPinDialog(
                isSettingNew = false,
                onDismiss = { pendingUnlockConv = null },
                onSubmitPin = { pin ->
                    val ok = vm.verifyChatLockPin(pin)
                    if (ok) vm.openConversation(lockedConv)
                    ok
                },
                onResetWithPassword = vm::resetChatLockPinWithPassword
            )
        }
        pendingLockToggleConvId?.let { targetConvId ->
            ChatLockPinDialog(
                isSettingNew = true,
                onDismiss = { pendingLockToggleConvId = null },
                onSubmitPin = { pin ->
                    vm.setChatLockPin(pin)
                    vm.toggleLockConversation(targetConvId)
                    true
                },
                onResetWithPassword = vm::resetChatLockPinWithPassword
            )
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
        if (showSplash) {
            SpectreSplashOverlay(onFinished = { showSplash = false })
        }
    }
    }
}

@Composable
private fun FloatingGlassNavBar(
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        "Chats" to Icons.Default.ChatBubbleOutline,
        "Moments" to Icons.Default.Timelapse,
        "People" to Icons.Default.People
    )
    Surface(
        modifier = modifier.shadow(16.dp, RoundedCornerShape(30.dp)),
        shape = RoundedCornerShape(30.dp),
        color = Color(0xCC0D0E13),
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), MetallicGold.copy(alpha = 0.35f), Color.White.copy(alpha = 0.08f))))
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { i, (label, icon) ->
                val selected = selectedTab == i
                Surface(
                    onClick = { onSelect(i) },
                    shape = RoundedCornerShape(22.dp),
                    color = if (selected) MetallicGold.copy(alpha = 0.18f) else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, MetallicGold.copy(alpha = 0.45f)) else null
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(icon, label, tint = if (selected) MetallicGold else TextMuted, modifier = Modifier.size(20.dp))
                        AnimatedVisibility(visible = selected, enter = fadeIn(), exit = fadeOut()) {
                            Text(label, color = SoftGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialTopBar(
    state: SocialUiState,
    selectedTab: Int,
    searchOpen: Boolean,
    onToggleChatSearch: () -> Unit,
    onProfile: () -> Unit,
    onNotifications: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xEE08090C), Color(0x9908090C))))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.drawable.spectre_logo), "Spectre", Modifier.size(32.dp))
            Text("Spectre Social", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, letterSpacing = 0.3.sp)
        }
        when (selectedTab) {
            0 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(
                    onClick = onToggleChatSearch,
                    modifier = Modifier.size(36.dp).background(if (searchOpen) MetallicGold.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.07f), CircleShape)
                ) {
                    Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, "Search chats", tint = MetallicGold, modifier = Modifier.size(19.dp))
                }
                Box(Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onProfile)) {
                    UserAvatar(state.profile?.avatarUrl.orEmpty(), state.profile?.displayName ?: "Spectre", 38.dp)
                }
            }
            2 -> IconButton(
                onClick = onNotifications,
                modifier = Modifier.size(38.dp).background(Color.White.copy(alpha = 0.07f), CircleShape)
            ) {
                Icon(Icons.Default.Notifications, "Notifications", tint = MetallicGold, modifier = Modifier.size(20.dp))
            }
            else -> Spacer(Modifier.size(38.dp))
        }
    }
}

@Composable
private fun AuthScreen(
    state: SocialUiState,
    initialCreating: Boolean,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String, String, String) -> Unit,
    onCheckUsername: (String) -> Unit,
    onForgotPassword: (String, (Boolean, String) -> Unit) -> Unit
) {
    var creating by rememberSaveable(initialCreating) { mutableStateOf(initialCreating) }
    var showForgot by remember { mutableStateOf(false) }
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
                        "Username", leading = "@", supporting = userHint
                    )
                    SpectreField(displayName, { displayName = it.take(48) }, "Display name")
                }
                SpectreField(
                    emailOrUsername, { emailOrUsername = it },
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
                if (!creating) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showForgot = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                            Text("Forgot password?", color = SoftGold, fontSize = 12.sp)
                        }
                    }
                }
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
    if (showForgot) {
        ForgotPasswordDialog(onDismiss = { showForgot = false }, onSubmit = onForgotPassword)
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
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onOpen: (ConversationItem) -> Unit,
    onTogglePin: (ConversationItem) -> Unit,
    onSetUnread: (ConversationItem, Boolean) -> Unit,
    onSetArchived: (ConversationItem, Boolean) -> Unit,
    onToggleLock: (ConversationItem) -> Unit,
    onClear: (ConversationItem) -> Unit,
    onDelete: (ConversationItem) -> Unit,
    onBlock: (String) -> Unit
) {
    var sheetConv by remember { mutableStateOf<ConversationItem?>(null) }
    var showArchived by rememberSaveable { mutableStateOf(false) }

    val activeChats = remember(state.conversations) { state.conversations.filterNot { it.isArchived } }
    val archivedChats = remember(state.conversations) { state.conversations.filter { it.isArchived } }
    val unreadCount = remember(activeChats) { activeChats.count { it.markedUnread } }
    val baseList = if (showArchived) archivedChats else activeChats
    val displayed = remember(baseList, searchQuery) {
        if (searchQuery.isBlank()) baseList
        else baseList.filter { it.title.contains(searchQuery, ignoreCase = true) || it.lastMessage.contains(searchQuery, ignoreCase = true) }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        if (showSearch) {
            item(key = "chat_search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = MetallicGold) },
                    placeholder = { Text("Search your chats...", color = TextMuted) },
                    colors = fieldColors()
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (showArchived) "Archived" else "Chats", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                    if (!showArchived && unreadCount > 0) {
                        Surface(color = MetallicGold.copy(alpha = 0.2f), shape = RoundedCornerShape(50), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.45f))) {
                            Text("$unreadCount unread", Modifier.padding(horizontal = 9.dp, vertical = 3.dp), color = SoftGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (archivedChats.isNotEmpty() || showArchived) {
                    TextButton(onClick = { showArchived = !showArchived }) {
                        Icon(Icons.Default.Archive, null, tint = MetallicGold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (showArchived) "Back to chats" else "Archived (${archivedChats.size})", color = SoftGold, fontSize = 12.sp)
                    }
                }
            }
        }
        if (state.statusMessage.isNotBlank()) item { StatusMessage(state.statusMessage) }
        if (displayed.isEmpty()) item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.ChatBubbleOutline, null, tint = MetallicGold, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(9.dp))
                    Text(if (showArchived) "No archived chats" else "No conversations yet", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (showArchived) "Chats you archive will stay hidden here." else "Open People and tap + to add connections and start chatting.",
                        color = TextMuted, fontSize = 12.sp
                    )
                }
            }
        } else items(displayed, key = { it.id }) { conv ->
            val isLocked = conv.id in state.lockedConversationIds
            GlassPanel(
                Modifier.fillMaxWidth().combinedClickable(
                    onClick = { onOpen(conv) },
                    onLongClick = { sheetConv = conv }
                )
            ) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    UserAvatar(conv.peerAvatarUrl, conv.title.removePrefix("@"), 46.dp)
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(conv.title, color = if (conv.peerUnavailable) TextMuted else TextPrimary, fontWeight = FontWeight.SemiBold)
                            if (conv.isPinned) Icon(Icons.Default.PushPin, "Pinned", tint = MetallicGold, modifier = Modifier.size(14.dp))
                            if (isLocked) Icon(Icons.Default.Lock, "Locked", tint = SoftGold, modifier = Modifier.size(14.dp))
                            if (conv.markedUnread) Box(Modifier.size(8.dp).clip(CircleShape).background(MetallicGold))
                        }
                        Text(
                            if (isLocked) "Locked chat · Tap to unlock with PIN"
                            else conv.lastMessage.ifBlank { if (conv.isGroup) "Spectre Group" else "Spectre conversation" },
                            color = TextMuted, fontSize = 12.sp, maxLines = 1
                        )
                    }
                    IconButton(onClick = { sheetConv = conv }) {
                        Icon(Icons.Default.MoreVert, "Chat options", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    sheetConv?.let { target ->
        ChatOptionsBottomSheet(
            conv = target,
            isLocked = target.id in state.lockedConversationIds,
            onDismiss = { sheetConv = null },
            onPin = { onTogglePin(target) },
            onUnread = { onSetUnread(target, !target.markedUnread) },
            onArchive = { onSetArchived(target, !target.isArchived) },
            onLock = { onToggleLock(target) },
            onClear = { onClear(target) },
            onDelete = { onDelete(target) },
            onBlock = { target.peerId?.let(onBlock) }
        )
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
            contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 12.dp, bottom = 104.dp),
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
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 92.dp)
        ) { Icon(Icons.Default.PersonAdd, "Add people") }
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
                        value = search, onValueChange = { search = it; onSearch(it) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = MetallicGold) },
                        placeholder = { Text("Search by username...", color = TextMuted) }, colors = fieldColors()
                    )
                    if (search.isNotBlank()) {
                        when {
                            state.loading && state.searchResults.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = MetallicGold, trackColor = ObsidianCard)
                            state.searchResults.isEmpty() -> Text("No users found for @${search.trim().removePrefix("@")}.", color = TextMuted, fontSize = 12.sp)
                            else -> LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(state.searchResults, key = { it.id }) { person ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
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
            confirmButton = { TextButton(onClick = { showAddDialog = false; search = ""; onSearch("") }) { Text("Done", color = MetallicGold) } }
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
private fun ChatThreadScreen(
    conv: ConversationItem,
    state: SocialUiState,
    isLocked: Boolean,
    isMuted: Boolean,
    onBack: () -> Unit,
    onOpenPeerProfile: () -> Unit,
    onExpiry: (Int?) -> Unit,
    onToggleMute: () -> Unit,
    onToggleLock: () -> Unit,
    onClearChat: () -> Unit,
    onDeleteChat: () -> Unit,
    onBlockPeer: () -> Unit,
    onTyping: (Boolean) -> Unit,
    onSend: (String, String?, String?) -> Unit,
    onSendAttachment: (String, String, ByteArray, String?, Boolean, String?) -> Unit,
    onEdit: (String, String) -> Unit,
    onDownload: (ChatMessage, Boolean) -> Unit,
    onOpenGhost: (ChatMessage) -> Unit,
    onDeleteForMe: (List<String>) -> Unit,
    onDeleteForEveryone: (ChatMessage) -> Unit,
    onScreenshotDetected: () -> Unit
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
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showChatMenuSheet by remember { mutableStateOf(false) }
    var showComposerTools by remember { mutableStateOf(false) }

    BackHandler {
        when {
            selectedIds.isNotEmpty() -> selectedIds = emptySet()
            showSearchBar -> { showSearchBar = false; searchQuery = "" }
            showComposerTools -> showComposerTools = false
            else -> onBack()
        }
    }

    // Screenshot detection for Restricted Chat (Android 14+)
    DisposableEffect(conv.id, conv.isRestricted) {
        val act = context as? Activity
        if (conv.isRestricted && act != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val cb = Activity.ScreenCaptureCallback { onScreenshotDetected() }
            runCatching { act.registerScreenCaptureCallback(context.mainExecutor, cb) }
            onDispose { runCatching { act.unregisterScreenCaptureCallback(cb) } }
        } else {
            onDispose { }
        }
    }

    // Voice note recording state
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(isRecording) {
        recordSeconds = 0
        while (isRecording) { delay(1000); recordSeconds++ }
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
        }.onFailure { runCatching { rec.release() }; isRecording = false }
    }

    fun stopRecordingVoice(send: Boolean) {
        val rec = recorder; val file = recordingFile
        recorder = null; recordingFile = null; isRecording = false
        runCatching { rec?.stop() }; runCatching { rec?.release() }
        if (send && file != null && file.exists() && file.length() > 0) {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes != null) {
                onSendAttachment("voice_${System.currentTimeMillis()}.m4a", "audio/mp4", bytes, replyTo?.id, ghostModeNext, scheduledIso)
                ghostModeNext = false; scheduledIso = null; replyTo = null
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
                ghostModeNext = false; scheduledIso = null; replyTo = null
            }
        }
    }

    val displayedMessages = remember(state.messages, searchQuery) {
        if (searchQuery.isBlank()) state.messages
        else state.messages.filter { it.body.contains(searchQuery, ignoreCase = true) }
    }
    LaunchedEffect(displayedMessages.size) { if (displayedMessages.isNotEmpty() && searchQuery.isBlank()) list.animateScrollToItem(displayedMessages.lastIndex) }

    val effectiveTheme = if (state.activeChatTheme == "obsidian") state.appPrefs.globalChatTheme else state.activeChatTheme
    val themeBrush = remember(effectiveTheme) {
        when (effectiveTheme) {
            "gold" -> Brush.verticalGradient(listOf(Color(0xFF1F160A), Color(0xFF0A0908)))
            "midnight" -> Brush.verticalGradient(listOf(Color(0xFF0B101D), Color(0xFF05070C)))
            "onyx" -> Brush.verticalGradient(listOf(Color(0xFF111111), Color(0xFF040404)))
            else -> Brush.verticalGradient(listOf(Color(0xFF14110C), MatteBlack))
        }
    }

    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy") }

    fun dayLabelFor(iso: String): String {
        val ld = runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull() ?: return ""
        val today = LocalDate.now()
        return when (ld) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> ld.format(dateFmt)
        }
    }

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
        if (text.isBlank() || conv.isRestricted) return
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }, title))
        }
    }

    Box(Modifier.fillMaxSize().background(themeBrush)) {
        if (state.appPrefs.globalChatWallpaper.isNotBlank()) {
            AsyncImage(
                model = Uri.parse(state.appPrefs.globalChatWallpaper),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.28f
            )
        }
        Column(Modifier.fillMaxSize().imePadding()) {
        if (selectedIds.isNotEmpty()) {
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
                    copyToClipboard(formatMessagesForExport(state.messages.filter { it.id in selectedIds }))
                    selectedIds = emptySet()
                }) { Icon(Icons.Default.ContentCopy, "Copy selected", tint = MetallicGold) }
                if (!conv.isRestricted) {
                    IconButton(onClick = {
                        shareText(formatMessagesForExport(state.messages.filter { it.id in selectedIds }), "Share Spectre messages")
                        selectedIds = emptySet()
                    }) { Icon(Icons.Default.Share, "Share selected", tint = MetallicGold) }
                }
                IconButton(onClick = {
                    onDeleteForMe(selectedIds.toList())
                    selectedIds = emptySet()
                }) { Icon(Icons.Default.Delete, "Delete for me", tint = DangerRed) }
            }
        } else {
            Row(Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpenPeerProfile).padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserAvatar(conv.peerAvatarUrl, conv.title, 38.dp)
                    Spacer(Modifier.width(9.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(conv.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            if (conv.isRestricted) Icon(Icons.Default.Shield, "Restricted", tint = MetallicGold, modifier = Modifier.size(14.dp))
                        }
                        Text(
                            if (conv.peerUnavailable) "User unavailable"
                            else if (state.peerTyping) "Typing..."
                            else activityLabel(state.peerPresence),
                            color = if (state.peerTyping || state.peerPresence?.isOnline == true) Color(0xFF8EE3A1) else TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(onClick = { showChatMenuSheet = true }) {
                    Icon(Icons.Default.MoreVert, "Chat options", tint = MetallicGold)
                }
            }
        }

        AnimatedVisibility(visible = showSearchBar) {
            OutlinedTextField(
                value = searchQuery, onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                placeholder = { Text("Search messages in this chat...", color = TextMuted, fontSize = 13.sp) },
                singleLine = true, colors = fieldColors()
            )
        }

        if (state.statusMessage.isNotBlank()) StatusMessage(state.statusMessage, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))

        LazyColumn(
            state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (displayedMessages.isEmpty()) item {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (searchQuery.isNotBlank()) "No matching messages" else "A new conversation", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(if (searchQuery.isNotBlank()) "Try a different keyword." else "Send a message, voice note, or Ghost Mode photo.", color = TextMuted, fontSize = 12.sp)
                    }
                }
            }
            itemsIndexed(displayedMessages, key = { _, m -> m.id }) { idx, msg ->
                val curDay = dayLabelFor(msg.createdAt)
                val prevDay = if (idx > 0) dayLabelFor(displayedMessages[idx - 1].createdAt) else ""
                if (curDay.isNotBlank() && curDay != prevDay) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Surface(
                            color = Color(0xCC161820),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                        ) {
                            Text(curDay, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                val mine = msg.senderId == state.profile?.id
                val isSelected = msg.id in selectedIds
                val quoted = state.messages.firstOrNull { it.id == msg.replyToId }
                val canEdit = mine && !msg.deletedForEveryone && msg.attachment == null && runCatching {
                    Instant.parse(msg.createdAt).plusSeconds(30 * 60).isAfter(Instant.now())
                }.getOrDefault(false)
                val isScheduledPending = msg.scheduledFor != null && runCatching {
                    Instant.parse(msg.scheduledFor).isAfter(Instant.now())
                }.getOrDefault(false)
                val timeTag = remember(msg.createdAt) {
                    runCatching { Instant.parse(msg.createdAt).atZone(ZoneId.systemDefault()).format(timeFmt) }.getOrDefault("")
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) MetallicGold.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp)),
                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                ) {
                    Box {
                        Surface(
                            color = if (mine) MetallicGold.copy(alpha = .17f) else Color(0xCC181B22),
                            shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 5.dp else 18.dp, if (mine) 18.dp else 5.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MetallicGold else if (mine) MetallicGold.copy(alpha = .34f) else Color.White.copy(alpha = .08f)
                            ),
                            modifier = Modifier.widthIn(max = 315.dp).combinedClickable(
                                onClick = {
                                    if (selectedIds.isNotEmpty()) selectedIds = if (isSelected) selectedIds - msg.id else selectedIds + msg.id
                                    else menuMessage = msg.id
                                },
                                onLongClick = { selectedIds = selectedIds + msg.id }
                            )
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                if (quoted != null) {
                                    Surface(color = Color.Black.copy(alpha = .24f), shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            "${if (quoted.senderId == state.profile?.id) "You" else conv.title}: ${quoted.attachment?.fileName ?: quoted.body}",
                                            Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = SoftGold, fontSize = 11.sp, maxLines = 2
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }

                                if (msg.deletedForEveryone) {
                                    Text("This message was deleted", color = TextMuted, fontSize = 13.sp, fontStyle = FontStyle.Italic)
                                } else {
                                    val attachment = msg.attachment
                                    if (attachment != null && msg.viewOnce) {
                                        val consumed = state.profile?.id in msg.ghostConsumedBy || !attachment.remoteAvailable
                                        val isAudio = attachment.mimeType.startsWith("audio/")
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Default.VisibilityOff, null, tint = if (consumed) TextMuted else MetallicGold, modifier = Modifier.size(18.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(if (isAudio) "Ghost Mode voice note" else "Ghost Mode photo", color = if (consumed) TextMuted else SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                Text(when { consumed -> "Opened and destroyed"; mine -> "Sent in Ghost Mode"; else -> "Tap Open to view once" }, color = TextMuted, fontSize = 11.sp)
                                            }
                                            if (!mine && !consumed) {
                                                TextButton(onClick = { onOpenGhost(msg) }, enabled = state.downloadingMessageId != msg.id) {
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
                                            AsyncImage(imageModel, "Image attachment", Modifier.fillMaxWidth().heightIn(max = 250.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                                            Spacer(Modifier.height(6.dp))
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Icon(Icons.Default.AttachFile, null, tint = MetallicGold, modifier = Modifier.size(17.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(attachment.fileName, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                                Text("${(attachment.sizeBytes / 1024).coerceAtLeast(1)} KB", color = TextMuted, fontSize = 10.sp)
                                            }
                                        }
                                        val audioSource = when {
                                            localFile != null && attachment.mimeType.startsWith("audio/") -> localFile.absolutePath
                                            attachment.mimeType.startsWith("audio/") && attachment.signedUrl.isNotBlank() -> attachment.signedUrl
                                            else -> null
                                        }
                                        if (audioSource != null) AudioAttachmentPlayer(audioSource)
                                        when {
                                            !mine && attachment.remoteAvailable -> {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    TextButton(onClick = { onDownload(msg, false) }, enabled = state.downloadingMessageId != msg.id) {
                                                        Icon(Icons.Default.Download, null, tint = MetallicGold, modifier = Modifier.size(15.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(if (state.downloadingMessageId == msg.id) "Downloading..." else "Download", color = SoftGold, fontSize = 11.sp)
                                                    }
                                                    if (!conv.isRestricted) {
                                                        TextButton(onClick = { onDownload(msg, true) }, enabled = state.downloadingMessageId != msg.id) {
                                                            Text("Save to phone", color = TextMuted, fontSize = 11.sp)
                                                        }
                                                    }
                                                }
                                            }
                                            localFile != null -> {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text("On this phone", color = TextMuted, fontSize = 10.sp)
                                                    if (!conv.isRestricted) {
                                                        TextButton(onClick = { onDownload(msg, true) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                                            Text("Save to Downloads", color = SoftGold, fontSize = 10.sp)
                                                        }
                                                    }
                                                }
                                            }
                                            !attachment.remoteAvailable -> {
                                                Text("Media unavailable on this device · Ask user to resend", color = SoftGold, fontSize = 11.sp, fontStyle = FontStyle.Italic)
                                            }
                                        }
                                    } else {
                                        Text(msg.body, color = TextPrimary, fontSize = 14.sp)
                                    }
                                }

                                Spacer(Modifier.height(3.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (timeTag.isNotBlank()) Text(timeTag, color = TextMuted.copy(alpha = 0.8f), fontSize = 9.sp)
                                    if (isScheduledPending && msg.scheduledFor != null) Text("Scheduled", color = MetallicGold, fontSize = 9.sp)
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
                                    text = { Text("Reply") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null) },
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
            if (state.peerTyping) {
                item(key = "typing_indicator") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Surface(
                            color = Color(0xCC181B22),
                            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 5.dp),
                            border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.25f))
                        ) {
                            Text(
                                "${conv.title} is typing...",
                                Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                color = SoftGold, fontSize = 12.sp, fontStyle = FontStyle.Italic
                            )
                        }
                    }
                }
            }
        }

        // Composer badges
        if (ghostModeNext || scheduledIso != null) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF141310)).padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (ghostModeNext) Text("Ghost Mode ON for next photo/voice", color = MetallicGold, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                if (scheduledIso != null) {
                    val pretty = runCatching {
                        LocalDateTime.ofInstant(Instant.parse(scheduledIso), ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
                    }.getOrDefault("Scheduled")
                    Text("Scheduled: $pretty", color = SoftGold, fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scheduledIso = null }, contentPadding = PaddingValues(0.dp)) { Text("Clear", color = TextMuted, fontSize = 11.sp) }
                }
            }
        }

        // Polished floating-style chat composer
        if (isRecording) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xF018110B)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Mic, null, tint = DangerRed)
                Text(if (ghostModeNext) "Recording Ghost voice · ${recordSeconds}s" else "Recording voice note · ${recordSeconds}s", color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { stopRecordingVoice(send = false) }) { Text("Cancel", color = TextMuted) }
                Button(onClick = { stopRecordingVoice(send = true) }, colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)) {
                    Text("Send", fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                val target = editing ?: replyTo
                if (target != null) {
                    Surface(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xE615171E),
                        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.28f))
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (editing != null) "Editing message" else "Replying to ${if (target.senderId == state.profile?.id) "yourself" else conv.title}",
                                    color = MetallicGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                                )
                                Text(target.attachment?.fileName ?: target.body, color = TextMuted, fontSize = 12.sp, maxLines = 1)
                            }
                            IconButton(onClick = { editing = null; replyTo = null; draft = "" }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, "Cancel", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                AnimatedVisibility(visible = showComposerTools) {
                    Surface(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xEE14161D),
                        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.24f))
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            ComposerToolChip(Icons.Default.AttachFile, "File", false) { showComposerTools = false; picker.launch("*/*") }
                            ComposerToolChip(Icons.Default.VisibilityOff, "Ghost", ghostModeNext) { ghostModeNext = !ghostModeNext }
                            ComposerToolChip(Icons.Default.Schedule, "Schedule", scheduledIso != null) { showComposerTools = false; showSchedulePicker = true }
                            ComposerToolChip(
                                Icons.Default.Timer,
                                when (state.disappearingSeconds) { 300 -> "5m"; 3600 -> "1h"; 86400 -> "24h"; else -> "Timer" },
                                state.disappearingSeconds != null
                            ) {
                                onExpiry(when (state.disappearingSeconds) { null -> 300; 300 -> 3600; 3600 -> 86400; else -> null })
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        Modifier.weight(1f),
                        shape = RoundedCornerShape(26.dp),
                        color = Color(0xEB151821),
                        border = BorderStroke(1.dp, if (ghostModeNext || scheduledIso != null) MetallicGold.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.12f))
                    ) {
                        Row(Modifier.padding(start = 6.dp, end = 8.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showComposerTools = !showComposerTools },
                                modifier = Modifier.size(38.dp).background(if (showComposerTools) MetallicGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f), CircleShape)
                            ) {
                                Icon(if (showComposerTools) Icons.Default.Close else Icons.Default.Add, "Chat tools", tint = MetallicGold, modifier = Modifier.size(20.dp))
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it.take(4000); onTyping(it.isNotBlank()) },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("Message...", color = TextMuted, fontSize = 14.sp) },
                                maxLines = 4,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                                    focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                    cursorColor = MetallicGold
                                )
                            )
                        }
                    }
                    if (draft.isBlank() && editing == null) {
                        IconButton(
                            enabled = !state.sendingMessage,
                            onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecordingVoice()
                                else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.size(48.dp).background(MetallicGold, CircleShape)
                        ) { Icon(Icons.Default.Mic, "Record voice note", tint = MatteBlack) }
                    } else {
                        IconButton(
                            enabled = (draft.isNotBlank() || editing != null) && !state.sendingMessage,
                            onClick = {
                                val edit = editing; onTyping(false)
                                if (edit != null) onEdit(edit.id, draft) else onSend(draft, replyTo?.id, scheduledIso)
                                draft = ""; editing = null; replyTo = null; scheduledIso = null; showComposerTools = false
                            },
                            modifier = Modifier.size(48.dp).background(MetallicGold, CircleShape)
                        ) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = MatteBlack) }
                    }
                }
            }
        }
    }
    }

    if (showChatMenuSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChatMenuSheet = false },
            containerColor = Color(0xFF14161D),
            contentColor = TextPrimary
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(conv.title, color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
                ChatMenuRow(Icons.Default.Info, "Chat info & media") { showChatMenuSheet = false; onOpenPeerProfile() }
                ChatMenuRow(Icons.Default.Search, "Search messages") { showChatMenuSheet = false; showSearchBar = true }
                ChatMenuRow(
                    Icons.Default.Timer,
                    "Disappearing timer (${when (state.disappearingSeconds) { 300 -> "5m"; 3600 -> "1h"; 86400 -> "24h"; else -> "Off" }})"
                ) {
                    onExpiry(when (state.disappearingSeconds) { null -> 300; 300 -> 3600; 3600 -> 86400; else -> null })
                    showChatMenuSheet = false
                }
                if (!conv.isRestricted) {
                    ChatMenuRow(Icons.Default.Share, "Share chat") {
                        showChatMenuSheet = false
                        shareText(formatMessagesForExport(state.messages), "Share chat with ${conv.title}")
                    }
                }
                ChatMenuRow(Icons.Default.NotificationsOff, if (isMuted) "Unmute notifications" else "Mute notifications") { showChatMenuSheet = false; onToggleMute() }
                ChatMenuRow(Icons.Default.Lock, if (isLocked) "Unlock chat" else "Lock chat with PIN") { showChatMenuSheet = false; onToggleLock() }
                ChatMenuRow(Icons.Default.CleaningServices, "Clear chat") { showChatMenuSheet = false; onClearChat() }
                ChatMenuRow(Icons.Default.Delete, "Delete chat", DangerRed) { showChatMenuSheet = false; onDeleteChat() }
                if (!conv.isGroup && conv.peerId != null) {
                    ChatMenuRow(Icons.Default.Block, "Block user", DangerRed) { showChatMenuSheet = false; onBlockPeer() }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (showSchedulePicker) {
        SchedulePickerDialog("Schedule message", onDismiss = { showSchedulePicker = false }) { iso ->
            scheduledIso = iso; showSchedulePicker = false
        }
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
                    if (mine && within7Days && !target.deletedForEveryone) "Delete for yourself only, or delete for everyone in this chat (within 7 days of sending)."
                    else "This message will be removed from your view of the chat.",
                    color = TextMuted, fontSize = 13.sp
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onDeleteForMe(listOf(target.id)); deleteDialogMsg = null }) { Text("Delete for me", color = SoftGold) }
                    if (mine && within7Days && !target.deletedForEveryone) {
                        TextButton(onClick = { onDeleteForEveryone(target); deleteDialogMsg = null }) { Text("Delete for everyone", color = DangerRed) }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { deleteDialogMsg = null }) { Text("Cancel", color = TextMuted) } }
        )
    }
}

@Composable
private fun ComposerToolChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Box(
            Modifier.size(40.dp).background(if (active) MetallicGold else Color.White.copy(alpha = 0.08f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = if (active) MatteBlack else MetallicGold, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (active) SoftGold else TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChatMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = TextPrimary,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, label, tint = if (tint == TextPrimary) MetallicGold else tint, modifier = Modifier.size(20.dp))
        Text(label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
    if (info == null) return "Tap for chat info"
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
    onCreateMoment: () -> Unit,
    onDelete: (String) -> Unit,
    onMuteUser: (String) -> Unit,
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
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    var replyTarget by remember { mutableStateOf<MomentItem?>(null) }
    var menuMomentId by remember { mutableStateOf<String?>(null) }
    var showMuted by rememberSaveable { mutableStateOf(false) }

    val visibleMoments = remember(state.moments) { state.moments.filterNot { it.isMutedByMe } }
    val mutedMoments = remember(state.moments) { state.moments.filter { it.isMutedByMe } }
    val displayed = if (showMuted) mutedMoments else visibleMoments

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Column {
                        Text(if (showMuted) "Hidden Moments" else "Moments", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (showMuted) "Moments from muted users." else "Recent updates from your circle · 24h", color = TextMuted, fontSize = 13.sp)
                    }
                    if (mutedMoments.isNotEmpty() || showMuted) {
                        TextButton(onClick = { showMuted = !showMuted }) {
                            Text(if (showMuted) "Show recent" else "Hidden (${mutedMoments.size})", color = SoftGold, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (state.uploadingMoment) {
                item {
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Uploading your Moment...", color = SoftGold, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = MetallicGold, trackColor = ObsidianCard)
                        }
                    }
                }
            }
            if (state.statusMessage.isNotBlank()) item { StatusMessage(state.statusMessage) }

            if (displayed.isEmpty()) item {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Timelapse, null, tint = MetallicGold, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(if (showMuted) "No hidden Moments" else "No Moments yet", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(if (showMuted) "Muted users' Moments will appear here." else "Tap the + button below to share a Moment.", color = TextMuted, fontSize = 12.sp)
                    }
                }
            } else items(displayed, key = { it.id }) { moment ->
                LaunchedEffect(moment.id, moment.viewedByMe) {
                    if (moment.userId != state.profile?.id && !moment.viewedByMe) onSeen(moment)
                }
                val isFuture = moment.scheduledFor != null && runCatching { Instant.parse(moment.scheduledFor).isAfter(Instant.now()) }.getOrDefault(false)
                val timeAgo = remember(moment.createdAt) { relativeTimeLabel(moment.createdAt) }
                val photoModel: Any? = when {
                    moment.mediaType != "image" -> null
                    !moment.localCachePath.isNullOrBlank() && File(moment.localCachePath).exists() -> Uri.fromFile(File(moment.localCachePath))
                    moment.mediaUrl.isNotBlank() -> moment.mediaUrl
                    else -> null
                }

                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            UserAvatar(moment.authorAvatarUrl, moment.authorDisplayName.ifBlank { moment.authorUsername }, 38.dp)
                            Column(Modifier.weight(1f)) {
                                Text(moment.authorDisplayName.ifBlank { moment.authorUsername }, color = TextPrimary, fontWeight = FontWeight.Medium)
                                Text(
                                    listOfNotNull("@${moment.authorUsername}", if (isFuture) "Scheduled" else timeAgo.ifBlank { null }).joinToString(" · "),
                                    color = if (isFuture) MetallicGold else TextMuted, fontSize = 11.sp
                                )
                            }
                            Box {
                                IconButton(onClick = { menuMomentId = moment.id }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.MoreVert, "Moment options", tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(expanded = menuMomentId == moment.id, onDismissRequest = { menuMomentId = null }) {
                                    if (moment.userId == state.profile?.id) {
                                        DropdownMenuItem(
                                            text = { Text("Delete Moment", color = DangerRed) },
                                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = DangerRed) },
                                            onClick = { deleteCandidate = moment.id; menuMomentId = null }
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = { Text(if (moment.isMutedByMe) "Unmute @${moment.authorUsername}" else "Mute @${moment.authorUsername}") },
                                            leadingIcon = { Icon(Icons.Default.VolumeOff, null) },
                                            onClick = { onMuteUser(moment.userId); menuMomentId = null }
                                        )
                                    }
                                }
                            }
                        }
                        if (photoModel != null) {
                            AsyncImage(photoModel, "Moment photo", Modifier.fillMaxWidth().heightIn(max = 310.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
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
                                    Icon(Icons.AutoMirrored.Filled.Reply, null, tint = MetallicGold, modifier = Modifier.size(15.dp))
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

        FloatingActionButton(
            onClick = onCreateMoment,
            containerColor = MetallicGold,
            contentColor = MatteBlack,
            shape = CircleShape,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 92.dp)
        ) { Icon(Icons.Default.Add, "Share a Moment") }
    }

    replyTarget?.let { target ->
        MomentReplyDialog(moment = target, onDismiss = { replyTarget = null }, onSendReply = { text -> onReply(target, text); replyTarget = null })
    }
    state.momentCommentsTarget?.let { target ->
        MomentCommentsDialog(
            moment = target, currentUserId = state.profile?.id, comments = state.momentComments, loading = state.loadingMomentComments,
            onDismiss = onCloseComments, onAddComment = { body -> onAddComment(target.id, body) },
            onToggleLike = onToggleCommentLike, onToggleHidden = onToggleCommentHidden, onDeleteComment = onDeleteComment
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
private fun UserAvatar(url: String, label: String, size: Dp) {
    ProfileAvatarCircle(url, label, size)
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
