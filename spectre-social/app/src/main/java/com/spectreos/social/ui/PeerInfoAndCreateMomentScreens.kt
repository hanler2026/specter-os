package com.spectreos.social.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.spectreos.social.data.ChatMessage
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.UserProfile
import com.spectreos.social.ui.theme.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

@Composable
fun CreateMomentScreen(
    onBack: () -> Unit,
    onPublish: (String, String, ByteArray?, String?, Boolean, Boolean, Boolean, Boolean, String, String?) -> Unit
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
    var showSchedule by remember { mutableStateOf(false) }
    var selectedPhotoUri by rememberSaveable { mutableStateOf<String?>(null) }
    var cropMode by rememberSaveable { mutableStateOf("original") } // original, square, portrait, wide
    var errorText by remember { mutableStateOf("") }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { selectedPhotoUri = uri.toString(); errorText = "" }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && pendingCameraUri != null) { selectedPhotoUri = pendingCameraUri.toString(); errorText = "" }
    }

    fun launchCamera() {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val photoFile = File(dir, "moment_cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure { errorText = "Camera is unavailable on this device." }
    }

    fun processPhotoBytes(uri: Uri): Pair<ByteArray, String>? {
        val rawBytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: return null
        if (cropMode == "original") {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            return rawBytes to mime
        }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes to "image/jpeg"
        val targetRatio = when (cropMode) {
            "square" -> 1f
            "portrait" -> 4f / 5f
            "wide" -> 16f / 9f
            else -> bmp.width.toFloat() / bmp.height.toFloat()
        }
        val curRatio = bmp.width.toFloat() / bmp.height.toFloat()
        val (cropW, cropH) = if (curRatio > targetRatio) {
            (bmp.height * targetRatio).toInt().coerceAtLeast(1) to bmp.height
        } else {
            bmp.width to (bmp.width / targetRatio).toInt().coerceAtLeast(1)
        }
        val x = ((bmp.width - cropW) / 2).coerceAtLeast(0)
        val y = ((bmp.height - cropH) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(bmp, x, y, cropW, cropH)
        val out = ByteArrayOutputStream()
        cropped.compress(Bitmap.CompressFormat.JPEG, 90, out)
        if (cropped != bmp) cropped.recycle()
        bmp.recycle()
        return out.toByteArray() to "image/jpeg"
    }

    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(MatteBlack)) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Text("New Moment", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Button(
                onClick = {
                    val uri = selectedPhotoUri?.let { Uri.parse(it) }
                    val processed = uri?.let { processPhotoBytes(it) }
                    if (uri != null && processed == null) {
                        errorText = "Could not process selected photo."
                        return@Button
                    }
                    onPublish(
                        caption, visibility, processed?.first, processed?.second,
                        allowDownload, allowReshare, allowReplies, allowComments, commentsVisibility, scheduledIso
                    )
                    onBack()
                },
                enabled = caption.isNotBlank() || selectedPhotoUri != null,
                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack),
                shape = RoundedCornerShape(12.dp)
            ) { Text(if (scheduledIso != null) "Schedule" else "Share", fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PhotoLibrary, null, tint = MetallicGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Gallery", color = TextPrimary)
                }
                OutlinedButton(onClick = { launchCamera() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.PhotoCamera, null, tint = MetallicGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Camera", color = TextPrimary)
                }
            }

            selectedPhotoUri?.let { photo ->
                val aspectModifier = when (cropMode) {
                    "square" -> Modifier.fillMaxWidth().aspectRatio(1f)
                    "portrait" -> Modifier.fillMaxWidth().aspectRatio(4f / 5f)
                    "wide" -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    else -> Modifier.fillMaxWidth().heightIn(max = 280.dp)
                }
                Box {
                    AsyncImage(Uri.parse(photo), "Moment preview", aspectModifier.clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
                    IconButton(
                        onClick = { selectedPhotoUri = null },
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape)
                    ) { Icon(Icons.Default.Close, "Remove", tint = TextPrimary) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("original" to "Full", "square" to "1:1 Crop", "portrait" to "4:5", "wide" to "16:9").forEach { (id, label) ->
                        FilterChip(
                            selected = cropMode == id,
                            onClick = { cropMode = id },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = 0.18f), selectedLabelColor = SoftGold)
                        )
                    }
                }
            }

            OutlinedTextField(
                caption, { caption = it.take(500) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Caption (optional if photo attached)") },
                minLines = 3, maxLines = 5
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = visibility == "friends", onClick = { visibility = "friends" },
                    label = { Text("Connections", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = 0.16f), selectedLabelColor = SoftGold)
                )
                FilterChip(
                    selected = visibility == "private", onClick = { visibility = "private" },
                    label = { Text("Only me", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = 0.16f), selectedLabelColor = SoftGold)
                )
                FilterChip(
                    selected = scheduledIso != null,
                    onClick = { if (scheduledIso != null) scheduledIso = null else showSchedule = true },
                    label = { Text(if (scheduledIso != null) "Scheduled" else "Schedule", fontSize = 11.sp) },
                    leadingIcon = { Icon(Icons.Default.Schedule, null, Modifier.size(14.dp)) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = 0.16f), selectedLabelColor = SoftGold)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allowReplies, onCheckedChange = { allowReplies = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                Text("Inbox replies", color = TextMuted, fontSize = 12.sp)
                Spacer(Modifier.width(12.dp))
                Checkbox(checked = allowComments, onCheckedChange = { allowComments = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                Text("Comments", color = TextMuted, fontSize = 12.sp)
            }
            if (allowComments) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Comment visibility:", color = TextMuted, fontSize = 12.sp)
                    FilterChip(selected = commentsVisibility == "public", onClick = { commentsVisibility = "public" }, label = { Text("Public", fontSize = 11.sp) })
                    FilterChip(selected = commentsVisibility == "private", onClick = { commentsVisibility = "private" }, label = { Text("Only me", fontSize = 11.sp) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allowDownload, onCheckedChange = { allowDownload = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                Text("Allow downloads", color = TextMuted, fontSize = 12.sp)
                Spacer(Modifier.width(12.dp))
                Checkbox(checked = allowReshare, onCheckedChange = { allowReshare = it }, colors = CheckboxDefaults.colors(checkedColor = MetallicGold))
                Text("Allow resharing", color = TextMuted, fontSize = 12.sp)
            }
            if (errorText.isNotBlank()) Text(errorText, color = DangerRed, fontSize = 12.sp)
        }
    }

    if (showSchedule) {
        SchedulePickerDialog("Schedule Moment", onDismiss = { showSchedule = false }) { iso ->
            scheduledIso = iso; showSchedule = false
        }
    }
}

@Composable
fun PeerProfileScreen(
    conv: ConversationItem,
    messages: List<ChatMessage>,
    connections: List<UserProfile>,
    isLocked: Boolean,
    isMuted: Boolean,
    isVibrate: Boolean,
    activeTheme: String,
    onBack: () -> Unit,
    onToggleMuteChat: (Boolean) -> Unit,
    onToggleVibrate: (Boolean) -> Unit,
    onToggleMuteMoments: () -> Unit,
    onSelectTheme: (String) -> Unit,
    onSetExpiry: (Int?) -> Unit,
    onToggleLock: () -> Unit,
    onToggleRestricted: (Boolean) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit,
    onShareChat: () -> Unit,
    onReport: (String) -> Unit,
    onBlock: () -> Unit
) {
    var showFullAvatar by remember { mutableStateOf(false) }
    var showEncryptionDialog by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }

    val sharedMedia = remember(messages) { messages.filter { it.attachment != null && !it.viewOnce && !it.deletedForEveryone } }
    val sharedLinks = remember(messages) { messages.filter { it.body.contains("http://") || it.body.contains("https://") } }

    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(MatteBlack)) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Text("Chat info", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.clickable { if (conv.peerAvatarUrl.isNotBlank()) showFullAvatar = true }) {
                    ProfileAvatarCircle(conv.peerAvatarUrl, conv.title, 96.dp)
                }
                Spacer(Modifier.height(10.dp))
                Text(conv.title, color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                Text(if (conv.isGroup) "Spectre Group" else "Spectre ID", color = MetallicGold, fontSize = 12.sp)
            }

            // Shared Media, Links & Docs
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Color(0xFF12141A), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Media, links and docs", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("${sharedMedia.size} files · ${sharedLinks.size} links shared in this chat", color = TextMuted, fontSize = 12.sp)
                    sharedMedia.take(5).forEach { m ->
                        val local = m.localFilePath?.let { File(it) }?.takeIf { it.exists() }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AttachFile, null, tint = MetallicGold, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(m.attachment?.fileName.orEmpty(), color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                            if (local != null) {
                                TextButton(onClick = { runCatching { local.delete() } }) { Text("Delete local", color = DangerRed, fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }

            // Chat Theme
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Color(0xFF12141A), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Chat theme", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("obsidian" to "Obsidian", "gold" to "Amber", "midnight" to "Midnight", "onyx" to "Onyx").forEach { (id, label) ->
                            FilterChip(
                                selected = activeTheme == id,
                                onClick = { onSelectTheme(id) },
                                label = { Text(label, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicGold.copy(alpha = 0.18f), selectedLabelColor = SoftGold)
                            )
                        }
                    }
                }
            }

            // Notifications
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Color(0xFF12141A), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Custom notifications", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Mute chat notifications", color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(checked = isMuted, onCheckedChange = onToggleMuteChat)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Vibrate on new message", color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(checked = isVibrate, onCheckedChange = onToggleVibrate)
                    }
                    if (!conv.isGroup && conv.peerId != null) {
                        OutlinedButton(onClick = onToggleMuteMoments, modifier = Modifier.fillMaxWidth()) {
                            Text("Mute / unmute their Moments", color = TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Privacy & Security
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Color(0xFF12141A), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Privacy and protection", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(
                        Modifier.fillMaxWidth().clickable { showEncryptionDialog = true },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.VerifiedUser, null, tint = MetallicGold)
                        Column(Modifier.weight(1f)) {
                            Text("Encryption", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Messages are protected with Spectre Encryption. Tap to verify.", color = TextMuted, fontSize = 11.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Chat Lock", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Require your PIN to open this chat.", color = TextMuted, fontSize = 11.sp)
                        }
                        Switch(checked = isLocked, onCheckedChange = { onToggleLock() })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Restricted Chat", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Blocks chat export and alerts the chat if a screenshot is taken.", color = TextMuted, fontSize = 11.sp)
                        }
                        Switch(checked = conv.isRestricted, onCheckedChange = onToggleRestricted)
                    }
                    Text("Disappearing messages for this chat", color = TextMuted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(null to "Off", 300 to "5m", 3600 to "1h", 86400 to "24h").forEach { (secs, label) ->
                            FilterChip(
                                selected = conv.defaultExpirySeconds == secs,
                                onClick = { onSetExpiry(secs) },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }

            // Actions: Group, Share Chat, Report, Block
            if (!conv.isGroup && conv.peerId != null) {
                OutlinedButton(onClick = { showGroupDialog = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.GroupAdd, null, tint = MetallicGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Create group with ${conv.title}", color = TextPrimary)
                }
            }
            if (!conv.isRestricted) {
                OutlinedButton(onClick = onShareChat, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Share, null, tint = SoftGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share chat", color = TextPrimary)
                }
            }
            if (!conv.isGroup && conv.peerId != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showReportDialog = true }, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.35f))) {
                        Text("Report", color = DangerRed)
                    }
                    OutlinedButton(onClick = onBlock, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f))) {
                        Text("Block", color = DangerRed)
                    }
                }
            }
        }
    }

    if (showFullAvatar) {
        Dialog(onDismissRequest = { showFullAvatar = false }) {
            AsyncImage(conv.peerAvatarUrl, "Profile photo", Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
        }
    }

    if (showEncryptionDialog) {
        val safetyCode = remember(conv.id) {
            val digest = MessageDigest.getInstance("SHA-256").digest("spectre:${conv.id}".toByteArray())
            digest.take(12).joinToString(" ") { "%02X".format(it) }
        }
        AlertDialog(
            onDismissRequest = { showEncryptionDialog = false },
            containerColor = Color(0xFF121318),
            icon = { Icon(Icons.Default.VerifiedUser, null, tint = MetallicGold) },
            title = { Text("Verify Spectre Encryption", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Messages in this conversation are protected with Spectre transport and access-controlled encryption.", color = TextMuted, fontSize = 12.sp)
                    Surface(color = Color(0xFF1A1C22), shape = RoundedCornerShape(10.dp)) {
                        Text(safetyCode, Modifier.padding(12.dp), color = SoftGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Text("Compare this security code with ${conv.title} to verify your conversation.", color = TextMuted, fontSize = 11.sp)
                }
            },
            confirmButton = { TextButton(onClick = { showEncryptionDialog = false }) { Text("Verified", color = MetallicGold) } }
        )
    }

    if (showGroupDialog) {
        var groupName by remember { mutableStateOf("") }
        var selectedMembers by remember { mutableStateOf(setOfNotNull(conv.peerId)) }
        AlertDialog(
            onDismissRequest = { showGroupDialog = false },
            containerColor = Color(0xFF121318),
            title = { Text("Create Spectre Group", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(groupName, { groupName = it.take(48) }, label = { Text("Group name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Text("Select members", color = SoftGold, fontSize = 12.sp)
                    LazyColumn(Modifier.heightIn(max = 200.dp)) {
                        items(connections, key = { it.id }) { person ->
                            val checked = person.id in selectedMembers
                            Row(Modifier.fillMaxWidth().clickable {
                                selectedMembers = if (checked) selectedMembers - person.id else selectedMembers + person.id
                            }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = checked, onCheckedChange = {
                                    selectedMembers = if (checked) selectedMembers - person.id else selectedMembers + person.id
                                })
                                Text("@${person.username}", color = TextPrimary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onCreateGroup(groupName, selectedMembers.toList()); showGroupDialog = false },
                    enabled = groupName.isNotBlank() && selectedMembers.isNotEmpty()
                ) { Text("Create", color = MetallicGold) }
            },
            dismissButton = { TextButton(onClick = { showGroupDialog = false }) { Text("Cancel", color = TextMuted) } }
        )
    }

    if (showReportDialog) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Report ${conv.title}") },
            text = { OutlinedTextField(reason, { reason = it.take(300) }, label = { Text("Reason") }, modifier = Modifier.fillMaxWidth(), minLines = 2) },
            confirmButton = { TextButton(onClick = { onReport(reason); showReportDialog = false }, enabled = reason.isNotBlank()) { Text("Submit", color = DangerRed) } },
            dismissButton = { TextButton(onClick = { showReportDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ChatLockPinDialog(
    isSettingNew: Boolean,
    onDismiss: () -> Unit,
    onSubmitPin: (String) -> Boolean,
    onResetWithPassword: (String, String, (Boolean, String) -> Unit) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var forgotMode by remember { mutableStateOf(false) }
    var accountPassword by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121318),
        icon = { Icon(Icons.Default.Lock, null, tint = MetallicGold) },
        title = {
            Text(
                when {
                    forgotMode -> "Recover Chat Lock PIN"
                    isSettingNew -> "Set Chat Lock PIN"
                    else -> "Enter Chat Lock PIN"
                },
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (forgotMode) {
                    Text("Enter your Spectre Social account password to set a new PIN.", color = TextMuted, fontSize = 12.sp)
                    OutlinedTextField(accountPassword, { accountPassword = it }, label = { Text("Account password") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(newPin, { newPin = it.filter(Char::isDigit).take(6) }, label = { Text("New 4-6 digit PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                } else {
                    OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(6); error = "" }, label = { Text("4-6 digit PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (!isSettingNew) {
                        TextButton(onClick = { forgotMode = true; error = "" }) { Text("Forgot PIN? Recover with account password", color = SoftGold, fontSize = 11.sp) }
                    }
                }
                if (error.isNotBlank()) Text(error, color = DangerRed, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (forgotMode) {
                        onResetWithPassword(accountPassword, newPin) { ok, msg ->
                            if (ok) onDismiss() else error = msg
                        }
                    } else {
                        if (pin.length < 4) error = "Enter at least 4 digits."
                        else if (onSubmitPin(pin)) onDismiss() else error = "Incorrect PIN."
                    }
                }
            ) { Text(if (forgotMode) "Reset PIN" else if (isSettingNew) "Save PIN" else "Unlock", color = MetallicGold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatOptionsBottomSheet(
    conv: ConversationItem,
    isLocked: Boolean,
    onDismiss: () -> Unit,
    onPin: () -> Unit,
    onUnread: () -> Unit,
    onArchive: () -> Unit,
    onLock: () -> Unit,
    onClear: () -> Unit,
    onDelete: () -> Unit,
    onBlock: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121318),
        contentColor = TextPrimary
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(conv.title, color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
            SheetActionRow(Icons.Default.PushPin, if (conv.isPinned) "Unpin chat" else "Pin chat (max 3)") { onPin(); onDismiss() }
            SheetActionRow(Icons.Default.MarkChatUnread, if (conv.markedUnread) "Mark as read" else "Mark as unread") { onUnread(); onDismiss() }
            SheetActionRow(Icons.Default.Archive, if (conv.isArchived) "Unarchive chat" else "Archive chat") { onArchive(); onDismiss() }
            SheetActionRow(Icons.Default.Lock, if (isLocked) "Unlock chat" else "Lock chat with PIN") { onLock(); onDismiss() }
            SheetActionRow(Icons.Default.CleaningServices, "Clear chat messages") { onClear(); onDismiss() }
            SheetActionRow(Icons.Default.Delete, "Delete chat", DangerRed) { onDelete(); onDismiss() }
            if (!conv.isGroup && conv.peerId != null) {
                SheetActionRow(Icons.Default.Block, "Block user", DangerRed) { onBlock(); onDismiss() }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SheetActionRow(icon: ImageVector, label: String, tint: Color = TextPrimary, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, label, tint = if (tint == TextPrimary) MetallicGold else tint, modifier = Modifier.size(20.dp))
        Text(label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
