package com.spectreos.admin

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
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
    val scope = rememberCoroutineScope()

    var signedIn by remember { mutableStateOf(repo.isSignedIn()) }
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

    fun refreshAll() {
        scope.launch {
            loading = true
            repo.fetchDashboardStats().onSuccess { stats = it }
            repo.fetchUsers(userSearch, userFilter).onSuccess { users = it }
            repo.fetchReports().onSuccess { reports = it }
            repo.fetchErrorLogs().onSuccess { errorLogs = it }
            repo.fetchActiveMoments().onSuccess { moments = it }
            repo.fetchAdmins().onSuccess { admins = it }
            repo.fetchSupportThreads().onSuccess { supportThreads = it }
            repo.fetchEmailChangeRequests().onSuccess { emailRequests = it }
            loading = false
        }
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
                        res.onSuccess { signedIn = true; statusMsg = "" }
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Image(painterResource(R.drawable.spectre_logo), "Spectre Admin", Modifier.size(32.dp))
                            Column {
                                Text("SPECTRE ADMIN", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 1.4.sp)
                                Text("${repo.adminRole?.uppercase() ?: "ADMIN"} · ${repo.adminEmail.orEmpty()}", color = SoftGold, fontSize = 10.sp)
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
                            IconButton(onClick = { refreshAll() }) { Icon(Icons.Default.Refresh, "Sync", tint = GoldAccent) }
                            IconButton(onClick = { repo.signOut(); signedIn = false }) { Icon(Icons.Default.Logout, "Sign out", tint = CrimsonAlert) }
                        }
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = Color(0xF00B0D12)) {
                        val tabs = listOf(
                            "Command" to Icons.Default.Dashboard,
                            "Users" to Icons.Default.People,
                            "Moderate" to Icons.Default.Gavel,
                            "Ops & AI" to Icons.Default.BugReport
                        )
                        tabs.forEachIndexed { i, (label, icon) ->
                            NavigationBarItem(
                                selected = tab == i,
                                onClick = { tab = i; refreshAll() },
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
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (tab) {
                        0 -> CommandDashboardTab(
                            stats = stats,
                            statusMsg = statusMsg,
                            onSendBroadcast = { title, body ->
                                scope.launch {
                                    val r = repo.sendBroadcast(title, body)
                                    statusMsg = r.fold({ "Broadcast published to all Spectre Social users." }, { it.message ?: "Broadcast failed." })
                                }
                            }
                        )
                        1 -> UsersAdminTab(
                            users = users,
                            search = userSearch,
                            filter = userFilter,
                            isSuperAdmin = isSuperAdmin,
                            statusMsg = statusMsg,
                            onSearchChange = { q -> userSearch = q; scope.launch { repo.fetchUsers(q, userFilter).onSuccess { users = it } } },
                            onFilterChange = { f -> userFilter = f; scope.launch { repo.fetchUsers(userSearch, f).onSuccess { users = it } } },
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
                                onBack = { activeSupportThread = null },
                                onReply = { body ->
                                    scope.launch {
                                        repo.replySupport(t.userId, body)
                                        repo.fetchSupportMessages(t.userId).onSuccess { activeSupportMsgs = it }
                                        refreshAll()
                                    }
                                }
                            )
                        } else {
                            ModerationTab(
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
                                    activeSupportThread = th
                                    scope.launch { repo.fetchSupportMessages(th.userId).onSuccess { activeSupportMsgs = it } }
                                },
                                onDormantReported = { uid, repId ->
                                    scope.launch {
                                        repo.setUserStatus(uid, "dormant")
                                        repo.resolveReport(repId)
                                        statusMsg = "Reported user set to dormant and report resolved."
                                        refreshAll()
                                    }
                                },
                                onDismissReport = { repId ->
                                    scope.launch {
                                        repo.resolveReport(repId)
                                        statusMsg = "Report dismissed."
                                        refreshAll()
                                    }
                                },
                                onDeleteMoment = { mid ->
                                    scope.launch {
                                        repo.deleteMoment(mid)
                                        statusMsg = "Moment removed by admin."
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
                            onClearLogs = { scope.launch { repo.clearErrorLogs(); statusMsg = "Telemetry logs cleared."; refreshAll() } },
                            onGrantAdmin = { em, rl ->
                                scope.launch {
                                    val r = repo.grantAdmin(em, rl)
                                    statusMsg = r.fold({ "Admin privileges granted to $em ($rl)." }, { it.message ?: "Failed." })
                                    refreshAll()
                                }
                            },
                            onRevokeAdmin = { em ->
                                scope.launch {
                                    val r = repo.revokeAdmin(em)
                                    statusMsg = r.fold({ "Revoked admin access for $em." }, { it.message ?: "Failed." })
                                    refreshAll()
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
private fun CommandDashboardTab(stats: DashboardStats, statusMsg: String, onSendBroadcast: (String, String) -> Unit) {
    var bTitle by remember { mutableStateOf("") }
    var bBody by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (statusMsg.isNotBlank()) item { StatusBanner(statusMsg) }
        item { Text("LIVE TELEMETRY", color = GoldAccent, fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile("Total Users", "${stats.totalUsers}", GoldAccent, Modifier.weight(1f))
                    KpiTile("Active", "${stats.activeUsers}", EmeraldOk, Modifier.weight(1f))
                    KpiTile("Dormant", "${stats.dormantUsers}", SoftGold, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile("Deletion Queue", "${stats.pendingDeletions}", CrimsonAlert, Modifier.weight(1f))
                    KpiTile("User Reports", "${stats.openReports}", CrimsonAlert, Modifier.weight(1f))
                    KpiTile("Errors (24h)", "${stats.errorLogs24h}", SoftGold, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile("Conversations", "${stats.totalConversations}", TextMain, Modifier.weight(1f))
                    KpiTile("Messages", "${stats.totalMessages}", TextMain, Modifier.weight(1f))
                    KpiTile("Active Moments", "${stats.activeMoments}", GoldAccent, Modifier.weight(1f))
                }
            }
        }
        item {
            AdminCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("System Broadcast", color = SoftGold, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Send an official Spectre notice to every user's Notifications screen.", color = TextDim, fontSize = 12.sp)
                    OutlinedTextField(bTitle, { bTitle = it.take(80) }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(bBody, { bBody = it.take(300) }, label = { Text("Announcement message") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    Button(
                        onClick = { onSendBroadcast(bTitle, bBody); bTitle = ""; bBody = "" },
                        enabled = bTitle.isNotBlank() && bBody.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = ObsidianBg)
                    ) { Text("Publish Broadcast", fontWeight = FontWeight.Bold) }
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
    onSearchChange: (String) -> Unit,
    onFilterChange: (String) -> Unit,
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
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("all" to "All", "active" to "Active", "dormant" to "Dormant", "deletion_requested" to "Deletion Queue").forEach { (id, label) ->
                    FilterChip(selected = filter == id, onClick = { onFilterChange(id) }, label = { Text(label, fontSize = 11.sp) })
                }
            }
        }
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
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (u.accountStatus != "active") {
                            OutlinedButton(onClick = { onSetStatus(u.id, "active") }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Activate", color = EmeraldOk, fontSize = 11.sp) }
                        }
                        if (u.accountStatus != "dormant") {
                            OutlinedButton(onClick = { onSetStatus(u.id, "dormant") }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Dormant", color = SoftGold, fontSize = 11.sp) }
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (statusMsg.isNotBlank()) item { StatusBanner(statusMsg) }
        if (isSuperAdmin) {
            item { Text("EMAIL CHANGE APPROVALS (${emailRequests.size})", color = SoftGold, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
            if (emailRequests.isEmpty()) item { Text("No pending email change requests.", color = TextDim, fontSize = 13.sp) }
            else items(emailRequests, key = { it.id }) { req ->
                AdminCard {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("@${req.username}", color = SoftGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("From: ${req.currentEmail}", color = TextDim, fontSize = 11.sp)
                        Text("To: ${req.requestedEmail}", color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onReviewEmailRequest(req.id, true) }) { Text("Approve", color = EmeraldOk, fontSize = 11.sp) }
                            TextButton(onClick = { onReviewEmailRequest(req.id, false) }) { Text("Reject", color = CrimsonAlert, fontSize = 11.sp) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(6.dp)) }
        }
        item { Text("CLIENT SUPPORT INBOX (${supportThreads.size})", color = GoldAccent, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
        if (supportThreads.isEmpty()) item { Text("No client support messages yet.", color = TextDim, fontSize = 13.sp) }
        else items(supportThreads, key = { it.userId }) { th ->
            AdminCard {
                Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("@${th.username} · ${th.messageCount} msgs", color = SoftGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(th.lastMessage, color = TextMain, fontSize = 12.sp, maxLines = 2)
                    }
                    TextButton(onClick = { onOpenSupportThread(th) }) { Text("Reply", color = GoldAccent, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        item { Spacer(Modifier.height(6.dp)); Text("USER REPORTS (${reports.size})", color = CrimsonAlert, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
        if (reports.isEmpty()) item { Text("No open user reports.", color = TextDim, fontSize = 13.sp) }
        else items(reports, key = { it.id }) { r ->
            AdminCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("@${r.reporterUsername} reported @${r.reportedUsername}", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(r.reason.ifBlank { "No reason provided" }, color = TextDim, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onDormantReported(r.reportedId, r.id) }) { Text("Suspend User", color = CrimsonAlert, fontSize = 11.sp) }
                        TextButton(onClick = { onDismissReport(r.id) }) { Text("Dismiss", color = TextDim, fontSize = 11.sp) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(6.dp)); Text("ACTIVE MOMENTS (${moments.size})", color = GoldAccent, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
        if (moments.isEmpty()) item { Text("No active Moments.", color = TextDim, fontSize = 13.sp) }
        else items(moments, key = { it.id }) { m ->
            AdminCard {
                Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("@${m.authorUsername} · ${m.mediaType}", color = SoftGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(m.contentText.ifBlank { "[Photo Moment]" }, color = TextMain, fontSize = 13.sp, maxLines = 2)
                    }
                    IconButton(onClick = { onDeleteMoment(m.id) }) { Icon(Icons.Default.Delete, "Remove Moment", tint = CrimsonAlert) }
                }
            }
        }
    }
}

@Composable
private fun AdminSupportReplyScreen(
    thread: SupportThreadItem,
    messages: List<SupportMsg>,
    onBack: () -> Unit,
    onReply: (String) -> Unit
) {
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().background(Color(0xE80A0B0F)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = TextMain) }
            Column {
                Text("Support: @${thread.username}", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(thread.displayName, color = SoftGold, fontSize = 11.sp)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            OutlinedTextField(draft, { draft = it.take(1500) }, modifier = Modifier.weight(1f), placeholder = { Text("Reply to @${thread.username}...", color = TextDim) })
            Button(
                onClick = { if (draft.isNotBlank()) { onReply(draft); draft = "" } },
                enabled = draft.isNotBlank(),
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
