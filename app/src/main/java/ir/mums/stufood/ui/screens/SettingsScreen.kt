package ir.mums.stufood.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.mums.stufood.BuildConfig
import ir.mums.stufood.R
import ir.mums.stufood.ui.navigation.Screen
// --- IMPORT HAPTIC UTILITIES ---
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.hapticClickable
import ir.mums.stufood.ui.components.rememberHapticFeedback
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    onNavigate: (Screen) -> Unit,
    vm: SettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    val view = LocalView.current // Used for the Master Switch Bypass
    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState(initial = true)
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)
    val hasSavedLogin by vm.hasSavedLogin.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbarHost = remember { SnackbarHostState() }

    // Destructive action — guarded by a confirm dialog, same pattern used for
    // cancel-reservation / cancel-exchange on the Reservation screen, rather than
    // firing immediately on tap.
    var showResetConfirm by remember { mutableStateOf(false) }
    // Long-press on the reset button: extra options (forget login / per-section resets).
    var showResetOptions by remember { mutableStateOf(false) }
    // Second-step confirmation for the destructive "forget saved login" option.
    var showForgetConfirm by remember { mutableStateOf(false) }
    // Clearing the stored food history (the history ID itself now lives on the Food History screen).
    val historyCount by vm.historyEntryCount.collectAsState()
    var showClearHistoryConfirm by remember { mutableStateOf(false) }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            icon = { Icon(Icons.Default.RestartAlt, contentDescription = null) },
            title = { Text("Reset all settings?") },
            text = { Text("This will restore theme, animation, notification, and haptic preferences to their defaults. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    haptic(HapticType.HEAVY)
                    vm.resetToDefaults()
                    showResetConfirm = false
                }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    showResetConfirm = false
                }) { Text("Cancel") }
            }
        )
    }

    // ---- Long-press options: forget the saved login, or reset one section ----
    if (showResetOptions) {
        ResetOptionsDialog(
            hasSavedLogin = hasSavedLogin,
            historyCount = historyCount,
            haptic = haptic,
            onForgetLogin = {
                showResetOptions = false
                showForgetConfirm = true
            },
            onClearHistory = {
                showResetOptions = false
                showClearHistoryConfirm = true
            },
            onResetSection = { section ->
                when (section) {
                    ResetSection.THEME -> vm.resetThemeSettings()
                    ResetSection.NOTIFICATIONS -> vm.resetNotificationSettings()
                    ResetSection.ANIMATIONS -> vm.resetAnimationSettings()
                    ResetSection.UPDATES -> vm.resetUpdateSettings()
                }
            },
            onDismiss = { showResetOptions = false }
        )
    }

    // ---- Confirm before clearing the stored food history ----
    if (showClearHistoryConfirm) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            icon = {
                Icon(
                    Icons.Default.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Clear food history?") },
            text = {
                Text(
                    "Every meal saved on this device ($historyCount) will be deleted. " +
                        "Your reservations on the site are not touched, and the history " +
                        "starts filling up again the next time you open Reserve Food. " +
                        "This can't be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptic(HapticType.HEAVY)
                        vm.clearFoodHistory()
                        showClearHistoryConfirm = false
                        scope.launch { snackbarHost.showSnackbar("Food history cleared") }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Clear history", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    showClearHistoryConfirm = false
                }) { Text("Cancel") }
            }
        )
    }

    // ---- Confirm before wiping the remembered credentials ----
    if (showForgetConfirm) {
        AlertDialog(
            onDismissRequest = { showForgetConfirm = false },
            icon = {
                Icon(
                    Icons.Default.PersonOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Forget saved login?") },
            text = {
                Text(
                    "The student ID and password remembered on this device will be deleted, " +
                        "so the login screen starts empty next time.\n" +
                        "Your current session stays signed in — use Logout on the home screen to end it."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptic(HapticType.HEAVY)
                        vm.forgetSavedLogin()
                        showForgetConfirm = false
                        scope.launch { snackbarHost.showSnackbar("Saved login removed from this device") }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Forget login", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    showForgetConfirm = false
                }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = {
                        haptic(HapticType.CLICK) // Respects the toggle
                        onNavigate(Screen.Home)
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
            // ---- Scrollable area ----
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // 1. Logo + name + version (GitHub link)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/kingofwhitehartlane/Bananite")
                            )
                            context.startActivity(intent)
                        }
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "App Logo",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(72.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Bananite",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Thin),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 2. Sub menus
                SettingsGroup(
                    items = listOf(
                        { SubMenuItem("Food History", Icons.Default.History, hapticEnabled) { onNavigate(Screen.FoodHistory) } },
                        { SubMenuItem("Theme & Color", Icons.Default.Palette, hapticEnabled) { onNavigate(Screen.ThemeSettings) } },
                        { SubMenuItem("Notifications", Icons.Default.Notifications, hapticEnabled) { onNavigate(Screen.NotificationSettings) } },
                        { SubMenuItem("Animations", Icons.Default.Animation, hapticEnabled) { onNavigate(Screen.AnimationSettings) } },
                        { SubMenuItem("Releases & Issues", Icons.Default.NewReleases, hapticEnabled) { onNavigate(Screen.ReleasesSettings) } }
                    )
                )

                // 3. Haptic master switch
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Vibration, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Haptic Feedback", style = MaterialTheme.typography.bodyLarge)
                    }
                    Switch(
                        checked = hapticEnabled,
                        onCheckedChange = { newValue ->
                            view.performHapticFeedback(
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                    android.view.HapticFeedbackConstants.CLOCK_TICK
                                } else {
                                    android.view.HapticFeedbackConstants.VIRTUAL_KEY
                                }
                            )
                            vm.setHapticFeedbackEnabled(newValue)
                        }
                    )
                }

                // 4. Heads up card (moved from Home)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Heads up",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Your phone must not be connected to foreign VPN for the app to reach stufood.mums.ac.ir",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // ---- Pinned at the bottom, outside the scroll area ----
            // Tap = the original "reset everything" confirm dialog (unchanged).
            // Long-press = the extra options dialog (forget login / per-section resets).
            // Built as a Surface + combinedClickable (the same pattern as the Buy Food
            // circle toggles) so both gestures work reliably with a single ripple,
            // while keeping the exact filled-button look.
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
                    .defaultMinSize(minWidth = 58.dp, minHeight = 40.dp)
                    .clip(ButtonDefaults.shape)
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = "Reset all settings",
                        onLongClickLabel = "More reset options",
                        onClick = {
                            haptic(HapticType.CLICK)
                            showResetConfirm = true
                        },
                        onLongClick = {
                            haptic(HapticType.HEAVY)
                            showResetOptions = true
                        }
                    ),
                shape = ButtonDefaults.shape,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Row(
                    modifier = Modifier.padding(ButtonDefaults.ContentPadding),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Reset All Settings to Default")
                    Spacer(Modifier.width(6.dp))
                    // Small "hold me" hint: long-press opens the extra reset options.
                    Icon(
                        Icons.Default.TouchApp,
                        contentDescription = "Hold for more reset options",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.65f)
                    )
                }
            }
            Text(
                "Tap to reset everything · Hold for single-section resets & saved login",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            )
        }
    }
}

