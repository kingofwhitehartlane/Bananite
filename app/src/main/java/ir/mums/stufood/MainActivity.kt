package ir.mums.stufood

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import ir.mums.stufood.ui.navigation.Screen
import ir.mums.stufood.ui.screens.*
import ir.mums.stufood.ui.screens.settings.*
import ir.mums.stufood.ui.screens.reservation.ReservationHost
import ir.mums.stufood.ui.theme.BananiteTheme
import ir.mums.stufood.data.UpdateManager
import ir.mums.stufood.ui.components.ObtainiumAccent
import ir.mums.stufood.util.AppLinks
import ir.mums.stufood.util.Obtainium

/**
 * Single-activity host. Navigation is just a `when` on a Screen enum — small enough
 * that pulling in Navigation-Compose would be more ceremony than it's worth.
 *
 * As you add more menu pages, add more branches here.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            App()
        }
    }

    override fun onResume() {
        super.onResume()
        // The session often ends while the app sits in the background.
        BananiteApp.instance.repository.requestSessionCheck()
    }
}

/** Persists a [Screen] across activity recreation by saving its route string. */
private val ScreenSaver = Saver<Screen, String>(
    save = { it.route },
    restore = { Screen.fromRoute(it) ?: Screen.Login }
)

/** Screens that are useless without a logged-in session. */
private val sessionScreens = setOf<Screen>(Screen.Home, Screen.Reservation, Screen.BuyFood)

@Composable
private fun App() {
    // Collect theme preferences
    val prefs = BananiteApp.instance.userPrefs
    val themeMode by prefs.themeMode.collectAsState(initial = "system")
    val pureBlack by prefs.pureBlack.collectAsState(initial = false)
    val colorSchemeType by prefs.colorScheme.collectAsState(initial = "dynamic")
    val persianFont by prefs.persianFont.collectAsState(initial = "sahel")
    
    val loggedIn = BananiteApp.instance.repository.isLoggedIn()
    // rememberSaveable: `remember` is wiped when the activity is recreated (rotation).
    var currentScreen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(if (loggedIn) Screen.Home else Screen.Login)
    }
    var settingsOrigin by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Home) }
    // Notification settings can be opened from Settings or from the Buy Food popup; back returns there.
    var notificationOrigin by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Settings) }

    // The site ended the session: go to the login screen from wherever we are. The second
    // check covers process death (cookies live in memory only), including a later "back"
    // from Settings to a screen that needs a session.
    val sessionExpired by BananiteApp.instance.repository.sessionExpired.collectAsState()
    LaunchedEffect(sessionExpired, currentScreen) {
        if (sessionExpired) {
            currentScreen = Screen.Login
        } else if (currentScreen in sessionScreens && !BananiteApp.instance.repository.isLoggedIn()) {
            currentScreen = Screen.Login
        }
    }

    // Data management can also be opened from Food History ("Back up first"); back returns there.
    var dataOrigin by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Settings) }

    BackHandler(enabled = currentScreen != Screen.Home && currentScreen != Screen.Login) {
        currentScreen = when (currentScreen) {
            Screen.Reservation      -> Screen.Home
            Screen.Settings         -> settingsOrigin
            Screen.BuyFood          -> Screen.Home
            Screen.FoodHistory      -> Screen.Settings
            Screen.ThemeSettings    -> Screen.Settings
            Screen.NotificationSettings -> notificationOrigin
            Screen.AnimationSettings -> Screen.Settings
            Screen.ReleasesSettings -> Screen.Settings
            Screen.DataManagement   -> dataOrigin
            else                    -> Screen.Home
        }
    }

    BananiteTheme(
        themeMode = themeMode,
        pureBlack = pureBlack,
        colorSchemeType = colorSchemeType,
        persianFontId = persianFont
    ) {
        UpdatePrompt()
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screenTransition"
        ) { screen ->
            when (screen) {
                Screen.Login -> LoginScreen(
                    onLoggedIn = { currentScreen = Screen.Home },
                    onOpenSettings = {
                        settingsOrigin = Screen.Login
                        currentScreen = Screen.Settings
                    }
                )
                Screen.Home -> HomeScreen(onNavigate = { target ->
                    if (target == Screen.Settings) settingsOrigin = Screen.Home
                    currentScreen = target
                })
                Screen.Settings -> SettingsScreen(onNavigate = { target ->
                    // SettingsScreen's back arrow calls onNavigate(Screen.Home)
                    if (target == Screen.NotificationSettings) notificationOrigin = Screen.Settings
                    if (target == Screen.DataManagement) dataOrigin = Screen.Settings
                    currentScreen = if (target == Screen.Home) settingsOrigin else target
                })
                Screen.Reservation -> ReservationHost(onBack = { currentScreen = Screen.Home })
                Screen.FoodHistory -> FoodHistoryScreen(
                    onBack = { currentScreen = Screen.Settings },
                    onOpenBackup = {
                        dataOrigin = Screen.FoodHistory
                        currentScreen = Screen.DataManagement
                    }
                )
                Screen.ThemeSettings -> ThemeSettingsScreen(onBack = { currentScreen = Screen.Settings })
                Screen.NotificationSettings -> NotificationSettingsScreen(
                    onBack = { currentScreen = notificationOrigin },
                    // Coming from the Buy Food popup: jump down to the Buy food options.
                    scrollToBuyFood = notificationOrigin == Screen.BuyFood
                )
                Screen.AnimationSettings -> AnimationSettingsScreen(onBack = { currentScreen = Screen.Settings })
                Screen.ReleasesSettings -> ReleasesSettingsScreen(onBack = { currentScreen = Screen.Settings })
                Screen.DataManagement -> DataManagementScreen(
                    onBack = { currentScreen = dataOrigin },
                    openBackup = dataOrigin == Screen.FoodHistory
                )
                Screen.BuyFood -> BuyFoodScreen(
                    onBack = { currentScreen = Screen.Home },
                    onOpenNotificationSettings = {
                        notificationOrigin = Screen.BuyFood
                        currentScreen = Screen.NotificationSettings
                    }
                )
            }
        }
    }
}

