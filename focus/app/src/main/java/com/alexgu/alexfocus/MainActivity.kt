package com.alexgu.alexfocus

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Every screen. The ones with `tab` are in the bottom bar; the others open from a card on Home. */
enum class Page(val title: String, val tab: Boolean = false) {
    Home("Home", tab = true),
    Focus("Focus", tab = true),
    Lifting("Lifting", tab = true),
    Trading("Trading", tab = true),
    Settings("Settings", tab = true),
    Jobs("Job applications"),
    Zetamac("Zetamac"),
    Chess("Chess.com rating"),
}

class MainActivity : ComponentActivity() {
    /** Goes up each time the app comes back to the front or a permission answer arrives, so screens re-check things. */
    private var resumeCount by mutableIntStateOf(0)

    private val notificationRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { resumeCount += 1 }

    fun askForNotifications() {
        // Before Android 13 notifications need no permission, so there is nothing to ask.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AlexFocusTheme { AppRoot(resumeCount) } }
    }

    override fun onResume() {
        super.onResume()
        resumeCount += 1
        // After the phone restarted or the app was killed, a running timer needs its covering service again.
        FocusController.resumeIfRunning(this)
    }
}

@Composable
private fun AppRoot(resumeCount: Int) {
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var loginVersion by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = page != Page.Home) { page = Page.Home }
    Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            if (!page.tab) TextLink("‹ Home", colors.blue) { page = Page.Home }
            Text(
                page.title,
                color = colors.label,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 24.dp, bottom = 16.dp),
            )
            val openSettings = { page = Page.Settings }
            when (page) {
                Page.Home -> HomeScreen(resumeCount, loginVersion, onOpen = { page = it })
                Page.Focus -> FocusScreen(resumeCount)
                Page.Lifting -> LiftingScreen()
                Page.Trading -> TradingScreen(resumeCount, loginVersion, onOpenSettings = openSettings)
                Page.Settings -> SettingsScreen(resumeCount, onLoggedInChanged = { loginVersion += 1 })
                Page.Jobs, Page.Zetamac, Page.Chess -> DashboardScreen(page, resumeCount, loginVersion, openSettings)
            }
            Box(Modifier.padding(bottom = 24.dp))
        }
        HorizontalDivider(color = colors.separator)
        Row(Modifier.fillMaxWidth().background(colors.card), horizontalArrangement = Arrangement.SpaceEvenly) {
            Page.entries.filter { it.tab }.forEach { entry ->
                Text(
                    entry.title,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clickable { page = entry }
                        .padding(vertical = 18.dp),
                    color = if (entry == page) colors.blue else colors.secondary,
                    fontSize = 14.sp,
                    fontWeight = if (entry == page) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
