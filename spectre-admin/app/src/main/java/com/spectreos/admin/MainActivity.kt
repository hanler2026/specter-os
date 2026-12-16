package com.spectreos.admin

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spectreos.admin.data.*
import kotlinx.coroutines.launch

private val ObsidianBg = Color(0xFF06070A)
private val CardBg = Color(0xD914161D)
private val GoldAccent = Color(0xFFF5B027)
private val SoftGold = Color(0xFFFFD875)
private val CrimsonAlert = Color(0xFFFF5252)
private val EmeraldOk = Color(0xFF5EE89A)
private val TextMain = Color(0xFFF5F6F8)
private val TextDim = Color(0xFF9EA5B4)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.statusBarColor = AndroidColor.rgb(6, 7, 10)
        @Suppress("DEPRECATION")
        window.navigationBarColor = AndroidColor.rgb(6, 7, 10)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = GoldAccent,
                    background = ObsidianBg,
                    surface = CardBg,
                    onPrimary = ObsidianBg,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                SpectreAdminApp()
            }
        }
    }
}

@Composable
fun SpectreAdminApp() {
    val context = LocalContext.current
    val repo = remember { SpectreAdminRepository(context) }
    var signedIn by remember { mutableStateOf(repo.isSignedIn()) }
    key(signedIn) {
        AdminWorkspace(repo, signedIn) { signedIn = it }
    }
}

private data class ReviewAction(val title: String, val detail: String, val confirm: () -> Unit)

