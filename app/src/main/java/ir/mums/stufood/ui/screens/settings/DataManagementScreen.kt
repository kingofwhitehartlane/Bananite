package ir.mums.stufood.ui.screens.settings

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.mums.stufood.data.BackupKind
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.rememberHapticFeedback
import java.text.DateFormat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Date

/** The settings sub-menus that can be reset one at a time. */
private enum class ResetSection(
    val title: String,
    val icon: ImageVector
) {
    THEME("Theme & Color", Icons.Default.Palette),
    NOTIFICATIONS("Notifications", Icons.Default.Notifications),
    ANIMATIONS("Animations", Icons.Default.Animation),
    UPDATES("Releases & Issues", Icons.Default.NewReleases)
}

private fun backupIcon(kind: BackupKind): ImageVector = when (kind) {
    BackupKind.ALL -> Icons.Default.DoneAll
    BackupKind.SETTINGS -> Icons.Default.Settings
    BackupKind.USER -> Icons.Default.Person
    BackupKind.TABLE -> Icons.Default.TableChart
}

private fun backupFileName(kind: BackupKind): String {
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
    return "bananite-backup-${kind.fileTag}-$stamp.json"
}

/**
 * Settings → Reset & Backup.
 *
 *  - Reset: "Reset all settings" on top (tap = confirm), with an arrow that drops down the
 *    single-section resets. Below it, forgetting the saved login and clearing the food history.
 *  - Backup: one dropdown (All / Settings & preferences / User / Local history) that writes a
 *    file the user picks, plus "Restore from backup file".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataManagementScreen(
    onBack: () -> Unit,
    /** Arrive with the backup options already open ("Back up first" from another screen). */
    openBackup: Boolean = false,
    vm: DataManagementViewModel = viewModel()
) {
    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState(initial = true)
    val animationsEnabled by vm.animationsEnabled.collectAsState(initial = true)
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)
    val hasSavedLogin by vm.hasSavedLogin.collectAsState()
    val historyCount by vm.historyEntryCount.collectAsState()
    val busy by vm.busy.collectAsState()
    val pendingRestore by vm.pendingRestore.collectAsState()
    val snackbarHost = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.messages.collect { snackbarHost.showSnackbar(it) } }

    // Destructive actions are guarded by a confirm dialog.
    var showResetConfirm by remember { mutableStateOf(false) }
    var showForgetConfirm by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }

    // Dropdowns
    var sectionsOpen by rememberSaveable { mutableStateOf(false) }
    var backupOpen by rememberSaveable { mutableStateOf(false) }
    // The check marks reflect the saved settings, not what was tapped here.
    val themeDefault by vm.themeIsDefault.collectAsState(initial = false)
    val notificationsDefault by vm.notificationsAreDefault.collectAsState(initial = false)
    val animationsDefault by vm.animationsAreDefault.collectAsState(initial = false)
    val updatesDefault by vm.updatesAreDefault.collectAsState(initial = false)
    var sectionToReset by rememberSaveable { mutableStateOf<ResetSection?>(null) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    // Backup: a kind that includes the password is confirmed first, then the file picker opens.
    var backupWarning by remember { mutableStateOf<BackupKind?>(null) }
    var pendingKind by rememberSaveable { mutableStateOf<BackupKind?>(null) }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val kind = pendingKind
        pendingKind = null
        if (uri != null && kind != null) vm.backup(kind, uri)
    }
    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        // "*/*": file managers often label a .json file as plain text or a generic binary.
        if (uri != null) vm.prepareRestore(uri)
    }
    fun startBackup(kind: BackupKind) {
        pendingKind = kind
        createLauncher.launch(backupFileName(kind))
    }

    val enter = if (animationsEnabled) fadeIn() + expandVertically() else EnterTransition.None
    val exit = if (animationsEnabled) fadeOut() + shrinkVertically() else ExitTransition.None

    // Opens the backup options and brings them into view (the backup card is the last one).
    fun showBackup() {
        backupOpen = true
        scope.launch {
            delay(350) // let the list expand first, so the scroll has somewhere to go
            if (animationsEnabled) scrollState.animateScrollTo(scrollState.maxValue)
            else scrollState.scrollTo(scrollState.maxValue)
        }
    }
    LaunchedEffect(Unit) { if (openBackup) showBackup() }

    // ---------------------------------------------------------------- dialogs

    sectionToReset?.let { section ->
        ConfirmDialog(
            icon = section.icon,
            title = "Reset ${section.title}?",
            text = "The settings in this section go back to their defaults. This can't be undone.",
            confirmLabel = "Reset",
            danger = false,
            haptic = haptic,
            onConfirm = {
                haptic(HapticType.SUCCESS)
                when (section) {
                    ResetSection.THEME -> vm.resetThemeSettings()
                    ResetSection.NOTIFICATIONS -> vm.resetNotificationSettings()
                    ResetSection.ANIMATIONS -> vm.resetAnimationSettings()
                    ResetSection.UPDATES -> vm.resetUpdateSettings()
                }
                sectionToReset = null
            },
            onDismiss = { sectionToReset = null }
        )
    }

    if (showResetConfirm) {
        ConfirmDialog(
            icon = Icons.Default.RestartAlt,
            title = "Reset all settings?",
            text = "This will restore theme, animation, notification, and haptic preferences to their defaults. " +
                "Your saved login and food history are kept. This can't be undone.",
            confirmLabel = "Reset",
            danger = false,
            haptic = haptic,
            onConfirm = {
                haptic(HapticType.HEAVY)
                vm.resetToDefaults()
                showResetConfirm = false
            },
            onBackupFirst = {
                showResetConfirm = false
                showBackup()
            },
            onDismiss = { showResetConfirm = false }
        )
    }

    if (showForgetConfirm) {
        ConfirmDialog(
            icon = Icons.Default.PersonOff,
            title = "Forget saved login?",
            text = "The student ID and password remembered on this device will be deleted, " +
                "so the login screen starts empty next time.\n" +
                "Your current session stays signed in — use Logout on the home screen to end it.",
            confirmLabel = "Forget login",
            danger = true,
            haptic = haptic,
            onConfirm = {
                haptic(HapticType.HEAVY)
                vm.forgetSavedLogin()
                showForgetConfirm = false
            },
            onBackupFirst = {
                showForgetConfirm = false
                showBackup()
            },
            onDismiss = { showForgetConfirm = false }
        )
    }

    if (showClearHistoryConfirm) {
        ConfirmDialog(
            icon = Icons.Default.DeleteSweep,
            title = "Clear food history?",
            text = "Every meal saved on this device ($historyCount) will be deleted. " +
                "Your reservations on the site are not touched, and the history " +
                "starts filling up again the next time you open Reserve Food. " +
                "This can't be undone.",
            confirmLabel = "Clear history",
            danger = true,
            haptic = haptic,
            onConfirm = {
                haptic(HapticType.HEAVY)
                vm.clearFoodHistory()
                showClearHistoryConfirm = false
            },
            onBackupFirst = {
                showClearHistoryConfirm = false
                showBackup()
            },
            onDismiss = { showClearHistoryConfirm = false }
        )
    }

    backupWarning?.let { kind ->
        ConfirmDialog(
            icon = Icons.Default.Warning,
            title = "This backup contains your password",
            text = "The file will hold your student ID and password as readable text, " +
                "not encrypted. Keep it somewhere private and don't share it.",
            confirmLabel = "Continue",
            danger = true,
            haptic = haptic,
            onConfirm = {
                backupWarning = null
                startBackup(kind)
            },
            onDismiss = { backupWarning = null }
        )
    }

    pendingRestore?.let { pending ->
        val p = pending.preview
        AlertDialog(
            onDismissRequest = { vm.cancelRestore() },
            icon = { Icon(Icons.Default.Restore, contentDescription = null) },
            title = { Text("Restore this backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val made = if (p.createdAt > 0L) {
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.createdAt))
                    } else null
                    if (made != null) {
                        Text(
                            "Made $made" + if (p.appVersion.isNotBlank()) " (version ${p.appVersion})" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (p.settings) Text("• Settings are replaced by the ones in the file.")
                    if (p.user) Text("• The saved login and food history ID are replaced.")
                    if (p.table) {
                        Text(
                            "• ${p.meals} saved ${if (p.meals == 1) "meal is" else "meals are"} merged in. Newer entries win and nothing is deleted."
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    haptic(HapticType.SUCCESS)
                    vm.confirmRestore()
                }) { Text("Restore", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    vm.cancelRestore()
                }) { Text("Cancel") }
            }
        )
    }

    // ---------------------------------------------------------------- screen

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reset & Backup") },
                navigationIcon = {
                    IconButton(onClick = {
                        haptic(HapticType.CLICK)
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ============================ RESET & CLEAR ============================
                SectionLabel("Reset & clear", MaterialTheme.colorScheme.error)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    // Reset all (tap) + arrow that drops down the single-section resets.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    haptic(HapticType.CLICK)
                                    showResetConfirm = true
                                }
                                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Icon(Icons.Default.RestartAlt, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Reset all settings",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    "Back to defaults. Login and history are kept.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = {
                            haptic(HapticType.TICK)
                            sectionsOpen = !sectionsOpen
                        }) {
                            Icon(
                                if (sectionsOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (sectionsOpen) "Hide single-section resets" else "Reset one section"
                            )
                        }
                    }
                    AnimatedVisibility(visible = sectionsOpen, enter = enter, exit = exit) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                "Reset one section",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp)
                            )
                            ResetSection.entries.forEach { section ->
                                val done = when (section) {
                                    ResetSection.THEME -> themeDefault
                                    ResetSection.NOTIFICATIONS -> notificationsDefault
                                    ResetSection.ANIMATIONS -> animationsDefault
                                    ResetSection.UPDATES -> updatesDefault
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptic(HapticType.TICK)
                                            if (done) {
                                                scope.launch {
                                                    snackbarHost.showSnackbar("${section.title} is already at its defaults")
                                                }
                                            } else {
                                                sectionToReset = section
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Icon(
                                        section.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        section.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (done) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "At default settings",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    DataRow(
                        icon = Icons.Default.PersonOff,
                        title = "Forget saved login",
                        subtitle = if (hasSavedLogin) "Delete the remembered student ID & password"
                        else "No login is saved on this device",
                        danger = true,
                        enabled = hasSavedLogin,
                        onClick = {
                            haptic(HapticType.HEAVY)
                            showForgetConfirm = true
                        }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    DataRow(
                        icon = Icons.Default.DeleteSweep,
                        title = "Clear food history",
                        subtitle = if (historyCount > 0) "Delete the $historyCount meals saved on this device"
                        else "Nothing is saved yet",
                        danger = true,
                        enabled = historyCount > 0,
                        onClick = {
                            haptic(HapticType.HEAVY)
                            showClearHistoryConfirm = true
                        }
                    )
                }

                Spacer(Modifier.height(8.dp))

                // ================================ BACKUP ================================
                SectionLabel("Backup", MaterialTheme.colorScheme.primary)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    DataRow(
                        icon = Icons.Default.Backup,
                        title = "Back up to a file",
                        subtitle = "Choose what to save",
                        danger = false,
                        enabled = !busy,
                        onClick = {
                            haptic(HapticType.TICK)
                            backupOpen = !backupOpen
                        },
                        trailing = {
                            Icon(
                                if (backupOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (backupOpen) "Hide backup options" else "Show backup options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                    AnimatedVisibility(visible = backupOpen, enter = enter, exit = exit) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                .padding(vertical = 4.dp)
                        ) {
                            BackupKind.entries.forEach { kind ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (busy) 0.5f else 1f)
                                        .clickable(enabled = !busy) {
                                            haptic(HapticType.CLICK)
                                            if (kind.includesUser) backupWarning = kind else startBackup(kind)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Icon(
                                        backupIcon(kind),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(kind.title, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            kind.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    DataRow(
                        icon = Icons.Default.Restore,
                        title = "Restore from backup file",
                        subtitle = "You will see what it contains before anything changes",
                        danger = false,
                        enabled = !busy,
                        onClick = {
                            haptic(HapticType.CLICK)
                            openLauncher.launch(arrayOf("*/*"))
                        }
                    )
                }
                Text(
                    "Backups are plain files you keep yourself. The User option stores your " +
                        "password as readable text, so keep that file private.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = color,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

/** One tappable row of a card. [danger] paints it in the error colour. */
@Composable
private fun DataRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    danger: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val accent = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = accent)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (danger) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (trailing != null) {
            trailing()
        } else if (enabled) {
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = accent.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun ConfirmDialog(
    icon: ImageVector,
    title: String,
    text: String,
    confirmLabel: String,
    danger: Boolean,
    haptic: (HapticType) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onBackupFirst: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (danger) MaterialTheme.colorScheme.error else LocalContentColor.current
            )
        },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(text)
                if (onBackupFirst != null) {
                    OutlinedButton(
                        onClick = {
                            haptic(HapticType.CLICK)
                            onBackupFirst()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Back up first")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (danger) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                }
            ) { Text(confirmLabel, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = {
                haptic(HapticType.CLICK)
                onDismiss()
            }) { Text("Cancel") }
        }
    )
}
