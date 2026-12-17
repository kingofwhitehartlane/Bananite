package ir.mums.stufood.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.mums.stufood.ui.navigation.Screen
import ir.mums.stufood.ui.components.WelcomeBanner
import ir.mums.stufood.ui.components.WelcomeLabel // Imported for the TopAppBar
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.rememberHapticFeedback
import ir.mums.stufood.ui.components.hapticClickable
import ir.mums.stufood.R
import kotlinx.coroutines.delay // Required for the loading heartbeat

/**
 * Home / menu screen. A vertical stack of cards, each launching one feature.
 *
 * When you add new menu pages to the app, add a new HomeMenuCard here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigate: (Screen) -> Unit,
    vm: HomeViewModel = viewModel()
) {

    val animationType by vm.animationType.collectAsState()
    val bounciness by vm.bounciness.collectAsState()
    val disableAll by vm.disableAllAnimations.collectAsState() 
    val context = LocalContext.current
    val studentName by vm.studentName.collectAsState()

    val welcomeNameEnabled by vm.welcomeNameEnabled.collectAsState()
    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState(initial = true)
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)

    val effectiveAnimationType by remember(animationType, disableAll) {
        derivedStateOf { if (disableAll) "none" else animationType }
    }

    LaunchedEffect(Unit) { vm.loadStudentName() }

    Scaffold(
        topBar = {
            // Header layout is fixed left-to-right in every locale: Bananite + icon on the
            // left, the (right-to-left) welcome text on the right.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            TopAppBar(
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Group the icon and text together so they stay perfectly leveled
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {

                            Text("Bananite")

                            Icon(
                                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp) // Keeps it really tiny and neat
                            )
                        }
                        
                        Spacer(modifier = Modifier.weight(1f))
                        // CONDITIONALLY RENDER WELCOME LABEL
                        if (welcomeNameEnabled) {
                            WelcomeLabel(modifier = Modifier.absolutePadding(right = 16.dp)) // absolute: the label itself is RTL, so "end" would flip to the left
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // Moved as high as possible (top padding is 0)
                .padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Welcome block: name + prompt grouped with ZERO gap between them
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(0.dp) 
            ) {
                if (welcomeNameEnabled) {
                    WelcomeBanner(
                        studentName = studentName, 
                        animationType = effectiveAnimationType, 
                        bounciness = bounciness
                    )
                }
                Text(
                    text = "What would you like to do?",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HomeMenuCard(
                title = "Reserve Food",
                subtitle = "Pick meals for next week",
                icon = Icons.Default.CalendarMonth,
                hapticsEnabled = hapticEnabled, 
                onClick = { onNavigate(Screen.Reservation) }
            )

            HomeMenuCard(
                title = "Buy Food",
                subtitle = "Don't miss out on today's meal",
                icon = Icons.Default.Handshake,
                hapticsEnabled = hapticEnabled,
                onClick = { onNavigate(Screen.BuyFood) }
            )
            
            HomeMenuCard(
                title = "Settings",
                subtitle = "Theme, notifications & backup",
                icon = Icons.Default.Settings,
                hapticsEnabled = hapticEnabled, 
                onClick = { onNavigate(Screen.Settings) }
            )
            HomeMenuCard(
                title = "Logout",
                subtitle = "Forget this session",
                icon = Icons.AutoMirrored.Filled.Logout,
                hapticsEnabled = hapticEnabled, 
                onClick = {
                    haptic(HapticType.HEAVY)
                    vm.logout { onNavigate(Screen.Login) }
                }
            )

            // ---- SWAPPED: Disclaimer card is now FIRST ----
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .hapticClickable(
                        type = HapticType.CLICK,
                        hapticsEnabled = hapticEnabled
                    ) {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://stufood.mums.ac.ir")
                        )
                        context.startActivity(intent)
                    }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Disclaimer",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Opens in browser",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "This is an unofficial, reverse-engineered client for stufood.mums.ac.ir, " +
                                "not developed, endorsed, or supported by the university. Use at your own risk.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeMenuCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    hapticsEnabled: Boolean = true,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .hapticClickable(
                type = HapticType.CLICK,
                hapticsEnabled = hapticsEnabled
            ) { onClick() },
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .padding(4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}