@Composable
private fun AdminWorkspace(repo: SpectreAdminRepository, signedIn: Boolean, onSession: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var statusMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    var stats by remember { mutableStateOf(DashboardStats()) }
    var users by remember { mutableStateOf<List<AdminUserItem>>(emptyList()) }
    var userSearch by rememberSaveable { mutableStateOf("") }
    var userFilter by rememberSaveable { mutableStateOf("all") }
    var reports by remember { mutableStateOf<List<UserReportItem>>(emptyList()) }
    var errorLogs by remember { mutableStateOf<List<ErrorLogItem>>(emptyList()) }
    var moments by remember { mutableStateOf<List<AdminMomentItem>>(emptyList()) }
    var admins by remember { mutableStateOf<List<AdminMember>>(emptyList()) }
    var supportThreads by remember { mutableStateOf<List<SupportThreadItem>>(emptyList()) }
    var emailRequests by remember { mutableStateOf<List<EmailChangeReqItem>>(emptyList()) }
    var activeSupportThread by remember { mutableStateOf<SupportThreadItem?>(null) }
    var activeSupportMsgs by remember { mutableStateOf<List<SupportMsg>>(emptyList()) }
    var privateUpdate by remember { mutableStateOf<PrivateAdminUpdate?>(null) }
    var updateProgress by remember { mutableStateOf<Int?>(null) }

    val isSuperAdmin = repo.adminRole == "super_admin"

    var queue by rememberSaveable { mutableStateOf(Queue.Waiting) }
    var refreshJob by remember { mutableStateOf<Job?>(null) }
    var syncIssue by remember { mutableStateOf("") }
    var lastSync by remember { mutableStateOf("") }
    var userRevision by remember { mutableIntStateOf(0) }
    var userLoading by remember { mutableStateOf(false) }
    var userError by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    val replying = remember { mutableStateMapOf<String, Boolean>() }
    val supportBusy = reading || replying[activeSupportThread?.userId] == true
    var supportError by remember { mutableStateOf("") }
    var supportRevision by remember { mutableIntStateOf(0) }
    val replies = remember { mutableStateMapOf<String, String>() }
    var queueSearch by rememberSaveable(queue) { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var broadcastTitle by rememberSaveable { mutableStateOf("") }
    var broadcastBody by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf<ReviewAction?>(null) }

    fun refreshAll() {
        refreshJob?.cancel()
        userRevision++
        refreshJob = scope.launch {
            loading = true
            val missed = mutableListOf<String>()
            repo.fetchDashboardStats().onSuccess { stats = it }.onFailure { missed.add("totals") }
            repo.fetchSupportThreads().onSuccess { supportThreads = it }.onFailure { missed.add("support") }
            repo.fetchReports().onSuccess { reports = it }.onFailure { missed.add("reports") }
            if (isSuperAdmin) {
                repo.fetchEmailChangeRequests().onSuccess { emailRequests = it }.onFailure { missed.add("email") }
            }
            repo.fetchActiveMoments().onSuccess { moments = it }.onFailure { missed.add("moments") }
            repo.fetchErrorLogs().onSuccess { errorLogs = it }.onFailure { missed.add("logs") }
            repo.fetchAdmins().onSuccess { admins = it }.onFailure { missed.add("admins") }
            syncIssue = if (missed.isEmpty()) "" else "Could not refresh " + missed.joinToString()
            if (missed.isEmpty()) lastSync = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
            loading = false
        }
    }

    LaunchedEffect(signedIn, tab, userSearch, userFilter, userRevision) {
        if (!signedIn || tab != 1) return@LaunchedEffect
        users = emptyList()
        userLoading = true
        userError = false
        if (userSearch.isNotBlank()) delay(300)
        repo.fetchUsers(userSearch.trim(), userFilter).onSuccess { users = it }.onFailure { userError = true }
        userLoading = false
    }

    LaunchedEffect(activeSupportThread?.userId, supportRevision) {
        reading = false
        val thread = activeSupportThread ?: return@LaunchedEffect
        reading = true
        supportError = ""
        repo.fetchSupportMessages(thread.userId).onSuccess { activeSupportMsgs = it }
            .onFailure { supportError = "Could not load messages. Tap refresh to retry." }
        reading = false
    }

    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(action.title) },
            text = { Text(action.detail) },
            confirmButton = { Button(onClick = { pending = null; action.confirm() }) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }

    LaunchedEffect(signedIn) {
        repo.cleanupOldAdminUpdates()
        if (signedIn) refreshAll()
    }
    BackHandler(enabled = signedIn && (activeSupportThread != null || tab != 0)) {
        if (activeSupportThread != null) activeSupportThread = null else tab = 0
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF21120B), Color(0xFF0C0E15), ObsidianBg)))
    ) {
        if (!signedIn) {
            AdminLoginScreen(
                loading = loading,
                statusMsg = statusMsg,
                onSignIn = { email, pass ->
                    scope.launch {
                        loading = true; statusMsg = ""
                        val res = repo.signInAdmin(email, pass)
                        loading = false
                        res.onSuccess { onSession(true) }
                            .onFailure { statusMsg = it.message ?: "Admin login failed." }
                    }
                }
            )
        } else {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xE60A0B0F)).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Image(painterResource(R.drawable.spectre_logo), "Spectre Admin", Modifier.size(32.dp))
                            Column {
                                Text("SPECTRE ADMIN", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 1.4.sp)
                                Text("${repo.adminRole?.uppercase() ?: "ADMIN"} · ${repo.adminEmail.orEmpty()}", color = SoftGold, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row {
                            IconButton(onClick = {
                                scope.launch {
                                    repo.checkPrivateAdminUpdate()
                                        .onSuccess { privateUpdate = it }
                                        .onFailure { statusMsg = it.message ?: "Update check failed." }
                                }
                            }) { Icon(Icons.Default.SystemUpdate, "Private Admin Updates", tint = SoftGold) }
                            IconButton(enabled = !loading && !supportBusy, onClick = { refreshAll(); supportRevision++ }) { Icon(Icons.Default.Refresh, "Sync", tint = GoldAccent) }
                            IconButton(onClick = { repo.signOut(); onSession(false) }) { Icon(Icons.Default.Logout, "Sign out", tint = CrimsonAlert) }
                        }
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = Color(0xF00B0D12)) {
                        val tabs = listOf(
                            "Overview" to Icons.Default.Dashboard,
                            "Users" to Icons.Default.People,
                            "Review" to Icons.Default.Inbox,
                            "Ops & AI" to Icons.Default.BugReport
                        )
                        tabs.forEachIndexed { i, (label, icon) ->
                            NavigationBarItem(
                                selected = tab == i,
                                onClick = { tab = i; activeSupportThread = null; statusMsg = "" },
                                icon = { Icon(icon, label) },
                                label = { Text(label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = GoldAccent, selectedTextColor = SoftGold,
                                    indicatorColor = GoldAccent.copy(alpha = 0.16f),
                                    unselectedIconColor = TextDim, unselectedTextColor = TextDim
                                )
                            )
                        }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = GoldAccent)
                    if (syncIssue.isNotEmpty()) StatusBanner(syncIssue)
                    when (tab) {
                        0 -> CommandDashboardTab(
                            stats = stats,
                            statusMsg = statusMsg,
                            waiting = supportThreads.count { !it.lastFromAdmin },
                            emailCount = if (isSuperAdmin) emailRequests.size else null,
                            lastSync = lastSync,
                            onQueue = { queueSearch = ""; queue = it; tab = 2 },
                            onUsers = { userSearch = ""; userFilter = it; tab = 1 },
                            publishing = publishing,
                            bTitle = broadcastTitle,
                            bBody = broadcastBody,
                            onTitle = { broadcastTitle = it },
                            onBody = { broadcastBody = it },
                            onSendBroadcast = { title, body ->
                                pending = ReviewAction("Publish to all users?", "$title\n\n$body") {
                                    scope.launch {
                                        publishing = true
                                        val r = repo.sendBroadcast(title, body)
                                        publishing = false
                                        statusMsg = r.fold({
                                            broadcastTitle = ""
                                            broadcastBody = ""
                                            "Broadcast published to Spectre Social."
                                        }, { it.message ?: "Broadcast failed." })
                                    }
                                }
                            }
                        )
                        1 -> UsersAdminTab(
                            users = users,
                            search = userSearch,
                            filter = userFilter,
                            isSuperAdmin = isSuperAdmin,
                            statusMsg = statusMsg,
                            loading = userLoading,
                            failed = userError,
                            onSearchChange = { userSearch = it },
                            onFilterChange = { userFilter = it },
                            onConfirm = { pending = it },
                            onSetStatus = { uid, st ->
                                scope.launch {
                                    val r = repo.setUserStatus(uid, st)
                                    statusMsg = r.fold({ "User status updated to $st." }, { it.message ?: "Update failed." })
                                    refreshAll()
                                }
                            },
                            onAssignRole = { em, rl ->
                                scope.launch {
                                    val r = repo.grantAdmin(em, rl)
                                    statusMsg = r.fold({ "Assigned $rl role to $em." }, { it.message ?: "Role assignment failed." })
                                    refreshAll()
                                }
                            },
                            onRecoverAccount = { uid, em, pwd ->
                                scope.launch {
                                    val r = repo.recoverAccount(uid, em, pwd)
                                    statusMsg = r.fold({ "Account recovered and reactivated." }, { it.message ?: "Recovery failed." })
                                    refreshAll()
                                }
                            },
                            onPermanentDelete = { uid ->
                                scope.launch {
                                    val r = repo.executePermanentDeletion(uid)
                                    statusMsg = r.fold({ "Account permanently deleted from Spectre Cloud." }, { it.message ?: "Delete failed." })
                                    refreshAll()
                                }
                            }
                        )
                        2 -> if (activeSupportThread != null) {
                            val t = activeSupportThread!!
                            AdminSupportReplyScreen(
                                thread = t,
                                messages = activeSupportMsgs,
                                busy = supportBusy,
                                error = supportError,
                                draft = replies[t.userId].orEmpty(),
                                onDraft = { replies[t.userId] = it },
                                onBack = { activeSupportThread = null },
                                onReply = { body ->
                                    if (!supportBusy) scope.launch {
                                        replying[t.userId] = true
                                        val result = repo.replySupport(t.userId, body)
                                        if (result.isSuccess) {
                                            replies.remove(t.userId)
                                            if (activeSupportThread?.userId == t.userId) supportRevision++
                                            refreshAll()
                                        } else if (activeSupportThread?.userId == t.userId) {
                                            supportError = "Delivery unconfirmed. Refresh before retrying."
                                        }
                                        replying.remove(t.userId)
                                    }
                                }
                            )
                        } else {
                            ModerationTab(
                                queue = queue,
                                onQueue = { queue = it },
                                search = queueSearch,
                                onSearch = { queueSearch = it },
                                onConfirm = { pending = it },
                                reports = reports,
                                moments = moments,
                                supportThreads = supportThreads,
                                emailRequests = emailRequests,
                                isSuperAdmin = isSuperAdmin,
                                statusMsg = statusMsg,
                                onReviewEmailRequest = { rid, approve ->
                                    scope.launch {
                                        val r = repo.reviewEmailChangeRequest(rid, approve)
                                        statusMsg = r.fold({ if (approve) "Email change approved and applied." else "Email change request rejected." }, { it.message ?: "Failed." })
                                        refreshAll()
                                    }
                                },
                                onOpenSupportThread = { th ->
                                    activeSupportMsgs = emptyList()
                                    supportError = ""
                                    activeSupportThread = th
                                },
                                onDormantReported = { uid, repId ->
                                    scope.launch {
                                        statusMsg = suspendAndResolve(
                                            { repo.setUserStatus(uid, "dormant") },
                                            { repo.resolveReport(repId) }
                                        )
                                        refreshAll()
                                    }
                                },
                                onDismissReport = { repId ->
                                    scope.launch {
                                        statusMsg = repo.resolveReport(repId).fold(
                                            { "Report dismissed." }, { "Could not dismiss the report." })
                                        refreshAll()
                                    }
                                },
                                onDeleteMoment = { mid ->
                                    scope.launch {
                                        statusMsg = repo.deleteMoment(mid).fold(
                                            { "Moment removed." }, { "Could not remove this Moment." })
                                        refreshAll()
                                    }
                                }
                            )
                        }
                        else -> OpsAndAiTab(
                            logs = errorLogs,
                            admins = admins,
                            isSuperAdmin = isSuperAdmin,
                            myEmail = repo.adminEmail.orEmpty(),
                            initialApiKey = repo.aiApiKey,
                            statusMsg = statusMsg,
                            onSaveApiKey = { repo.aiApiKey = it; statusMsg = "AI API key saved locally." },
                            onClearLogs = {
                                pending = ReviewAction("Clear all logs?", "This removes the collected error history.") {
                                    scope.launch {
                                        statusMsg = repo.clearErrorLogs().fold({ "Telemetry logs cleared." }, { "Could not clear logs." })
                                        refreshAll()
                                    }
                                }
                            },
                            onGrantAdmin = { em, rl ->
                                scope.launch {
                                    val r = repo.grantAdmin(em, rl)
                                    statusMsg = r.fold({ "Admin privileges granted to $em ($rl)." }, { it.message ?: "Failed." })
                                    refreshAll()
                                }
                            },
                            onRevokeAdmin = { em ->
                                pending = ReviewAction("Revoke admin access?", "Remove admin privileges for $em.") {
                                    scope.launch {
                                        val r = repo.revokeAdmin(em)
                                        statusMsg = r.fold({ "Revoked admin access for $em." }, { it.message ?: "Failed." })
                                        refreshAll()
                                    }
                                }
                            },
                            onAskAi = { prompt, cb ->
                                scope.launch {
                                    val contextData = "Recent errors (${errorLogs.size}): " + errorLogs.take(10).joinToString(" | ") { "[${it.screen}] ${it.errorDetail}" }
                                    val r = repo.askAiModerator("$prompt\n\nLive telemetry:\n$contextData")
                                    cb(r.getOrElse { it.message ?: "AI error" })
                                }
                            }
                        )
                    }
                }
            }
        }

        privateUpdate?.let { upd ->
            AlertDialog(
                onDismissRequest = { if (updateProgress == null) privateUpdate = null },
                containerColor = Color(0xFF14161D),
                title = { Text(if (upd.hasUpdate) "Private Admin Update v${upd.versionName}" else "Spectre Admin is up to date", color = TextMain) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Installed: v${BuildConfig.VERSION_NAME}", color = TextDim, fontSize = 12.sp)
                        Text(upd.releaseNotes, color = TextMain, fontSize = 13.sp)
                        updateProgress?.let { p ->
                            LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth(), color = GoldAccent)
                            Text("Downloading private build: $p%", color = SoftGold, fontSize = 11.sp)
                        }
                    }
                },
                confirmButton = {
                    if (upd.hasUpdate && updateProgress == null) {
                        Button(
                            onClick = {
                                scope.launch {
                                    updateProgress = 1
                                    val r = repo.downloadAndInstallPrivateUpdate(upd) { updateProgress = it }
                                    updateProgress = null
                                    if (r.isFailure) statusMsg = r.exceptionOrNull()?.message ?: "Update failed."
                                    else privateUpdate = null
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = ObsidianBg)
                        ) { Text("Download & Install", fontWeight = FontWeight.Bold) }
                    }
                },
                dismissButton = { if (updateProgress == null) TextButton(onClick = { privateUpdate = null }) { Text("Close", color = TextDim) } }
            )
        }
    }
}

