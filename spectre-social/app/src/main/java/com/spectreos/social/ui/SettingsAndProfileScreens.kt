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
import com.spectreos.social.data.AppPrefs
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.LocalMediaEntry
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
    onUpdatePrivacy: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit,
    onChangeUsername: (String) -> Unit,
    onRequestEmailChange: (String, String, (Boolean, String) -> Unit) -> Unit,
    onChangePasswordVerified: (String, String, (Boolean, String) -> Unit) -> Unit,
    onUnblock: (String) -> Unit,
    onUnarchive: (ConversationItem) -> Unit,
    onSetChatLockPin: (String) -> Unit,
    onUpdatePrefs: ((AppPrefs) -> AppPrefs) -> Unit,
    onRefreshMedia: () -> Unit,
    onDeleteMediaFile: (String) -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenSupportChat: () -> Unit,
    onSubmitFeedback: (String) -> Unit,
    onSetDormant: () -> Unit,
    onRequestDeletion: (String) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var activeSection by rememberSaveable { mutableStateOf<String?>(null) }
    val isLight = state.appPrefs.isLightMode
    val bgBrush = if (isLight) Brush.verticalGradient(listOf(IvoryBg, Color(0xFFEDE7DA)))
    else Brush.verticalGradient(listOf(Color(0xFF21170B), Color(0xFF0D0F16), MatteBlack))
    val cardColor = if (isLight) PearlSurface else Color(0xCC141720)
    val mainText = if (isLight) InkPrimary else TextPrimary
    val mutedText = if (isLight) InkMuted else TextMuted
    val goldText = if (isLight) DeepGold else SoftGold

    BackHandler {
        if (activeSection != null) activeSection = null else onBack()
    }

    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            onUpdatePrefs { it.copy(globalChatWallpaper = uri.toString()) }
        }
    }

    Column(Modifier.fillMaxSize().background(bgBrush)) {
        Row(
            Modifier.fillMaxWidth().background(if (isLight) PearlSurface.copy(alpha = 0.9f) else Color(0xD9090B10)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { if (activeSection != null) activeSection = null else onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = mainText)
            }
            Text(activeSection ?: "Spectre Control", color = mainText, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }

        if (activeSection == null) {
            val bentoTiles = listOf(
                Triple("Account & Security", "Username, password, email, deletion", Icons.Default.Shield),
                Triple("Privacy Vault", "4 independent visibility controls", Icons.Default.VisibilityOff),
                Triple("Appearance", if (isLight) "Light Pearl · Wallpapers" else "Obsidian Dark · Wallpapers", Icons.Default.Palette),
                Triple("Notifications", "Tones, sounds & alert filters", Icons.Default.NotificationsActive),
                Triple("Storage & Data", "Auto-download matrix & cleaner", Icons.Default.SdStorage),
                Triple("Chats & Archive", "Archived chats & defaults", Icons.Default.Forum),
                Triple("Updates", "v${BuildConfig.VERSION_NAME} · Signed channel", Icons.Default.SystemUpdate),
                Triple("About & FAQ", "Changelog, developer & FAQ", Icons.Default.AutoAwesome),
                Triple("Support & Help", "Live Spectre Support & feedback", Icons.Default.SupportAgent)
            )
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Surface(
                        Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = cardColor,
                        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.35f))
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ProfileAvatarCircle(state.profile?.avatarUrl.orEmpty(), state.profile?.displayName ?: "Spectre", 52.dp)
                            Column(Modifier.weight(1f)) {
                                Text(state.profile?.displayName ?: "Spectre User", color = mainText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text("@${state.profile?.username ?: "spectre"} · Universal Spectre ID", color = goldText, fontSize = 12.sp)
                            }
                        }
                    }
                }
                items(bentoTiles.chunked(2)) { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        pair.forEach { (title, sub, icon) ->
                            Surface(
                                Modifier.weight(1f).clickable {
                                    if (title == "Storage & Data") onRefreshMedia()
                                    activeSection = title
                                },
                                shape = RoundedCornerShape(20.dp),
                                color = cardColor,
                                border = BorderStroke(1.dp, if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.09f))
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(38.dp).background(MetallicGold.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                                        Icon(icon, title, tint = if (isLight) DeepGold else MetallicGold, modifier = Modifier.size(20.dp))
                                    }
                                    Text(title, color = mainText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(sub, color = mutedText, fontSize = 11.sp, maxLines = 2)
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                item {
                    OutlinedButton(
                        onClick = onSignOut, modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.4f))
                    ) { Text("Sign out of Spectre Social", color = DangerRed, fontWeight = FontWeight.Medium) }
                }
            }
        } else {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.statusMessage.isNotBlank()) {
                    Surface(
                        Modifier.fillMaxWidth(), color = MetallicGold.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.28f))
                    ) { Text(state.statusMessage, Modifier.padding(12.dp), color = goldText, fontSize = 12.sp) }
                }
                when (activeSection) {
                    "Account & Security" -> AccountSettingsPage(
                        state, mainText, mutedText, goldText,
                        onChangeUsername, onRequestEmailChange, onChangePasswordVerified,
                        onOpenDeletionGuide = { activeSection = "Dormant & Account Deletion" }
                    )
                    "Dormant & Account Deletion" -> AccountDeletionGuidePage(mainText, mutedText, goldText, onSetDormant, onRequestDeletion)
                    "Privacy Vault" -> PrivacySettingsPage(state, mainText, mutedText, goldText, onUpdatePrivacy, onUnblock, onSetChatLockPin)
                    "Appearance" -> AppearanceSettingsPage(
                        prefs = state.appPrefs, mainText = mainText, mutedText = mutedText, goldText = goldText,
                        onUpdatePrefs = onUpdatePrefs,
                        onPickWallpaper = { wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    )
                    "Notifications" -> NotificationsSettingsPage(state.appPrefs, mainText, mutedText, goldText, onUpdatePrefs)
                    "Storage & Data" -> StorageSettingsPage(state.appPrefs, state.localMediaFiles, mainText, mutedText, goldText, onUpdatePrefs, onDeleteMediaFile, onClearCache)
                    "Chats & Archive" -> ChatsSettingsPage(state, onUnarchive)
                    "Updates" -> UpdatesSettingsPage(state, mainText, mutedText, goldText, onCheckUpdates)
                    "About & FAQ" -> AboutAndFaqPage(mainText, mutedText, goldText)
                    "Support & Help" -> {
                        var fb by remember { mutableStateOf("") }
                        Text("Spectre Support", color = mainText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Chat directly with the Spectre Admin & Support team and receive live replies.", color = mutedText, fontSize = 12.sp)
                        Button(
                            onClick = onOpenSupportChat,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
                        ) { Text("Open Spectre Support Chat", fontWeight = FontWeight.SemiBold) }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        Text("Quick bug report or feedback", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        OutlinedTextField(
                            value = fb, onValueChange = { fb = it.take(500) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Describe an issue or suggestion...", color = mutedText) },
                            minLines = 3
                        )
                        OutlinedButton(onClick = { onSubmitFeedback(fb); fb = "" }, enabled = fb.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                            Text("Send feedback", color = goldText)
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
    mainText: Color,
    mutedText: Color,
    goldText: Color,
    onChangeUsername: (String) -> Unit,
    onRequestEmailChange: (String, String, (Boolean, String) -> Unit) -> Unit,
    onChangePasswordVerified: (String, String, (Boolean, String) -> Unit) -> Unit,
    onOpenDeletionGuide: () -> Unit
) {
    var nextUser by remember { mutableStateOf(state.profile?.username.orEmpty()) }
    var oldPass by remember { mutableStateOf("") }
    var newPass by remember { mutableStateOf("") }
    var confirmPass by remember { mutableStateOf("") }
    var passMsg by remember { mutableStateOf("") }
    var showEmailFlow by remember { mutableStateOf(false) }

    Text("Username (14-day lock policy)", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Text("Usernames can only be changed once every 14 days to protect your identity.", color = mutedText, fontSize = 11.sp)
    OutlinedTextField(
        nextUser,
        { raw -> nextUser = raw.trim().removePrefix("@").lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(24) },
        label = { Text("Username") }, leadingIcon = { Text("@", color = MetallicGold) }, modifier = Modifier.fillMaxWidth(), singleLine = true
    )
    OutlinedButton(onClick = { onChangeUsername(nextUser) }, modifier = Modifier.fillMaxWidth()) { Text("Update username", color = goldText) }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("Change password", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    OutlinedTextField(oldPass, { oldPass = it; passMsg = "" }, label = { Text("Current password") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
    OutlinedTextField(newPass, { newPass = it; passMsg = "" }, label = { Text("New password (min 8 chars)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
    OutlinedTextField(confirmPass, { confirmPass = it; passMsg = "" }, label = { Text("Confirm new password") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
    if (passMsg.isNotBlank()) Text(passMsg, color = if (passMsg.contains("success", true)) Color(0xFF5EE89A) else DangerRed, fontSize = 12.sp)
    OutlinedButton(
        onClick = {
            if (newPass != confirmPass) passMsg = "New passwords do not match."
            else onChangePasswordVerified(oldPass, newPass) { ok, msg ->
                passMsg = msg
                if (ok) { oldPass = ""; newPass = ""; confirmPass = "" }
            }
        },
        enabled = oldPass.isNotBlank() && newPass.length >= 8,
        modifier = Modifier.fillMaxWidth()
    ) { Text("Verify & Update Password", color = mainText) }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("Email address (Admin-approved)", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Text("For security, email changes require your current password and Spectre Admin approval.", color = mutedText, fontSize = 11.sp)
    OutlinedButton(onClick = { showEmailFlow = true }, modifier = Modifier.fillMaxWidth()) { Text("Request Email Change", color = goldText) }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    OutlinedButton(
        onClick = onOpenDeletionGuide, modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.45f))
    ) { Text("Dormant Mode & Account Deletion", color = DangerRed) }

    if (showEmailFlow) {
        var curPwd by remember { mutableStateOf("") }
        var targetEmail by remember { mutableStateOf("") }
        var flowMsg by remember { mutableStateOf("") }
        var done by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showEmailFlow = false },
            containerColor = Color(0xFF14161D),
            title = { Text("Request Email Change", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Step 1: Confirm your current password.\nStep 2: Enter your new email address.\nA Spectre Admin will review and approve your request.", color = TextMuted, fontSize = 12.sp)
                    OutlinedTextField(curPwd, { curPwd = it; flowMsg = "" }, label = { Text("Current password") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(targetEmail, { targetEmail = it; flowMsg = "" }, label = { Text("New email address") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (flowMsg.isNotBlank()) Text(flowMsg, color = if (done) Color(0xFF5EE89A) else DangerRed, fontSize = 12.sp)
                }
            },
            confirmButton = {
                if (!done) {
                    TextButton(
                        enabled = curPwd.isNotBlank() && targetEmail.contains("@"),
                        onClick = {
                            onRequestEmailChange(curPwd, targetEmail) { ok, msg -> done = ok; flowMsg = msg }
                        }
                    ) { Text("Submit Request", color = MetallicGold) }
                }
            },
            dismissButton = { TextButton(onClick = { showEmailFlow = false }) { Text(if (done) "Done" else "Cancel", color = TextMuted) } }
        )
    }
}

@Composable
private fun AccountDeletionGuidePage(
    mainText: Color,
    mutedText: Color,
    goldText: Color,
    onSetDormant: () -> Unit,
    onRequestDeletion: (String) -> Unit
) {
    var reason by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MetallicGold.copy(alpha = 0.08f), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.3f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Option 1: Set Account Dormant (Reversible)", color = goldText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("• Your profile immediately becomes hidden and unavailable to everyone.\n• Your chats, connections, and Spectre ID are safely preserved.\n• When you log back in and tap Activate Account, your account returns within 1 hour.", color = mutedText, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onSetDormant, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
            ) { Text("Set Account Dormant", fontWeight = FontWeight.SemiBold) }
        }
    }

    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = DangerRed.copy(alpha = 0.08f), border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.35f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Option 2: Permanent Account Deletion", color = DangerRed, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("• You will permanently lose your Spectre ID, username, all conversations, Moments, and connections.\n• Your account is hidden immediately and queued for permanent removal by a Spectre Super Admin.\n• Once deleted, nothing can be recovered.", color = mutedText, fontSize = 12.sp)
            OutlinedTextField(reason, { reason = it.take(200) }, label = { Text("Optional reason") }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(
                onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, DangerRed)
            ) { Text("Request Permanent Deletion", color = DangerRed, fontWeight = FontWeight.Bold) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Confirm permanent deletion request?") },
            text = { Text("You will lose everything associated with your Spectre ID once finalized by an admin.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onRequestDeletion(reason) }) { Text("Confirm Deletion", color = DangerRed) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PrivacySettingsPage(
    state: SocialUiState,
    mainText: Color,
    mutedText: Color,
    goldText: Color,
    onUpdatePrivacy: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit,
    onUnblock: (String) -> Unit,
    onSetChatLockPin: (String) -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    val p = state.profile
    Text("Independent visibility controls", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    PrivacySwitchRow("Online / Activity status", "Hide or show only your live 'Online now' indicator.", p?.showOnlineStatus ?: true, mainText, mutedText) {
        onUpdatePrivacy(it, null, null, null)
    }
    PrivacySwitchRow("Last seen time", "Hide or show only your 'Last seen' timestamp.", p?.showLastSeen ?: true, mainText, mutedText) {
        onUpdatePrivacy(null, it, null, null)
    }
    PrivacySwitchRow("Chat read receipts", "Hide or show only 'Seen' receipts in chats.", p?.showChatReadReceipts ?: true, mainText, mutedText) {
        onUpdatePrivacy(null, null, it, null)
    }
    PrivacySwitchRow("Moment view receipts", "Hide or show only your views on other people's Moments.", p?.showMomentViews ?: true, mainText, mutedText) {
        onUpdatePrivacy(null, null, null, it)
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("Chat Lock PIN", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    OutlinedTextField(
        pinInput, { pinInput = it.filter(Char::isDigit).take(6) },
        label = { Text(if (state.hasChatLockPin) "Change 4-6 digit PIN" else "Set 4-6 digit PIN") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(), singleLine = true
    )
    OutlinedButton(onClick = { onSetChatLockPin(pinInput); pinInput = "" }, enabled = pinInput.length >= 4, modifier = Modifier.fillMaxWidth()) {
        Text("Save Chat Lock PIN", color = goldText)
    }

    if (state.blockedUsers.isNotEmpty()) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Text("Blocked accounts (${state.blockedUsers.size})", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        state.blockedUsers.forEach { u ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("@${u.username}", color = mainText, modifier = Modifier.weight(1f))
                TextButton(onClick = { onUnblock(u.id) }) { Text("Unblock", color = MetallicGold) }
            }
        }
    }
}

@Composable
private fun PrivacySwitchRow(title: String, sub: String, checked: Boolean, mainText: Color, mutedText: Color, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = mainText, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Text(sub, color = mutedText, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun AppearanceSettingsPage(
    prefs: AppPrefs,
    mainText: Color,
    mutedText: Color,
    goldText: Color,
    onUpdatePrefs: ((AppPrefs) -> AppPrefs) -> Unit,
    onPickWallpaper: () -> Unit
) {
    Text("App Theme Mode", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterChip(
            selected = !prefs.isLightMode,
            onClick = { onUpdatePrefs { it.copy(isLightMode = false) } },
            label = { Text("Obsidian Dark") },
            modifier = Modifier.weight(1f)
        )
        FilterChip(
            selected = prefs.isLightMode,
            onClick = { onUpdatePrefs { it.copy(isLightMode = true) } },
            label = { Text("Ivory Light") },
            modifier = Modifier.weight(1f)
        )
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("Default Theme for All Chats", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Text("Applies to every chat unless you set a custom theme inside a specific chat.", color = mutedText, fontSize = 11.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("obsidian" to "Obsidian", "gold" to "Amber", "midnight" to "Midnight", "onyx" to "Onyx").forEach { (id, label) ->
            FilterChip(
                selected = prefs.globalChatTheme == id,
                onClick = { onUpdatePrefs { it.copy(globalChatTheme = id) } },
                label = { Text(label, fontSize = 11.sp) }
            )
        }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("Global Chat Wallpaper", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onPickWallpaper, modifier = Modifier.weight(1f)) { Text("Choose Photo Wallpaper", color = goldText, fontSize = 12.sp) }
        if (prefs.globalChatWallpaper.isNotBlank()) {
            OutlinedButton(onClick = { onUpdatePrefs { it.copy(globalChatWallpaper = "") } }) { Text("Clear", color = DangerRed, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun NotificationsSettingsPage(
    prefs: AppPrefs,
    mainText: Color,
    mutedText: Color,
    goldText: Color,
    onUpdatePrefs: ((AppPrefs) -> AppPrefs) -> Unit
) {
    PrivacySwitchRow("Message alerts", "Show system notifications for incoming messages.", prefs.notifMessages, mainText, mutedText) { onUpdatePrefs { p -> p.copy(notifMessages = it) } }
    PrivacySwitchRow("In-app sounds", "Play subtle sounds when sending and receiving messages.", prefs.notifSounds, mainText, mutedText) { onUpdatePrefs { p -> p.copy(notifSounds = it) } }
    PrivacySwitchRow("Vibration", "Vibrate on incoming messages and requests.", prefs.notifVibrate, mainText, mutedText) { onUpdatePrefs { p -> p.copy(notifVibrate = it) } }
    PrivacySwitchRow("Moment likes & comments", "Notify when someone reacts to your Moments.", prefs.notifMoments, mainText, mutedText) { onUpdatePrefs { p -> p.copy(notifMoments = it) } }
    PrivacySwitchRow("Connection requests", "Notify when someone adds or accepts you.", prefs.notifRequests, mainText, mutedText) { onUpdatePrefs { p -> p.copy(notifRequests = it) } }
    Spacer(Modifier.height(4.dp))
    Text("Notification tone", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Chime", "Pulse", "Silent").forEach { tone ->
            FilterChip(selected = prefs.notifTone == tone, onClick = { onUpdatePrefs { it.copy(notifTone = tone) } }, label = { Text(tone) })
        }
    }
}

@Composable
private fun StorageSettingsPage(
    prefs: AppPrefs,
    files: List<LocalMediaEntry>,
    mainText: Color,
    mutedText: Color,
    goldText: Color,
    onUpdatePrefs: ((AppPrefs) -> AppPrefs) -> Unit,
    onDeleteFile: (String) -> Unit,
    onClearCache: () -> Unit
) {
    Text("Auto-download over Mobile Data", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = prefs.mobileImages, onClick = { onUpdatePrefs { it.copy(mobileImages = !it.mobileImages) } }, label = { Text("Images", fontSize = 11.sp) })
        FilterChip(selected = prefs.mobileAudio, onClick = { onUpdatePrefs { it.copy(mobileAudio = !it.mobileAudio) } }, label = { Text("Audio", fontSize = 11.sp) })
        FilterChip(selected = prefs.mobileDocs, onClick = { onUpdatePrefs { it.copy(mobileDocs = !it.mobileDocs) } }, label = { Text("Docs", fontSize = 11.sp) })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onUpdatePrefs { it.copy(mobileImages = true, mobileAudio = true, mobileDocs = true) } }) { Text("Select All", color = goldText, fontSize = 11.sp) }
        TextButton(onClick = { onUpdatePrefs { it.copy(mobileImages = false, mobileAudio = false, mobileDocs = false) } }) { Text("Disable All", color = mutedText, fontSize = 11.sp) }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("Auto-download over Wi-Fi", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = prefs.wifiImages, onClick = { onUpdatePrefs { it.copy(wifiImages = !it.wifiImages) } }, label = { Text("Images", fontSize = 11.sp) })
        FilterChip(selected = prefs.wifiAudio, onClick = { onUpdatePrefs { it.copy(wifiAudio = !it.wifiAudio) } }, label = { Text("Audio", fontSize = 11.sp) })
        FilterChip(selected = prefs.wifiDocs, onClick = { onUpdatePrefs { it.copy(wifiDocs = !it.wifiDocs) } }, label = { Text("Docs", fontSize = 11.sp) })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onUpdatePrefs { it.copy(wifiImages = true, wifiAudio = true, wifiDocs = true) } }) { Text("Select All", color = goldText, fontSize = 11.sp) }
        TextButton(onClick = { onUpdatePrefs { it.copy(wifiImages = false, wifiAudio = false, wifiDocs = false) } }) { Text("Disable All", color = mutedText, fontSize = 11.sp) }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    PrivacySwitchRow("HD media quality", "Off = Data Saver compression. On = Full HD uploads & downloads.", prefs.hdMediaQuality, mainText, mutedText) {
        onUpdatePrefs { p -> p.copy(hdMediaQuality = it) }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    val totalKb = (files.sumOf { it.sizeBytes } / 1024).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Storage Manager (${files.size} files · $totalKb KB)", color = goldText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        if (files.isNotEmpty()) TextButton(onClick = onClearCache) { Text("Clear all", color = DangerRed, fontSize = 11.sp) }
    }
    if (files.isEmpty()) Text("No local media files stored on this device.", color = mutedText, fontSize = 12.sp)
    else files.take(25).forEach { f ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.name, color = mainText, fontSize = 12.sp, maxLines = 1)
                Text("${(f.sizeBytes / 1024).coerceAtLeast(1)} KB", color = mutedText, fontSize = 10.sp)
            }
            IconButton(onClick = { onDeleteFile(f.path) }) { Icon(Icons.Default.Delete, "Delete file", tint = DangerRed, modifier = Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun UpdatesSettingsPage(state: SocialUiState, mainText: Color, mutedText: Color, goldText: Color, onCheckUpdates: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MetallicGold.copy(alpha = 0.08f), border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.3f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Spectre Social v${BuildConfig.VERSION_NAME}", color = mainText, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Build ${BuildConfig.VERSION_CODE} · Stable Channel · Verified Permanent Release Key", color = goldText, fontSize = 11.sp)
            Text("Updates download directly in-app and preserve all your chats, settings, and local media.", color = mutedText, fontSize = 12.sp)
        }
    }
    Button(
        onClick = onCheckUpdates,
        enabled = !state.checkingUpdate,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
    ) { Text(if (state.checkingUpdate) "Checking Spectre Releases..." else "Check for Updates Now", fontWeight = FontWeight.Bold) }
}

@Composable
private fun AboutAndFaqPage(mainText: Color, mutedText: Color, goldText: Color) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.spectre_logo), "Spectre Social", Modifier.size(72.dp))
        Text("Spectre Social", color = mainText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) · Limitless by Design", color = goldText, fontSize = 12.sp)
    }
    Spacer(Modifier.height(4.dp))
    Text("RELEASE CHANGELOG", color = goldText, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
    Text("• v1.6.0: Original Bento Control Hub, Light & Dark modes, Global Chat Wallpapers, 14-day username lock, Admin-gated email changes, 4 independent privacy toggles, Auto-download matrix, Storage Manager.\n• v1.5.0: Chats header search, clickable notifications, Moment Activity screen, sounds & system alerts, Spectre Support chat.\n• v1.4.0: Animated Splash, first-time Welcome screen, Forgot Password, system Back navigation, Chat tools drawer.\n• v1.3.0: Floating glass nav, Chat Lock PIN, Restricted Chat, Groups, Moments crop & camera.", color = mutedText, fontSize = 12.sp)

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    Text("FREQUENTLY ASKED QUESTIONS", color = goldText, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
    val faqs = listOf(
        "What is Ghost Mode?" to "Ghost Mode sends view-once photos and voice notes. Once opened and closed by the recipient, they vanish from both the phone and cloud storage.",
        "Why is there a 14-day username limit?" to "To prevent impersonation and keep Spectre IDs trustworthy, usernames can be changed once every 14 days.",
        "What happens when I set my account Dormant?" to "Your profile disappears from other users immediately. When you log back in and tap Activate Account, it reactivates within 1 hour with all data intact.",
        "How does cloud media cleanup work?" to "Photos and voice notes are stored in the cloud only until downloaded to your device, then deleted from the cloud automatically."
    )
    faqs.forEach { (q, a) ->
        var open by remember { mutableStateOf(false) }
        Surface(
            Modifier.fillMaxWidth().clickable { open = !open },
            shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = 0.04f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(q, color = mainText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (open) Text(a, color = mutedText, fontSize = 12.sp)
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
    state: SocialUiState,
    onDraft: (String) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onSend: () -> Unit
) {
    BackHandler(onBack = onBack)
    val messages = state.supportMessages
    val draft = state.supportDraft
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) list.scrollToItem(messages.lastIndex)
    }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A130A), Color(0xFF0C0D12), MatteBlack))).imePadding()) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Column {
                Text("Spectre Support", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("Messages with the team", color = SoftGold, fontSize = 11.sp)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRefresh, enabled = !state.supportLoading && !state.supportSending) {
                Icon(Icons.Default.Refresh, "Refresh support", tint = MetallicGold)
            }
        }
        if (state.supportLoading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MetallicGold)
        state.supportError?.let { Text(it, Modifier.padding(12.dp), color = SoftGold) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                value = draft, onValueChange = onDraft, enabled = !state.supportSending,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Write to Spectre Support...", color = TextMuted) },
                maxLines = 3
            )
            Button(
                onClick = onSend,
                enabled = draft.isNotBlank() && !state.supportSending && !state.supportLoading,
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
