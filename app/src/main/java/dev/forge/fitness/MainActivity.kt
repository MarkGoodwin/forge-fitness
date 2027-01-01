package dev.forge.fitness

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.forge.fitness.data.ThemeMode
import dev.forge.fitness.ui.ForgeRoot
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.theme.ForgeTheme

class MainActivity : ComponentActivity() {
    /** Where a widget or notification asked to go. Cleared once handled. */
    private var destination by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); destination = intent.data?.schemeSpecificPart }

    companion object {
        const val GO_TODAY = "today"
        const val GO_WORKOUT = "workout"
        const val GO_START = "start/"
        /** The data URI also keeps each widget button's pending intent distinct. */
        fun intent(context: Context, go: String) = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("forge", go, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as ForgeApp
        if (savedInstanceState == null) destination = intent.data?.schemeSpecificPart
        setContent {
            val settings by app.settings.flow.collectAsStateWithLifecycle(null)
            val s = settings ?: return@setContent
            val dark = when (s.theme) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
            }
            CompositionLocalProvider(LocalSettings provides s) { ForgeTheme(s.theme, s.accent) { ForgeRoot(app, destination, { destination = null }) } }
        }
    }
}
