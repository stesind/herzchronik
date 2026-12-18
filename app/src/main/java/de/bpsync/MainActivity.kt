package de.bpsync

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.bpsync.data.AppLocale
import de.bpsync.ui.BpSyncTheme
import de.bpsync.ui.MainScreen
import de.bpsync.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()
    private val openSettingsNonce = mutableIntStateOf(0)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (intent?.action == Intent.ACTION_APPLICATION_PREFERENCES) {
            openSettingsNonce.intValue++
        }
        setContent {
            val themeMode by vm.themeMode.collectAsStateWithLifecycle()
            BpSyncTheme(themeMode = themeMode) {
                Surface { MainScreen(vm, openSettingsNonce = openSettingsNonce.intValue) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_APPLICATION_PREFERENCES) {
            openSettingsNonce.intValue++
        }
    }

    override fun onResume() {
        super.onResume()
        // Nach Rückkehr aus den Health-Connect-Einstellungen Status neu prüfen.
        vm.refreshHc()
    }
}
