package com.spectreos.social.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spectreos.social.R
import com.spectreos.social.data.AppUpdateInfo
import com.spectreos.social.data.MomentCommentItem
import com.spectreos.social.data.MomentItem
import com.spectreos.social.ui.theme.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun MomentCommentsDialog(
    moment: MomentItem,
    currentUserId: String?,
    comments: List<MomentCommentItem>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onAddComment: (String) -> Unit,
    onToggleLike: (MomentCommentItem) -> Unit,
    onToggleHidden: (MomentCommentItem) -> Unit,
    onDeleteComment: (MomentCommentItem) -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val isMomentOwner = moment.userId == currentUserId

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121318),
        titleContentColor = TextPrimary,
        title = {
            Column {
                Text("Comments", fontWeight = FontWeight.SemiBold)
                Text(
                    if (moment.commentsVisibility == "private") "Private comments (visible to author only)"
                    else "Public comments",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    loading -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MetallicGold)
                    }
                    comments.isEmpty() -> Text("No comments yet.", color = TextMuted, fontSize = 13.sp)
                    else -> LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(comments, key = { it.id }) { c ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1A1C22),
                                border = BorderStroke(1.dp, if (c.isHiddenFromPublic) MetallicGold.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                            ) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("@${c.authorUsername}", color = SoftGold, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                        if (c.isHiddenFromPublic) {
                                            Text("Hidden from public", color = MetallicGold, fontSize = 10.sp)
                                        }
                                    }
                                    Text(c.body, color = TextPrimary, fontSize = 13.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(onClick = { onToggleLike(c) }, modifier = Modifier.size(28.dp)) {
                                            Icon(
                                                if (c.likedByMe) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                "Like comment",
                                                tint = if (c.likedByMe) DangerRed else TextMuted,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Text("${c.likeCount}", color = TextMuted, fontSize = 11.sp)
                                        Spacer(Modifier.weight(1f))
                                        if (isMomentOwner) {
                                            IconButton(onClick = { onToggleHidden(c) }, modifier = Modifier.size(28.dp)) {
                                                Icon(
                                                    if (c.isHiddenFromPublic) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                                    if (c.isHiddenFromPublic) "Show publicly" else "Hide from public",
                                                    tint = SoftGold,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        if (isMomentOwner || c.authorId == currentUserId) {
                                            IconButton(onClick = { onDeleteComment(c) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.Delete, "Delete comment", tint = DangerRed, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (moment.allowComments) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it.take(500) },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Write a comment...", color = TextMuted, fontSize = 12.sp) },
                            singleLine = true
                        )
                        IconButton(
                            onClick = {
                                if (draft.isNotBlank()) {
                                    onAddComment(draft)
                                    draft = ""
                                }
                            },
                            enabled = draft.isNotBlank()
                        ) {
                            Icon(Icons.Default.Send, "Post comment", tint = if (draft.isNotBlank()) MetallicGold else TextMuted)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = MetallicGold) }
        }
    )
}

@Composable
fun MomentReplyDialog(
    moment: MomentItem,
    onDismiss: () -> Unit,
    onSendReply: (String) -> Unit
) {
    var reply by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121318),
        titleContentColor = TextPrimary,
        title = { Text("Reply to @${moment.authorUsername}", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your reply will be delivered privately to @${moment.authorUsername}'s chat inbox.", color = TextMuted, fontSize = 12.sp)
                OutlinedTextField(
                    value = reply,
                    onValueChange = { reply = it.take(1000) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Write your reply...", color = TextMuted) },
                    minLines = 2,
                    maxLines = 4
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (reply.isNotBlank()) onSendReply(reply) },
                enabled = reply.isNotBlank()
            ) { Text("Send to inbox", color = MetallicGold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
        }
    )
}

@Composable
fun DormantAccountScreen(
    state: SocialUiState,
    onActivate: () -> Unit,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit
) {
    val reactivateAt = state.profile?.reactivateAt
    val formattedTarget = remember(reactivateAt) {
        reactivateAt?.let {
            runCatching {
                LocalDateTime.ofInstant(Instant.parse(it), ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH:mm · MMM d"))
            }.getOrNull()
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(MatteBlack)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(painterResource(R.drawable.spectre_logo), "Spectre Social", Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text("Account is Dormant", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            if (formattedTarget != null) {
                "Reactivation is scheduled. Your Spectre ID will become active automatically at $formattedTarget (within 1 hour)."
            } else {
                "Your profile is currently hidden and unavailable to other Spectre Social users. Tap Activate Account to schedule reactivation within 1 hour."
            },
            color = TextMuted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        if (state.statusMessage.isNotBlank()) {
            Surface(
                color = MetallicGold.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.28f))
            ) {
                Text(state.statusMessage, Modifier.padding(12.dp), color = SoftGold, fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
        if (formattedTarget == null) {
            Button(
                onClick = onActivate,
                enabled = !state.loading,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
            ) {
                Text("Activate Account", fontWeight = FontWeight.SemiBold)
            }
        } else {
            Button(
                onClick = onRefresh,
                enabled = !state.loading,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
            ) {
                Text("Check Activation Status", fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onSignOut,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f))
        ) {
            Text("Sign out", color = TextMuted)
        }
    }
}

@Composable
fun UpdateDialog(
    info: AppUpdateInfo,
    progress: Int?,
    onDownloadAndInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        containerColor = Color(0xFF121318),
        icon = { Icon(Icons.Default.SystemUpdate, null, tint = MetallicGold) },
        title = {
            Text(
                if (info.hasUpdate) "Spectre Social ${info.latestVersion} available" else "Spectre Social is up to date",
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Installed version: ${info.currentVersion}", color = TextMuted, fontSize = 12.sp)
                Text(info.releaseNotes.take(400), color = TextPrimary, fontSize = 13.sp)
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { (progress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = MetallicGold,
                        trackColor = ObsidianCard
                    )
                    Text("Downloading update: $progress%", color = SoftGold, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            if (info.hasUpdate && progress == null) {
                Button(
                    onClick = onDownloadAndInstall,
                    colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
                ) { Text("Download & Update", fontWeight = FontWeight.SemiBold) }
            }
        },
        dismissButton = {
            if (progress == null) {
                TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) }
            }
        }
    )
}
