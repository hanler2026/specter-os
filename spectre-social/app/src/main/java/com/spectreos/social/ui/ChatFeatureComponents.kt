package com.spectreos.social.ui

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.spectreos.social.ui.theme.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun GhostModeViewerDialog(
    active: ActiveGhostMedia,
    onClose: () -> Unit
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xF5050608))
                .padding(20.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.VisibilityOff, null, tint = MetallicGold, modifier = Modifier.size(20.dp))
                    Column {
                        Text("Ghost Mode", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Disappears permanently when closed", color = TextMuted, fontSize = 11.sp)
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.08f), CircleShape)
                ) {
                    Icon(Icons.Default.Close, "Close Ghost Mode", tint = TextPrimary)
                }
            }

            Box(Modifier.align(Alignment.Center).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (active.mimeType.startsWith("image/")) {
                    AsyncImage(
                        model = Uri.fromFile(active.tempFile),
                        contentDescription = "Ghost Mode photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 520.dp)
                            .clip(RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Fit
                    )
                } else if (active.mimeType.startsWith("audio/")) {
                    GhostAudioPlayer(active.tempFile.absolutePath, onFinished = onClose)
                } else {
                    Text("Unsupported Ghost Mode media", color = TextMuted)
                }
            }

            Button(
                onClick = onClose,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
            ) {
                Text("Close and destroy", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun GhostAudioPlayer(filePath: String, onFinished: () -> Unit) {
    val player = remember(filePath) { MediaPlayer() }
    var ready by remember(filePath) { mutableStateOf(false) }
    var playing by remember(filePath) { mutableStateOf(false) }
    var failed by remember(filePath) { mutableStateOf(false) }

    DisposableEffect(player, filePath) {
        player.setOnPreparedListener {
            ready = true
            runCatching { player.start(); playing = true }
        }
        player.setOnCompletionListener {
            playing = false
            onFinished()
        }
        player.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
        runCatching { player.setDataSource(filePath); player.prepareAsync() }.onFailure { failed = true }
        onDispose { runCatching { player.release() } }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF141519),
        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconButton(
                onClick = {
                    runCatching {
                        if (playing) player.pause() else player.start()
                        playing = !playing
                    }
                },
                enabled = ready && !failed,
                modifier = Modifier.size(64.dp).background(MetallicGold.copy(alpha = 0.18f), CircleShape)
            ) {
                Icon(
                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    "Play Ghost Voice Note",
                    tint = MetallicGold,
                    modifier = Modifier.size(34.dp)
                )
            }
            Text(
                when {
                    failed -> "Could not play Ghost voice note"
                    playing -> "Listening to Ghost voice note..."
                    ready -> "Tap to play Ghost voice note"
                    else -> "Preparing voice note..."
                },
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text("This voice note will be deleted once finished or closed.", color = TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
fun SchedulePickerDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var customHours by remember { mutableIntStateOf(1) }
    var customMinutes by remember { mutableIntStateOf(0) }
    val formatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm") }

    val presets = remember {
        val now = Instant.now()
        val tomorrowNine = LocalDateTime.now().plusDays(1).withHour(9).withMinute(0).withSecond(0)
            .atZone(ZoneId.systemDefault()).toInstant()
        listOf(
            "In 15 minutes" to now.plusSeconds(15 * 60),
            "In 1 hour" to now.plusSeconds(3600),
            "In 3 hours" to now.plusSeconds(3 * 3600),
            "Tomorrow 09:00" to tomorrowNine
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121318),
        titleContentColor = TextPrimary,
        textContentColor = TextMuted,
        icon = { Icon(Icons.Default.Schedule, null, tint = MetallicGold) },
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quick schedule", color = SoftGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                presets.forEach { (label, instant) ->
                    val pretty = LocalDateTime.ofInstant(instant, ZoneId.systemDefault()).format(formatter)
                    OutlinedButton(
                        onClick = { onConfirm(instant.toString()) },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.25f))
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, color = TextPrimary, fontSize = 12.sp)
                            Text(pretty, color = TextMuted, fontSize = 11.sp)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Custom delay: ${customHours}h ${customMinutes}m", color = SoftGold, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { customHours = (customHours + 1).coerceAtMost(72) }, modifier = Modifier.weight(1f)) {
                        Text("+1h", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { customMinutes = (customMinutes + 15) % 60 }, modifier = Modifier.weight(1f)) {
                        Text("+15m", color = TextPrimary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            val totalSecs = (customHours * 3600L + customMinutes * 60L).coerceAtLeast(300L)
                            onConfirm(Instant.now().plusSeconds(totalSecs).toString())
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Set", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
        }
    )
}