@Composable
private fun UpdatePrompt() {
    val context = LocalContext.current
    val mgr = BananiteApp.instance.updateManager
    val state by mgr.state.collectAsState()
    var dismissedVersion by rememberSaveable { mutableStateOf<String?>(null) }
    val obtainiumInstalled = remember { Obtainium.isInstalled(context) }

    LaunchedEffect(Unit) { mgr.autoCheckOnLaunch() }

    val s = state
    if (s is UpdateManager.State.Available && s.auto && dismissedVersion != s.release.versionName) {
        val dismiss = { dismissedVersion = s.release.versionName }

        Dialog(
            onDismissRequest = dismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                tonalElevation = AlertDialogDefaults.TonalElevation,
                modifier = Modifier.padding(horizontal = 32.dp).widthIn(min = 280.dp, max = 560.dp)
            ) {
                Column(modifier = Modifier.padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 12.dp)) {
                    Text("Update available", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Bananite ${s.release.versionName} is available.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))

                    if (!obtainiumInstalled) {
                        Button(
                            onClick = {
                                dismiss()
                                AppLinks.open(context, AppLinks.OBTAINIUM_GUIDE)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ObtainiumAccent,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth().padding(end = 8.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_obtainium),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Setup Obtainium")
                        }
                    }

                    val prefs = BananiteApp.instance.userPrefs
                    val scope = rememberCoroutineScope()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    prefs.saveAutoUpdateEnabled(false)
                                    dismiss()
                                }
                            }
                        ) { Text("Don't check") }

                        TextButton(onClick = dismiss) { Text("Later") }

                        TextButton(
                            onClick = {
                                dismiss()
                                if (!(obtainiumInstalled && Obtainium.launch(context))) {
                                    mgr.openDownload(s.release)
                                }
                            }
                        ) { Text(if (obtainiumInstalled) "Open Obtainium" else "Download") }
                    }
                }
            }
        }
    }
}
