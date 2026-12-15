package com.spectreos.social

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.ui.SocialUiState
import com.spectreos.social.ui.SpectreSocialViewModel
import com.spectreos.social.ui.theme.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#050608")
        window.navigationBarColor = Color.parseColor("#050608")
        setContent {
            SpectreSocialTheme {
                SpectreSocialApp()
            }
        }
    }
}

@Composable
fun SpectreSocialApp(vm: SpectreSocialViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var showSplash by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableIntStateOf(0) }

    if (showSplash) {
        SpectreSplashScreen(onFinished = { showSplash = false })
        return
    }

    if (!state.signedIn) {
        AuthScreen(state = state, onSignIn = vm::signIn, onSignUp = vm::signUp)
        return
    }

    val activeConv = state.activeConversation
    if (activeConv != null) {
        ChatThreadScreen(
            conv = activeConv,
            state = state,
            onBack = vm::closeConversation,
            onRefresh = { vm.refreshMessages(activeConv.id) },
            onSelectExpiry = vm::setDisappearing,
            onSend = vm::sendMessage
        )
        return
    }

    Scaffold(
        containerColor = MatteBlack,
        topBar = {
            Surface(color = ObsidianSurface, tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Image(
                            painter = painterResource(id = R.drawable.spectre_logo),
                            contentDescription = "Spectre Social",
                            modifier = Modifier.size(32.dp)
                        )
                        Column {
                            Text("SPECTRE SOCIAL", color = MetallicGold, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 15.sp)
                            Text("LIMITLESS BY DESIGN", color = TextMuted, fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                    }
                    state.profile?.let {
                        Text("@${it.username}", color = SoftGold, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = ObsidianSurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0; vm.refreshAll() },
                    icon = { Icon(Icons.Default.ChatBubbleOutline, contentDescription = "Chats") },
                    label = { Text("Chats") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1; vm.refreshAll() },
                    icon = { Icon(Icons.Default.Timelapse, contentDescription = "Moments") },
                    label = { Text("Moments") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Call, contentDescription = "Calls") },
                    label = { Text("Calls") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3; vm.refreshAll() },
                    icon = { Icon(Icons.Default.Person, contentDescription = "Profile") },
                    label = { Text("Profile") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> ChatsScreen(state, onSearch = vm::searchUsers, onStartChat = vm::startChatWith, onOpen = vm::openConversation)
                1 -> MomentsScreen(state, onPost = vm::postMoment)
                2 -> CallsComingSoonScreen()
                3 -> ProfileScreen(state, onUpdate = vm::updateProfile, onSignOut = vm::signOut)
            }
        }
    }
}

@Composable
fun SpectreSplashScreen(onFinished: () -> Unit) {
    val scale = remember { Animatable(0.76f) }
    val alpha = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        alpha.animateTo(1f, animationSpec = tween(700, easing = FastOutSlowInEasing))
        scale.animateTo(1f, animationSpec = tween(750, easing = FastOutSlowInEasing))
        progress.animateTo(1f, animationSpec = tween(950, easing = FastOutSlowInEasing))
        delay(250)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(MetallicGold.copy(alpha = 0.16f), MatteBlack, MatteBlack),
                    radius = 900f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.alpha(alpha.value).scale(scale.value).padding(32.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.spectre_logo),
                contentDescription = "Spectre Social",
                modifier = Modifier.size(124.dp)
            )
            Spacer(Modifier.height(22.dp))
            Text(
                "SPECTRE SOCIAL",
                color = MetallicGold,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "LIMITLESS BY DESIGN",
                color = TextMuted,
                fontSize = 11.sp,
                letterSpacing = 3.sp
            )
            Spacer(Modifier.height(34.dp))
            LinearProgressIndicator(
                progress = { progress.value },
                modifier = Modifier.width(180.dp).height(3.dp),
                color = MetallicGold,
                trackColor = ObsidianCard
            )
        }
    }
}