/** The settings sub-menus that can be reset individually from the long-press dialog. */
private enum class ResetSection(
    val title: String,
    val icon: ImageVector
) {
    THEME("Theme & Color", Icons.Default.Palette),
    NOTIFICATIONS("Notifications", Icons.Default.Notifications),
    ANIMATIONS("Animations", Icons.Default.Animation),
    UPDATES("Releases & Issues", Icons.Default.NewReleases)
}

/**
 * Long-press dialog on the reset button. The destructive "forget saved login"
 * option sits on top in bold error colours; below it, each settings sub-menu can
 * be reset on its own. Section resets apply immediately and show a check so the
 * user can reset several in one go; the dialog stays open until "Done".
 *
 * The "Food history ID" option used to live here; it now sits at the bottom of the
 * Food History screen itself. Clearing the stored history stays here.
 */
@Composable
private fun ResetOptionsDialog(
    hasSavedLogin: Boolean,
    historyCount: Int,
    haptic: (HapticType) -> Unit,
    onForgetLogin: () -> Unit,
    onClearHistory: () -> Unit,
    onResetSection: (ResetSection) -> Unit,
    onDismiss: () -> Unit
) {
    val resetDone = remember { mutableStateMapOf<ResetSection, Boolean>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.RestartAlt, contentDescription = null) },
        title = { Text("Reset options", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "These are separate from the normal reset — tapping the button still " +
                        "resets all settings and keeps your login.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // ---- Forget saved login: bold, danger-coloured, always on top ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (hasSavedLogin) 1f else 0.5f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .clickable(enabled = hasSavedLogin) {
                            haptic(HapticType.HEAVY)
                            onForgetLogin()
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.PersonOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Forget saved login",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            if (hasSavedLogin) "Delete the remembered student ID & password"
                            else "No login is saved on this device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    if (hasSavedLogin) {
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                        )
                    }
                }

                // ---- Clearing what is stored (the history ID itself is on the Food History screen) ----
                HistoryOptionRow(
                    icon = Icons.Default.DeleteSweep,
                    title = "Clear food history",
                    subtitle = if (historyCount > 0) "Delete the $historyCount meals saved on this device"
                    else "Nothing is saved yet",
                    danger = true,
                    enabled = historyCount > 0,
                    haptic = haptic,
                    onClick = onClearHistory
                )

                Spacer(Modifier.height(4.dp))
                Text(
                    "Reset one section",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                // ---- Per-section resets ----
                ResetSection.entries.forEach { section ->
                    val done = resetDone[section] == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                haptic(if (done) HapticType.TICK else HapticType.SUCCESS)
                                onResetSection(section)
                                resetDone[section] = true
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                contentDescription = "Reset done",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                haptic(HapticType.CLICK)
                onDismiss()
            }) { Text("Done") }
        }
    )
}

/** A row of the long-press dialog for the food history options (below "Forget saved login"). */
@Composable
private fun HistoryOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    danger: Boolean,
    enabled: Boolean,
    haptic: (HapticType) -> Unit,
    onClick: () -> Unit
) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (danger) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            )
            .clickable(enabled = enabled) {
                haptic(if (danger) HapticType.HEAVY else HapticType.CLICK)
                onClick()
            }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = tint
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (danger) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (enabled) {
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = tint.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SettingsGroup(
    items: List<@Composable () -> Unit>
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        items.forEachIndexed { index, item ->
            item()
            if (index < items.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }
    }
}

@Composable
private fun SubMenuItem(
    title: String,
    icon: ImageVector,
    hapticEnabled: Boolean, // Inherited from parent
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Pass the state into the custom modifier
            .hapticClickable(
                type = HapticType.CLICK,
                hapticsEnabled = hapticEnabled,
                onClick = onClick
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}