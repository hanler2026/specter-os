package com.spectreos.social.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import coil.compose.AsyncImage
import com.spectreos.social.BuildConfig
import com.spectreos.social.R
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.MomentEngagementItem
import com.spectreos.social.data.MomentItem
import com.spectreos.social.data.NotificationItem
import com.spectreos.social.data.SupportMessageItem
import com.spectreos.social.ui.theme.*
import java.time.Instant
import java.util.Locale

@Composable
fun DedicatedProfileScreen(
    state: SocialUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateProfile: (String, String, String) -> Unit,
    onUploadPhoto: (ByteArray, String) -> Unit
) {
    val context = LocalContext.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.displayName.orEmpty()) }
    var about by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.about.orEmpty()) }
    var phone by rememberSaveable(state.profile?.id) { mutableStateOf(state.profile?.phoneNumber.orEmpty()) }
    var photoError by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes == null) photoError = "Could not read that image." else { photoError = ""; onUploadPhoto(bytes, mime) }
        }
    }

    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1D150B), Color(0xFF0C0D12), MatteBlack)))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xD90A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Text("Profile", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Settings", tint = MetallicGold) }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            Box(
                Modifier.clip(CircleShape).clickable {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            ) {
                ProfileAvatarCircle(state.profile?.avatarUrl.orEmpty(), state.profile?.displayName ?: "Spectre", 104.dp)
            }
            TextButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Default.PhotoCamera, null, tint = SoftGold, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text("Change profile photo", color = SoftGold, fontSize = 12.sp)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.profile?.displayName ?: "Spectre User", color = TextPrimary, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                Text("@${state.profile?.username ?: "spectre"}", color = MetallicGold, fontSize = 14.sp)
                if (!state.profile?.about.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(state.profile?.about.orEmpty(), color = TextMuted, fontSize = 13.sp)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatGlassCard("Connections", "${state.connections.size}", Modifier.weight(1f))
                StatGlassCard("Chats", "${state.conversations.size}", Modifier.weight(1f))
            }

            if (photoError.isNotBlank()) Text(photoError, color = DangerRed, fontSize = 12.sp)
            if (state.statusMessage.isNotBlank()) {
                Surface(
                    Modifier.fillMaxWidth(), color = MetallicGold.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.25f))
                ) { Text(state.statusMessage, Modifier.padding(12.dp), color = SoftGold, fontSize = 12.sp) }
            }

            if (editing) {
                Surface(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF121318), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Edit profile", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(name, { name = it.take(48) }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(about, { about = it.take(160) }, label = { Text("About") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 3)
                        OutlinedTextField(phone, { phone = it.take(24) }, label = { Text("Phone number (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { editing = false }, modifier = Modifier.weight(1f)) { Text("Cancel", color = TextMuted) }
                            Button(
                                onClick = { onUpdateProfile(name, about, phone); editing = false },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
                            ) { Text("Save", fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { editing = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Icon(Icons.Default.Edit, null, tint = SoftGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Edit profile", color = TextPrimary)
                }
            }

            Button(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
            ) {
                Icon(Icons.Default.Settings, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Settings", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StatGlassCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier, shape = RoundedCornerShape(16.dp),
        color = Color(0xFF111318), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = SoftGold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(label, color = TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
fun SettingsHubScreen(
    state: SocialUiState,
    onBack: () -> Unit,
    onPresenceChanged: (Boolean) -> Unit,
    onReceiptsChanged: (Boolean) -> Unit,
    onChangeUsername: (String) -> Unit,
    onChangeEmail: (String) -> Unit,
    onChangePassword: (String) -> Unit,
    onUnblock: (String) -> Unit,
    onUnarchive: (ConversationItem) -> Unit,
    onSetChatLockPin: (String) -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenSupportChat: () -> Unit,
    onSubmitFeedback: (String) -> Unit,
    onSetDormant: () -> Unit,
    onRequestDeletion: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var activeSection by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler {
        if (activeSection != null) activeSection = null else onBack()
    }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A130A), Color(0xFF0C0D12), MatteBlack)))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { if (activeSection != null) activeSection = null else onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary)
            }
            Text(
                activeSection ?: "Settings",
                color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
            )
        }

        if (activeSection == null) {
            val sections = listOf(
                Triple("Account", "Username, email, password, dormant & delete", Icons.Default.Key),
                Triple("Privacy", "Activity, read receipts, blocked users, Chat Lock", Icons.Default.Lock),
                Triple("Chats", "Archived chats, disappearing defaults", Icons.Default.ChatBubbleOutline),
                Triple("Appearance", "Liquid Glass & Black and Gold styling", Icons.Default.Palette),
                Triple("Notifications", "Message and Moment alerts", Icons.Default.Notifications),
                Triple("Storage and data", "Local media cache, offline Moments", Icons.Default.DataUsage),
                Triple("App updates", "Check for the latest Spectre Social release", Icons.Default.SystemUpdate),
                Triple("About Spectre Social", "Version info, developer & mission", Icons.Default.Info),
                Triple("Help and feedback", "Report an issue, contact Spectre, sign out", Icons.Default.HelpOutline)
            )
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(sections) { (title, subtitle, icon) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { activeSection = title }
                            .padding(horizontal = 20.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Icon(icon, title, tint = TextMuted, modifier = Modifier.size(23.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(subtitle, color = TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.statusMessage.isNotBlank()) {
                    Surface(
                        Modifier.fillMaxWidth(), color = MetallicGold.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.25f))
                    ) { Text(state.statusMessage, Modifier.padding(12.dp), color = SoftGold, fontSize = 12.sp) }
                }
                when (activeSection) {
                    "Account" -> AccountSettingsPage(state, onChangeUsername, onChangeEmail, onChangePassword, onSetDormant, onRequestDeletion)
                    "Privacy" -> PrivacySettingsPage(state, onPresenceChanged, onReceiptsChanged, onUnblock, onSetChatLockPin)
                    "Chats" -> ChatsSettingsPage(state, onUnarchive)
                    "Appearance" -> {
                        Text("Spectre Liquid Glass", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text("Matte Black & Metallic Gold is active across Spectre Social. You can also set custom per-chat themes inside any conversation's info screen.", color = TextMuted, fontSize = 13.sp)
                    }
                    "Notifications" -> {
                        Text("Notification controls", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text("Connection requests, Moment likes, and comments appear in the Notifications screen under People. You can also mute individual chats or Moments from any user's chat info screen.", color = TextMuted, fontSize = 13.sp)
                    }
                    "Storage and data" -> {
                        Text("On-device media storage", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text("Received photos and voice notes stay on your phone after temporary cloud copies are deleted to protect your privacy and save cloud space.", color = TextMuted, fontSize = 13.sp)
                        OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth()) {
                            Text("Clear local media cache", color = SoftGold)
                        }
                    }
                    "App updates" -> {
                        Text("Spectre Social v${BuildConfig.VERSION_NAME}", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text("Signed with your permanent Spectre release key. Updates install directly over your existing app without losing data.", color = TextMuted, fontSize = 13.sp)
                        Button(
                            onClick = onCheckUpdates,
                            enabled = !state.checkingUpdate,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
                        ) { Text(if (state.checkingUpdate) "Checking..." else "Check for updates", fontWeight = FontWeight.SemiBold) }
                    }
                    "About Spectre Social" -> {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Spacer(Modifier.height(8.dp))
                            Image(painterResource(R.drawable.spectre_logo), "Spectre Social", Modifier.size(72.dp))
                            Text("Spectre Social", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", color = MetallicGold, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                                color = Color(0xFF14161D), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Developer", color = SoftGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Spectre Ecosystem · Designed and engineered for Spectre OS and Android.", color = TextPrimary, fontSize = 13.sp)
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                                    Text("Philosophy", color = SoftGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Limitless by Design. Private communication with Ghost Mode, ephemeral cloud media cleanup, and Universal Spectre ID.", color = TextMuted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    "Help and feedback" -> {
                        var fb by remember { mutableStateOf("") }
                        Text("Spectre Support", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text("Chat directly with the Spectre Admin & Support team.", color = TextMuted, fontSize = 12.sp)
                        Button(
                            onClick = onOpenSupportChat,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
                        ) { Text("Open Spectre Support Chat", fontWeight = FontWeight.SemiBold) }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        Text("Quick bug report", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        OutlinedTextField(
                            value = fb, onValueChange = { fb = it.take(500) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Describe an issue or suggestion...", color = TextMuted) },
                            minLines = 3
                        )
                        OutlinedButton(
                            onClick = { onSubmitFeedback(fb); fb = "" },
                            enabled = fb.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Send bug report", color = SoftGold) }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.4f))) {
                            Text("Sign out", color = DangerRed)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSettingsPage(
    state: SocialUiState,
    onChangeUsername: (String) -> Unit,
    onChangeEmail: (String) -> Unit,
    onChangePassword: (String) -> Unit,
    onSetDormant: () -> Unit,
    onRequestDeletion: (String) -> Unit
) {
    var nextUser by remember { mutableStateOf(state.profile?.username.orEmpty()) }
    var nextEmail by remember { mutableStateOf("") }
    var nextPass by remember { mutableStateOf("") }
    var showDormant by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    OutlinedTextField(
        nextUser,
        { raw -> nextUser = raw.trim().removePrefix("@").lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(24) },
        label = { Text("Username") }, leadingIcon = { Text("@", color = MetallicGold) }, modifier = Modifier.fillMaxWidth(), singleLine = true
    )
    OutlinedButton(onClick = { onChangeUsername(nextUser) }, modifier = Modifier.fillMaxWidth()) { Text("Update username", color = SoftGold) }

    OutlinedTextField(nextEmail, { nextEmail = it }, label = { Text("New email address") }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
    OutlinedButton(onClick = { onChangeEmail(nextEmail); nextEmail = "" }, enabled = nextEmail.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Update email", color = TextPrimary) }

    OutlinedTextField(nextPass, { nextPass = it }, label = { Text("New password (min 8 chars)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
    OutlinedButton(onClick = { onChangePassword(nextPass); nextPass = "" }, enabled = nextPass.length >= 8, modifier = Modifier.fillMaxWidth()) { Text("Update password", color = TextPrimary) }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    OutlinedButton(onClick = { showDormant = true }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.35f))) {
        Text("Set Account Dormant", color = SoftGold)
    }
    OutlinedButton(onClick = { showDelete = true }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.45f))) {
        Text("Request Account Deletion", color = DangerRed)
    }

    if (showDormant) {
        AlertDialog(
            onDismissRequest = { showDormant = false },
            title = { Text("Set account dormant?") },
            text = { Text("Your profile will immediately disappear for other users. When you sign back in and tap Activate Account, it will reactivate within 1 hour.") },
            confirmButton = { TextButton(onClick = { onSetDormant(); showDormant = false }) { Text("Go Dormant", color = MetallicGold) } },
            dismissButton = { TextButton(onClick = { showDormant = false }) { Text("Cancel") } }
        )
    }
    if (showDelete) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Request account deletion?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your account will be hidden immediately and queued for removal by a Spectre administrator.")
                    OutlinedTextField(reason, { reason = it.take(200) }, label = { Text("Optional reason") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { onRequestDeletion(reason); showDelete = false }) { Text("Request Deletion", color = DangerRed) } },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PrivacySettingsPage(
    state: SocialUiState,
    onPresenceChanged: (Boolean) -> Unit,
    onReceiptsChanged: (Boolean) -> Unit,
    onUnblock: (String) -> Unit,
    onSetChatLockPin: (String) -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Read & Moment view receipts", color = TextPrimary, fontWeight = FontWeight.Medium)
            Text("Hide seen markers and Moment viewer counts.", color = TextMuted, fontSize = 11.sp)
        }
        Switch(checked = state.readReceiptsVisible, onCheckedChange = onReceiptsChanged)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Activity status", color = TextPrimary, fontWeight = FontWeight.Medium)
            Text("Show online and last seen status.", color = TextMuted, fontSize = 11.sp)
        }
        Switch(checked = state.presenceVisible, onCheckedChange = onPresenceChanged)
    }
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("Chat Lock PIN", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    OutlinedTextField(
        pinInput, { pinInput = it.filter(Char::isDigit).take(6) },
        label = { Text(if (state.hasChatLockPin) "Change 4-6 digit PIN" else "Set 4-6 digit PIN") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(), singleLine = true
    )
    OutlinedButton(
        onClick = { onSetChatLockPin(pinInput); pinInput = "" },
        enabled = pinInput.length >= 4,
        modifier = Modifier.fillMaxWidth()
    ) { Text("Save Chat Lock PIN", color = SoftGold) }

    if (state.blockedUsers.isNotEmpty()) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Text("Blocked accounts (${state.blockedUsers.size})", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        state.blockedUsers.forEach { u ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("@${u.username}", color = TextPrimary, modifier = Modifier.weight(1f))
                TextButton(onClick = { onUnblock(u.id) }) { Text("Unblock", color = MetallicGold) }
            }
        }
    }
}

@Composable
private fun ChatsSettingsPage(state: SocialUiState, onUnarchive: (ConversationItem) -> Unit) {
    val archived = state.conversations.filter { it.isArchived }
    Text("Archived chats (${archived.size})", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    if (archived.isEmpty()) {
        Text("No archived conversations.", color = TextMuted, fontSize = 13.sp)
    } else {
        archived.forEach { conv ->
            Surface(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                color = Color(0xFF14161B), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(conv.title, color = TextPrimary, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    TextButton(onClick = { onUnarchive(conv) }) { Text("Unarchive", color = MetallicGold) }
                }
            }
        }
    }
}

@Composable
fun NotificationsScreen(
    notifications: List<NotificationItem>,
    availableUpdateVersion: String?,
    onBack: () -> Unit,
    onTapUpdateBanner: () -> Unit,
    onTapNotification: (NotificationItem) -> Unit
) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A130A), Color(0xFF0C0D12), MatteBlack)))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Text("Notifications", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!availableUpdateVersion.isNullOrBlank()) {
                item(key = "update_banner") {
                    Surface(
                        Modifier.fillMaxWidth().clickable(onClick = onTapUpdateBanner),
                        shape = RoundedCornerShape(16.dp),
                        color = MetallicGold.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.45f))
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.SystemUpdate, null, tint = MetallicGold)
                            Column(Modifier.weight(1f)) {
                                Text("Spectre Social v$availableUpdateVersion available", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Tap to download and install the latest update.", color = TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            if (notifications.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.NotificationsNone, null, tint = MetallicGold, modifier = Modifier.size(38.dp))
                            Text("No notifications yet", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("Connection requests, Moment likes, comments, and updates appear here.", color = TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                items(notifications, key = { it.id }) { item ->
                    Surface(
                        Modifier.fillMaxWidth().clickable { onTapNotification(item) },
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xCC14161D),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                    ) {
                        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            ProfileAvatarCircle(item.actorAvatarUrl, item.actorUsername, 42.dp)
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(item.body, color = TextMuted, fontSize = 12.sp, maxLines = 2)
                                Text(relativeTimeLabel(item.createdAt), color = SoftGold, fontSize = 10.sp)
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MomentActivityScreen(
    moment: MomentItem,
    engagement: List<MomentEngagementItem>,
    loading: Boolean,
    onBack: () -> Unit,
    onOpenComments: () -> Unit
) {
    BackHandler(onBack = onBack)
    val likers = remember(engagement) { engagement.filter { it.liked } }
    val viewers = remember(engagement) { engagement.filter { it.viewed } }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A130A), Color(0xFF0C0D12), MatteBlack)))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Text("Moment Activity", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (moment.allowComments) {
                TextButton(onClick = onOpenComments) { Text("Comments (${moment.commentCount})", color = SoftGold, fontSize = 12.sp) }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Surface(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    color = Color(0xCC14161D), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.2f))
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (moment.mediaType == "image" && moment.mediaUrl.isNotBlank()) {
                            AsyncImage(moment.mediaUrl, "Moment photo", Modifier.fillMaxWidth().heightIn(max = 210.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                        }
                        if (moment.contentText.isNotBlank()) Text(moment.contentText, color = TextPrimary, fontSize = 14.sp)
                        Text("${moment.likeCount} likes · ${moment.viewCount} views · ${moment.commentCount} comments", color = SoftGold, fontSize = 12.sp)
                    }
                }
            }
            if (loading) {
                item { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = MetallicGold) } }
            } else {
                item { Text("LIKED BY (${likers.size})", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold) }
                if (likers.isEmpty()) item { Text("No likes yet.", color = TextMuted, fontSize = 12.sp) }
                else items(likers, key = { "like-${it.userId}" }) { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ProfileAvatarCircle(p.avatarUrl, p.displayName.ifBlank { p.username }, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(p.displayName.ifBlank { p.username }, color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text("@${p.username}", color = SoftGold, fontSize = 11.sp)
                        }
                        Icon(Icons.Default.Favorite, null, tint = DangerRed, modifier = Modifier.size(18.dp))
                    }
                }
                item { Spacer(Modifier.height(6.dp)); Text("VIEWED BY (${viewers.size})", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold) }
                if (viewers.isEmpty()) item { Text("No visible views yet.", color = TextMuted, fontSize = 12.sp) }
                else items(viewers, key = { "view-${it.userId}" }) { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ProfileAvatarCircle(p.avatarUrl, p.displayName.ifBlank { p.username }, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(p.displayName.ifBlank { p.username }, color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text("@${p.username}", color = TextMuted, fontSize = 11.sp)
                        }
                        Text(if (p.liked) "Viewed & Liked" else "Viewed", color = if (p.liked) MetallicGold else TextMuted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun SupportChatScreen(
    messages: List<SupportMessageItem>,
    onBack: () -> Unit,
    onSend: (String) -> Unit
) {
    BackHandler(onBack = onBack)
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A130A), Color(0xFF0C0D12), MatteBlack))).imePadding()) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Column {
                Text("Spectre Support", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("Direct line to the Spectre Admin team", color = SoftGold, fontSize = 11.sp)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (messages.isEmpty()) {
                item {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Color(0xCC14161D)) {
                        Text("Need help or want to report an issue? Write a message below and a Spectre Admin will reply directly here.", Modifier.padding(16.dp), color = TextMuted, fontSize = 13.sp)
                    }
                }
            }
            items(messages, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromAdmin) Arrangement.Start else Arrangement.End) {
                    Surface(
                        color = if (m.fromAdmin) Color(0xCC191D26) else MetallicGold.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, if (m.fromAdmin) Color.White.copy(alpha = 0.1f) else MetallicGold.copy(alpha = 0.35f)),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (m.fromAdmin) "Spectre Support" else "You", color = SoftGold, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text(m.body, color = TextPrimary, fontSize = 13.sp)
                            Text(relativeTimeLabel(m.createdAt), color = TextMuted, fontSize = 9.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft, onValueChange = { draft = it.take(1500) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Write to Spectre Support...", color = TextMuted) },
                maxLines = 3
            )
            Button(
                onClick = { if (draft.isNotBlank()) { onSend(draft); draft = "" } },
                enabled = draft.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
            ) { Text("Send", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
fun ProfileAvatarCircle(url: String, label: String, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(MetallicGold.copy(alpha = .32f), ObsidianCard))),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNotBlank()) AsyncImage(url, "$label avatar", Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Text(label.trim().removePrefix("@").take(1).uppercase().ifBlank { "S" }, color = SoftGold, fontWeight = FontWeight.Bold, fontSize = (size.value * .38f).sp)
    }
}

fun relativeTimeLabel(iso: String): String {
    val t = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val secs = (Instant.now().epochSecond - t.epochSecond).coerceAtLeast(0)
    return when {
        secs < 60 -> "Just now"
        secs < 3600 -> "${secs / 60}m ago"
        secs < 86400 -> "${secs / 3600}h ago"
        else -> "${secs / 86400}d ago"
    }
}
