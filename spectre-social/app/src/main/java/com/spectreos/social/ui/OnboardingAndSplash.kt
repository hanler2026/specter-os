package com.spectreos.social.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spectreos.social.R
import com.spectreos.social.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun SpectreSplashOverlay(onFinished: () -> Unit) {
    var phase by remember { mutableIntStateOf(0) }
    val scale by animateFloatAsState(
        targetValue = if (phase == 0) 0.78f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "splash_scale"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = when (phase) {
            0 -> 0f
            1 -> 1f
            else -> 0f
        },
        animationSpec = tween(durationMillis = 420),
        label = "splash_alpha"
    )
    val infinite = rememberInfiniteTransition(label = "halo")
    val haloScale by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "halo_scale"
    )

    LaunchedEffect(Unit) {
        phase = 1
        delay(1250)
        phase = 2
        delay(360)
        onFinished()
    }

    Box(
        Modifier
            .fillMaxSize()
            .alpha(contentAlpha.coerceIn(0f, 1f))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF2B1D0A), Color(0xFF100E0C), MatteBlack),
                    radius = 900f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(180.dp)
                .scale(haloScale)
                .background(
                    Brush.radialGradient(listOf(MetallicGold.copy(alpha = 0.24f), Color.Transparent)),
                    CircleShape
                )
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.scale(scale)
        ) {
            Image(painterResource(R.drawable.spectre_logo), "Spectre Social", Modifier.size(104.dp))
            Spacer(Modifier.height(18.dp))
            Text("SPECTRE SOCIAL", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            Spacer(Modifier.height(6.dp))
            Text("LIMITLESS BY DESIGN", color = MetallicGold.copy(alpha = 0.85f), fontSize = 11.sp, letterSpacing = 3.sp)
        }
    }
}

@Composable
fun SpectreWelcomeScreen(
    onCreateAccount: () -> Unit,
    onSignIn: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF24180B), Color(0xFF0E0F14), Color(0xFF07080B))
                )
            )
            .padding(horizontal = 24.dp, vertical = 32.dp)
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(Modifier.height(12.dp))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(110.dp)
                        .background(Brush.radialGradient(listOf(MetallicGold.copy(alpha = 0.28f), Color.Transparent)), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Image(painterResource(R.drawable.spectre_logo), "Spectre Social", Modifier.size(84.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Welcome to Spectre Social", color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Private messaging, ephemeral Ghost Mode media, and 24-hour Moments built for the Spectre ecosystem.",
                    color = TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center
                )
            }

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WelcomeHighlight(Icons.Default.VisibilityOff, "Ghost Mode & Zero-Clutter Media", "View-once photos and voice notes vanish automatically after opening.")
                WelcomeHighlight(Icons.Default.Timelapse, "Private Moments", "Share photos, comments, and inbox replies with your chosen circle.")
                WelcomeHighlight(Icons.Default.Shield, "Universal Spectre ID", "One secure identity across Spectre Social and Spectre OS.")
            }

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onCreateAccount,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MetallicGold, contentColor = MatteBlack)
                ) {
                    Text("Get Started · Create Spectre ID", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                OutlinedButton(
                    onClick = onSignIn,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.35f))
                ) {
                    Text("I already have an account · Sign in", color = SoftGold, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, null, tint = MetallicGold, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Protected by Spectre Auth", color = TextMuted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun WelcomeHighlight(icon: ImageVector, title: String, desc: String) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xCC14161D),
        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.18f))
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(MetallicGold.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, title, tint = MetallicGold, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(desc, color = TextMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun ForgotPasswordDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, (Boolean, String) -> Unit) -> Unit
) {
    var identifier by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var succeeded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF14161D),
        title = { Text("Reset password", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Enter your Spectre username or email address and we will send a password reset link.", color = TextMuted, fontSize = 13.sp)
                OutlinedTextField(
                    value = identifier,
                    onValueChange = { identifier = it; feedback = "" },
                    label = { Text("Username or email") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (feedback.isNotBlank()) {
                    Text(feedback, color = if (succeeded) Color(0xFF8EE3A1) else DangerRed, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            if (!succeeded) {
                TextButton(
                    enabled = !working && identifier.isNotBlank(),
                    onClick = {
                        working = true
                        onSubmit(identifier) { ok, msg ->
                            working = false
                            succeeded = ok
                            feedback = msg
                        }
                    }
                ) { Text(if (working) "Sending..." else "Send reset link", color = MetallicGold) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (succeeded) "Done" else "Cancel", color = TextMuted) }
        }
    )
}
