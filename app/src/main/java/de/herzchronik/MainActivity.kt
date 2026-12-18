package de.herzchronik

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
import de.herzchronik.data.AppLocale
import de.herzchronik.ui.HerzChronikTheme
import de.herzchronik.ui.MainScreen
import de.herzchronik.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()
    private val openSettingsNonce = mutableIntStateOf(0)
    private val openPrivacyNonce = mutableIntStateOf(0)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            val themeMode by vm.themeMode.collectAsStateWithLifecycle()
            HerzChronikTheme(themeMode = themeMode) {
                Surface {
                    MainScreen(
                        vm = vm,
                        openSettingsNonce = openSettingsNonce.intValue,
                        openPrivacyNonce = openPrivacyNonce.intValue,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_APPLICATION_PREFERENCES -> openSettingsNonce.intValue++
            ACTION_SHOW_PERMISSIONS_RATIONALE,
            ACTION_VIEW_PERMISSION_USAGE,
            -> openPrivacyNonce.intValue++
        }
    }

    companion object {
        private const val ACTION_SHOW_PERMISSIONS_RATIONALE = "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"
        private const val ACTION_VIEW_PERMISSION_USAGE = "android.intent.action.VIEW_PERMISSION_USAGE"
    }

    override fun onResume() {
        super.onResume()
        // Nach Rückkehr aus den Health-Connect-Einstellungen Status neu prüfen.
        vm.refreshHc()
    }
}