@Composable
private fun AdminLoginScreen(loading: Boolean, statusMsg: String, onSignIn: (String, String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Image(painterResource(R.drawable.spectre_logo), "Spectre Admin", Modifier.size(84.dp))
        Spacer(Modifier.height(14.dp))
        Text("SPECTRE ADMIN", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        Text("Executive Moderation & Telemetry Command", color = SoftGold, fontSize = 12.sp)
        Spacer(Modifier.height(24.dp))
        AdminCard {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Authorized Administrators Only", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                OutlinedTextField(email, { email = it }, label = { Text("Admin email") }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (statusMsg.isNotBlank()) Text(statusMsg, color = CrimsonAlert, fontSize = 12.sp)
                Button(
                    onClick = { onSignIn(email, pass) },
                    enabled = !loading && email.isNotBlank() && pass.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = ObsidianBg)
                ) { Text(if (loading) "Verifying clearance..." else "Enter Command Center", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun QueueLink(title: String, count: Int, icon: ImageVector, accent: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(21.dp), tint = accent)
            Text(title, Modifier.weight(1f), color = TextMain, fontSize = 14.sp)
            Text(count.toString(), color = if (count == 0) TextDim else accent, fontWeight = FontWeight.Bold)
            Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = TextDim)
        }
    }
}

@Composable
private fun CommandDashboardTab(
    stats: DashboardStats,
    statusMsg: String,
    waiting: Int,
    emailCount: Int?,
    lastSync: String,
    onQueue: (Queue) -> Unit,
    onUsers: (String) -> Unit,
    publishing: Boolean,
    bTitle: String,
    bBody: String,
    onTitle: (String) -> Unit,
    onBody: (String) -> Unit,
    onSendBroadcast: (String, String) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (statusMsg.isNotBlank()) item { StatusBanner(statusMsg) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Overview", Modifier.weight(1f), color = TextMain, fontWeight = FontWeight.Bold, fontSize = 28.sp)
                if (lastSync.isNotEmpty()) Text("Last sync · $lastSync", color = TextDim, fontSize = 12.sp)
            }
        }
        item {
            Surface(onClick = { onUsers("all") }, color = Color.Transparent, shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF49351B), Color(0xFF211E1A), Color(0xFF18191F)))).padding(20.dp)) {
                    Text("SOCIAL ACCOUNTS", color = SoftGold, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, fontSize = 11.sp)
                    Text("%,d".format(stats.totalUsers), color = TextMain, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                    if (stats.totalUsers > 0) {
                        LinearProgressIndicator(progress = { (stats.activeUsers.toFloat() / stats.totalUsers).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), color = GoldAccent, trackColor = Color.White.copy(alpha = .12f))
                    }
                    Text("${stats.activeUsers} active   ·   ${stats.dormantUsers} dormant", color = TextMain, fontSize = 13.sp)
                }
            }
        }
        item { Text("Review queue", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        item {
            AdminCard {
                QueueLink("Support awaiting reply", waiting, Icons.Default.ChatBubbleOutline, GoldAccent) { onQueue(Queue.Waiting) }
                QueueLink("Open reports", stats.openReports, Icons.Default.Flag, CrimsonAlert) { onQueue(Queue.Reports) }
                if (emailCount != null) QueueLink("Email changes", emailCount, Icons.Default.Email, SoftGold) { onQueue(Queue.Email) }
                QueueLink("Deletion requests", stats.pendingDeletions, Icons.Default.PersonRemove, CrimsonAlert) { onUsers("deletion_requested") }
                QueueLink("Active Moments", stats.activeMoments, Icons.Default.Timelapse, EmeraldOk) { onQueue(Queue.Moments) }
            }
        }
        item { Text("Activity", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile("Conversations", "${stats.totalConversations}", TextMain, Modifier.weight(1f))
                    KpiTile("Messages", "${stats.totalMessages}", TextMain, Modifier.weight(1f))
                    KpiTile("Errors (24h)", "${stats.errorLogs24h}", SoftGold, Modifier.weight(1f))
                }
            }
        }
        item {
            AdminCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("System Broadcast", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Send an official Spectre notice to every user's Notifications screen.", color = TextDim, fontSize = 12.sp)
                    OutlinedTextField(bTitle, { onTitle(it.take(80)) }, enabled = !publishing, label = { Text("Title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(bBody, { onBody(it.take(300)) }, enabled = !publishing, label = { Text("Announcement message") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    Button(
                        onClick = { onSendBroadcast(bTitle.trim(), bBody.trim()) },
                        enabled = !publishing && bTitle.isNotBlank() && bBody.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = ObsidianBg)
                    ) { Text(if (publishing) "Publishing…" else "Preview broadcast", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun UsersAdminTab(
    users: List<AdminUserItem>,
    search: String,
    filter: String,
    isSuperAdmin: Boolean,
    statusMsg: String,
    loading: Boolean,
    failed: Boolean,
    onSearchChange: (String) -> Unit,
    onFilterChange: (String) -> Unit,
    onConfirm: (ReviewAction) -> Unit,
    onSetStatus: (String, String) -> Unit,
    onAssignRole: (String, String) -> Unit,
    onRecoverAccount: (String, String, String) -> Unit,
    onPermanentDelete: (String) -> Unit
) {
    var confirmDeleteUser by remember { mutableStateOf<AdminUserItem?>(null) }
    var roleAssignUser by remember { mutableStateOf<AdminUserItem?>(null) }
    var recoverUser by remember { mutableStateOf<AdminUserItem?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (statusMsg.isNotBlank()) item { StatusBanner(statusMsg) }
        item {
            OutlinedTextField(
                search, onSearchChange, modifier = Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null, tint = GoldAccent) },
                placeholder = { Text("Search username, name, or email...", color = TextDim) }
            )
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("all" to "All", "active" to "Active", "dormant" to "Dormant", "deletion_requested" to "Deletion Queue").forEach { (id, label) ->
                    FilterChip(selected = filter == id, onClick = { onFilterChange(id) }, label = { Text(label, fontSize = 11.sp) })
                }
            }
        }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = GoldAccent) }
        else if (failed) item { StatusBanner("Could not load users. Tap refresh to retry.") }
        else if (users.isEmpty()) item { Text("No users match these filters.", color = TextDim) }
        items(users, key = { it.id }) { u ->
            AdminCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("${u.displayName.ifBlank { u.username }} (@${u.username})", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(u.email, color = TextDim, fontSize = 11.sp)
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = when (u.accountStatus) {
                                "active" -> EmeraldOk.copy(alpha = 0.16f)
                                "dormant" -> SoftGold.copy(alpha = 0.16f)
                                else -> CrimsonAlert.copy(alpha = 0.2f)
                            }
                        ) {
                            Text(
                                u.accountStatus.uppercase(),
                                Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                color = when (u.accountStatus) { "active" -> EmeraldOk; "dormant" -> SoftGold; else -> CrimsonAlert },
                                fontSize = 10.sp, fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (u.deletionReason.isNotBlank()) {
                        Text("Deletion reason: ${u.deletionReason}", color = CrimsonAlert, fontSize = 11.sp)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (u.accountStatus != "active") {
                            OutlinedButton(onClick = { onConfirm(ReviewAction("Activate?", "Set @${u.username} to active.") { onSetStatus(u.id, "active") }) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Activate", color = EmeraldOk, fontSize = 11.sp) }
                        }
                        if (u.accountStatus != "dormant") {
                            OutlinedButton(onClick = { onConfirm(ReviewAction("Make dormant?", "Set @${u.username} to dormant.") { onSetStatus(u.id, "dormant") }) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Dormant", color = SoftGold, fontSize = 11.sp) }
                        }
                        if (isSuperAdmin && u.email.isNotBlank()) {
                            OutlinedButton(onClick = { recoverUser = u }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Recover", color = EmeraldOk, fontSize = 11.sp) }
                            OutlinedButton(onClick = { roleAssignUser = u }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Role", color = GoldAccent, fontSize = 11.sp) }
                            OutlinedButton(onClick = { confirmDeleteUser = u }, contentPadding = PaddingValues(horizontal = 8.dp), border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f))) {
                                Text("Delete", color = CrimsonAlert, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    roleAssignUser?.let { target ->
        AlertDialog(
            onDismissRequest = { roleAssignUser = null },
            containerColor = Color(0xFF14161D),
            title = { Text("Assign Admin Role to @${target.username}", color = TextMain) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.email, color = SoftGold, fontSize = 12.sp)
                    OutlinedButton(onClick = { onAssignRole(target.email, "moderator"); roleAssignUser = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Moderator (Reports, Moments & Dormant)", color = TextMain, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { onAssignRole(target.email, "support"); roleAssignUser = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Support Agent (Client Support & Broadcasts)", color = TextMain, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { onAssignRole(target.email, "super_admin"); roleAssignUser = null }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, GoldAccent)) {
                        Text("Super Admin (Full Control)", color = GoldAccent, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { roleAssignUser = null }) { Text("Cancel", color = TextDim) } }
        )
    }

    recoverUser?.let { target ->
        var recEmail by remember { mutableStateOf(target.email) }
        var recPass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { recoverUser = null },
            containerColor = Color(0xFF14161D),
            title = { Text("Recover @${target.username}", color = TextMain) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reactivates the account and optionally updates their email or sets a temporary recovery password.", color = TextDim, fontSize = 12.sp)
                    OutlinedTextField(recEmail, { recEmail = it }, label = { Text("Email (leave as-is or update)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(recPass, { recPass = it }, label = { Text("Temporary password (optional, min 8)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { onRecoverAccount(target.id, recEmail, recPass); recoverUser = null }) {
                    Text("Recover Account", color = EmeraldOk, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { recoverUser = null }) { Text("Cancel", color = TextDim) } }
        )
    }

    confirmDeleteUser?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeleteUser = null },
            containerColor = Color(0xFF14161D),
            title = { Text("Permanently delete @${target.username}?", color = TextMain) },
            text = { Text("This permanently deletes their Auth account, profile, messages, and Moments. This cannot be undone.", color = TextDim, fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = { onPermanentDelete(target.id); confirmDeleteUser = null }) { Text("DELETE FOREVER", color = CrimsonAlert, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { confirmDeleteUser = null }) { Text("Cancel", color = TextDim) } }
        )
    }
}

@Composable
private fun ModerationTab(
    queue: Queue,
    onQueue: (Queue) -> Unit,
    search: String,
    onSearch: (String) -> Unit,
    onConfirm: (ReviewAction) -> Unit,
    reports: List<UserReportItem>,
    moments: List<AdminMomentItem>,
    supportThreads: List<SupportThreadItem>,
    emailRequests: List<EmailChangeReqItem>,
    isSuperAdmin: Boolean,
    statusMsg: String,
    onReviewEmailRequest: (String, Boolean) -> Unit,
    onOpenSupportThread: (SupportThreadItem) -> Unit,
    onDormantReported: (String, String) -> Unit,
    onDismissReport: (String) -> Unit,
    onDeleteMoment: (String) -> Unit
) {
    val threads = remember(supportThreads, queue, search) { filterThreads(supportThreads, queue == Queue.Waiting, search) }
    Column(Modifier.fillMaxSize()) {
        Text("Review", Modifier.padding(start = 16.dp, top = 16.dp), color = TextMain, fontWeight = FontWeight.Bold, fontSize = 27.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Queue.entries.filter { it != Queue.Email || isSuperAdmin }.forEach { option ->
                FilterChip(selected = queue == option, onClick = { onQueue(option) },
                    label = { Text(option.title) }, shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = GoldAccent, selectedLabelColor = ObsidianBg))
            }
        }
        if (queue == Queue.Support || queue == Queue.Waiting) {
            OutlinedTextField(search, onSearch, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                singleLine = true, shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text("People or latest message") })
        }
        key(queue) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (statusMsg.isNotBlank()) item { StatusBanner(statusMsg) }
                if (queue == Queue.Email && isSuperAdmin) {
                    item { Text("EMAIL CHANGE APPROVALS (${emailRequests.size})", color = SoftGold, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
                    if (emailRequests.isEmpty()) item { Text("No pending email change requests.", color = TextDim, fontSize = 13.sp) }
                    else items(emailRequests, key = { it.id }) { req ->
                        AdminCard {
                            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("@${req.username}", color = SoftGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("From: ${req.currentEmail}", color = TextDim, fontSize = 11.sp)
                                Text("To: ${req.requestedEmail}", color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { onConfirm(ReviewAction("Approve email change?", "Change @${req.username} from ${req.currentEmail} to ${req.requestedEmail}.") { onReviewEmailRequest(req.id, true) }) }) { Text("Approve", color = EmeraldOk, fontSize = 11.sp) }
                                    TextButton(onClick = { onConfirm(ReviewAction("Reject email change?", "Decline the request from @${req.username}.") { onReviewEmailRequest(req.id, false) }) }) { Text("Reject", color = CrimsonAlert, fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(6.dp)) }
                }
                if (queue == Queue.Support || queue == Queue.Waiting) {
                    item { Text("${queue.title.uppercase()} (${threads.size})", color = GoldAccent, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
                    if (threads.isEmpty()) item { Text(when {
                        search.isNotBlank() -> "No matching conversations."
                        queue == Queue.Waiting -> "No replies waiting in the loaded inbox."
                        else -> "No messages yet."
                    }, color = TextDim, fontSize = 13.sp) }
                    else items(threads, key = { it.userId }) { th ->
                        AdminCard {
                            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("@${th.username} · " + if (th.lastFromAdmin) "Replied" else "Needs reply", color = if (th.lastFromAdmin) EmeraldOk else SoftGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(th.lastMessage, color = TextMain, fontSize = 12.sp, maxLines = 2)
                                }
                                TextButton(onClick = { onOpenSupportThread(th) }) { Text("Reply", color = GoldAccent, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
                if (queue == Queue.Reports) {
                    item { Spacer(Modifier.height(6.dp)); Text("USER REPORTS (${reports.size})", color = CrimsonAlert, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
                    if (reports.isEmpty()) item { Text("No open user reports.", color = TextDim, fontSize = 13.sp) }
                    else items(reports, key = { it.id }) { r ->
                        AdminCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("@${r.reporterUsername} reported @${r.reportedUsername}", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(r.reason.ifBlank { "No reason provided" }, color = TextDim, fontSize = 12.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { onConfirm(ReviewAction("Suspend @${r.reportedUsername}?", "Set this account to dormant and close the report.") { onDormantReported(r.reportedId, r.id) }) }) { Text("Suspend User", color = CrimsonAlert, fontSize = 11.sp) }
                                    TextButton(onClick = { onConfirm(ReviewAction("Dismiss report?", "Close the report from @${r.reporterUsername} about @${r.reportedUsername}.") { onDismissReport(r.id) }) }) { Text("Dismiss", color = TextDim, fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                }
                if (queue == Queue.Moments) {
                    item { Spacer(Modifier.height(6.dp)); Text("ACTIVE MOMENTS (${moments.size})", color = GoldAccent, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
                    if (moments.isEmpty()) item { Text("No active Moments.", color = TextDim, fontSize = 13.sp) }
                    else items(moments, key = { it.id }) { m ->
                        AdminCard {
                            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("@${m.authorUsername} · ${m.mediaType}", color = SoftGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(m.contentText.ifBlank { "[Photo Moment]" }, color = TextMain, fontSize = 13.sp, maxLines = 2)
                                }
                                IconButton(onClick = { onConfirm(ReviewAction("Remove Moment?", "Remove this Moment by @${m.authorUsername} from Social.") { onDeleteMoment(m.id) }) }) { Icon(Icons.Default.Delete, "Remove Moment", tint = CrimsonAlert) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminSupportReplyScreen(
    thread: SupportThreadItem,
    messages: List<SupportMsg>,
    busy: Boolean,
    error: String,
    draft: String,
    onDraft: (String) -> Unit,
    onBack: () -> Unit,
    onReply: (String) -> Unit
) {
    val list = rememberLazyListState()
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) list.scrollToItem(messages.lastIndex)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = TextMain) }
            Column {
                Text("Support: @${thread.username}", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(thread.displayName, color = SoftGold, fontSize = 11.sp)
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = GoldAccent)
        if (error.isNotEmpty()) StatusBanner(error)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromAdmin) Arrangement.End else Arrangement.Start) {
                    Surface(
                        color = if (m.fromAdmin) GoldAccent.copy(alpha = 0.2f) else CardBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (m.fromAdmin) GoldAccent.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.1f)),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Column(Modifier.padding(11.dp)) {
                            Text(if (m.fromAdmin) "Spectre Support" else "@${thread.username}", color = SoftGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(m.body, color = TextMain, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(draft, { onDraft(it.take(1500)) }, enabled = !busy, maxLines = 4, modifier = Modifier.weight(1f), placeholder = { Text("Reply to @${thread.username}...", color = TextDim) })
            Button(
                onClick = { onReply(draft) },
                enabled = draft.isNotBlank() && !busy,
                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = ObsidianBg)
            ) { Text("Send", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun OpsAndAiTab(
    logs: List<ErrorLogItem>,
    admins: List<AdminMember>,
    isSuperAdmin: Boolean,
    myEmail: String,
    initialApiKey: String,
    statusMsg: String,
    onSaveApiKey: (String) -> Unit,
    onClearLogs: () -> Unit,
    onGrantAdmin: (String, String) -> Unit,
    onRevokeAdmin: (String) -> Unit,
    onAskAi: (String, (String) -> Unit) -> Unit
) {
    var newAdminEmail by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf("moderator") }
    var apiKey by remember { mutableStateOf(initialApiKey) }
    var aiPrompt by remember { mutableStateOf("Summarize the top bugs or user issues from the latest logs and suggest fixes.") }
    var aiReply by remember { mutableStateOf("") }
    var aiWorking by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (statusMsg.isNotBlank()) item { StatusBanner(statusMsg) }
        item {
            AdminCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("AI Moderation & Triage Assistant", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    OutlinedTextField(apiKey, { apiKey = it }, label = { Text("OpenAI API Key (stored on device)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedButton(onClick = { onSaveApiKey(apiKey) }, modifier = Modifier.fillMaxWidth()) { Text("Save AI Key", color = SoftGold, fontSize = 12.sp) }
                    OutlinedTextField(aiPrompt, { aiPrompt = it }, label = { Text("Ask Spectre Admin AI") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    Button(
                        enabled = !aiWorking && aiPrompt.isNotBlank(),
                        onClick = { aiWorking = true; onAskAi(aiPrompt) { res -> aiWorking = false; aiReply = res } },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = ObsidianBg)
                    ) { Text(if (aiWorking) "Analyzing..." else "Run AI Analysis", fontWeight = FontWeight.Bold) }
                    if (aiReply.isNotBlank()) Text(aiReply, color = TextMain, fontSize = 12.sp)
                }
            }
        }
        item {
            AdminCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Admin Access Control (${admins.size})", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    admins.forEach { a ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${a.email} · ${a.role}", color = TextMain, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            if (isSuperAdmin && !a.email.equals(myEmail, ignoreCase = true)) {
                                TextButton(onClick = { onRevokeAdmin(a.email) }) { Text("Revoke", color = CrimsonAlert, fontSize = 11.sp) }
                            }
                        }
                    }
                    if (isSuperAdmin) {
                        OutlinedTextField(newAdminEmail, { newAdminEmail = it }, label = { Text("Grant admin email") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("moderator" to "Moderator", "support" to "Support", "super_admin" to "Super Admin").forEach { (r, label) ->
                                FilterChip(selected = selectedRole == r, onClick = { selectedRole = r }, label = { Text(label, fontSize = 11.sp) })
                            }
                        }
                        OutlinedButton(
                            onClick = { onGrantAdmin(newAdminEmail, selectedRole); newAdminEmail = "" },
                            enabled = newAdminEmail.contains("@"),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Grant $selectedRole", color = GoldAccent) }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("BUG TELEMETRY & FEEDBACK (${logs.size})", color = GoldAccent, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                if (logs.isNotEmpty()) TextButton(onClick = onClearLogs) { Text("Clear all", color = CrimsonAlert, fontSize = 11.sp) }
            }
        }
        if (logs.isEmpty()) item { Text("No errors or feedback logged.", color = TextDim, fontSize = 13.sp) }
        else items(logs, key = { it.id }) { e ->
            AdminCard {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("${e.screen} · ${e.errorCode} · v${e.appVersion} (@${e.username})", color = SoftGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(e.errorDetail, color = TextMain, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun KpiTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(16.dp), color = CardBg, border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(label, color = TextDim, fontSize = 10.sp)
        }
    }
}

@Composable
private fun AdminCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = CardBg,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) { Column(content = content) }
}

@Composable
private fun StatusBanner(text: String) {
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        color = GoldAccent.copy(alpha = 0.14f), border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.35f))
    ) { Text(text, Modifier.padding(12.dp), color = SoftGold, fontSize = 12.sp) }
}