@Composable
fun AuthScreen(
    state: SocialUiState,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String, String, String) -> Unit
) {
    var isCreate by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().background(MatteBlack).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(id = R.drawable.spectre_logo),
            contentDescription = "Spectre Social",
            modifier = Modifier.size(84.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text("SPECTRE SOCIAL", color = MetallicGold, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        Text("UNIVERSAL SPECTRE ID", color = TextMuted, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(28.dp))

        if (isCreate) {
            OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Unique @username") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = displayName, onValueChange = { displayName = it }, label = { Text("Display Name") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
        }
        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))

        if (state.statusMessage.isNotBlank()) {
            Text(state.statusMessage, color = SoftGold, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
        }

        Button(
            onClick = { if (isCreate) onSignUp(email, password, username, displayName) else onSignIn(email, password) },
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(if (state.loading) "Please wait..." else if (isCreate) "Claim Spectre ID" else "Sign In", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = { isCreate = !isCreate }) {
            Text(if (isCreate) "Already have a Spectre ID? Sign In" else "New to Spectre? Create Spectre ID", color = SoftGold)
        }
    }
}

@Composable
fun ChatsScreen(
    state: SocialUiState,
    onSearch: (String) -> Unit,
    onStartChat: (com.spectreos.social.data.UserProfile, Boolean) -> Unit,
    onOpen: (ConversationItem) -> Unit
) {
    var search by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it; onSearch(it) },
            label = { Text("Find people by @username") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))

        if (search.isNotBlank() && state.searchResults.isNotEmpty()) {
            Text("MATCHING SPECTRE IDS", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(6.dp))
            state.searchResults.forEach { user ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = ObsidianCard),
                    border = BorderStroke(1.dp, BrushedGold.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(user.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("@${user.username}", color = SoftGold, fontSize = 12.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { onStartChat(user, true) }) { Text("Private") }
                            Button(onClick = { onStartChat(user, false) }) { Text("Chat") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Text("CONVERSATIONS", color = MetallicGold, fontSize = 11.sp, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(8.dp))
        if (state.conversations.isEmpty()) {
            Text("No chats yet. Search any @username above to start a private conversation.", color = TextMuted, fontSize = 13.sp)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.conversations) { conv ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ObsidianCard),
                        border = BorderStroke(1.dp, if (conv.isPrivateMode) MetallicGold else ObsidianCard),
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(conv) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(conv.title, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (conv.isPrivateMode) "Private Mode — Disappearing Messages" else "Standard Encrypted Thread",
                                    color = if (conv.isPrivateMode) SoftGold else TextMuted,
                                    fontSize = 12.sp
                                )
                            }
                            if (conv.isPrivateMode) Icon(Icons.Default.Lock, contentDescription = "Private", tint = MetallicGold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatThreadScreen(
    conv: ConversationItem,
    state: SocialUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSelectExpiry: (Int?) -> Unit,
    onSend: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(MatteBlack)) {
        Surface(color = ObsidianSurface) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) { Text("Back", color = SoftGold) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(conv.title, color = TextPrimary, fontWeight = FontWeight.Bold)
                    Text(
                        if (state.disappearingSeconds != null) "Disappears in ${state.disappearingSeconds / 60}m" else "Persistent",
                        color = MetallicGold,
                        fontSize = 11.sp
                    )
                }
                TextButton(onClick = {
                    val next = when (state.disappearingSeconds) {
                        null -> 300
                        300 -> 3600
                        3600 -> 86400
                        else -> null
                    }
                    onSelectExpiry(next)
                }) { Text("Timer", color = SoftGold) }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.messages) { msg ->
                val mine = msg.senderId == state.profile?.id
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (mine) MetallicGold.copy(alpha = 0.2f) else ObsidianCard,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (mine) MetallicGold.copy(alpha = 0.5f) else ObsidianCard)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(msg.body, color = TextPrimary, fontSize = 14.sp)
                            if (msg.expiresAt != null) {
                                Text("Disappearing message", color = SoftGold, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(ObsidianSurface).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Message...") },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onSend(input); input = "" }) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = MetallicGold)
            }
            TextButton(onClick = onRefresh) { Text("Sync", color = TextMuted) }
        }
    }
}

@Composable
fun MomentsScreen(state: SocialUiState, onPost: (String, String) -> Unit) {
    var draft by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("MOMENTS — 24-HOUR STORIES", color = MetallicGold, fontSize = 12.sp, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Share a 24h status moment...") },
                modifier = Modifier.weight(1f)
            )
            Button(onClick = { onPost(draft, "everyone"); draft = "" }) { Text("Post") }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(state.moments) { m ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = ObsidianCard),
                    border = BorderStroke(1.dp, BrushedGold.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("@${m.authorUsername}", color = MetallicGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(m.contentText, color = TextPrimary, fontSize = 15.sp)
                        Spacer(Modifier.height(6.dp))
                        Text("Visibility: ${m.visibility} · Auto-expires after 24h", color = TextMuted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun CallsComingSoonScreen() {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Call, contentDescription = "Calls", tint = MetallicGold, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(14.dp))
        Text("VOICE & VIDEO CALLS", color = MetallicGold, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(6.dp))
        Text("Coming Soon", color = SoftGold, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text(
            "Private HD voice calls, encrypted video calls, incoming call alerts, and call history are queued for the next Spectre Social milestone.",
            color = TextMuted,
            fontSize = 13.sp
        )
    }
}

@Composable
fun ProfileScreen(state: SocialUiState, onUpdate: (String, String) -> Unit, onSignOut: () -> Unit) {
    val p = state.profile
    var displayName by remember(p) { mutableStateOf(p?.displayName ?: "") }
    var about by remember(p) { mutableStateOf(p?.about ?: "") }

    Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("SPECTRE IDENTITY", color = MetallicGold, fontSize = 12.sp, letterSpacing = 1.5.sp)
        Card(
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(p?.displayName ?: "Spectre User", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("@${p?.username ?: "unclaimed"}", color = MetallicGold, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text("Universal Spectre ID — Shared across Spectre OS & Spectre Social", color = TextMuted, fontSize = 11.sp)
            }
        }
        OutlinedTextField(value = displayName, onValueChange = { displayName = it }, label = { Text("Display Name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = about, onValueChange = { about = it }, label = { Text("About") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { onUpdate(displayName, about) }, modifier = Modifier.fillMaxWidth()) { Text("Save Profile") }
        if (state.statusMessage.isNotBlank()) {
            Text(state.statusMessage, color = SoftGold, fontSize = 12.sp)
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign Out", color = DangerRed) }
    }
}
