package com.azuredevid.cassy

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.azuredevid.cassy.core.hardware.BluetoothPrinterClient
import com.azuredevid.cassy.core.hardware.PrinterPort9100Manager
import com.azuredevid.cassy.core.hardware.UnifiedEscPosPrinter
import com.azuredevid.cassy.core.security.SessionManager
import com.azuredevid.cassy.domain.repository.PrinterSettingsRepository
import com.azuredevid.cassy.ui.components.CassyStartupSplash
import com.azuredevid.cassy.ui.navigation.CassyNavHost
import com.azuredevid.cassy.ui.navigation.CassyRoute
import com.azuredevid.cassy.ui.theme.CassyTheme
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class MainActivity : FragmentActivity() {

    private val printerManager: PrinterPort9100Manager by inject()
    private val bluetoothPrinter: BluetoothPrinterClient by inject()
    private val printerSettings: PrinterSettingsRepository by inject()
    private val sessionManager: SessionManager by inject()
    private var startRoute by mutableStateOf<CassyRoute?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { startRoute == null }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            val existing = sessionManager.awaitLoaded()
            startRoute = if (existing?.isAuthenticated == true) {
                CassyRoute.PosCashier
            } else {
                CassyRoute.StorePairing
            }
        }

        setContent {
            CassyTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val initial = startRoute
                    if (initial == null) {
                        CassyStartupSplash()
                    } else {
                        val navController = rememberNavController()
                        CassyNavHost(
                            navController = navController,
                            startDestination = initial,
                            sessionManager = sessionManager,
                            onOpenCashDrawer = {
                                lifecycleScope.launch {
                                    val config = printerSettings.getConfig()
                                    val endpoint = config.cashierEndpoint()
                                    if (endpoint == null) {
                                        Toast.makeText(
                                            this@MainActivity,
                                            getString(R.string.printer_error_not_configured),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@launch
                                    }
                                    if (!config.cashDrawerEnabled) {
                                        Toast.makeText(
                                            this@MainActivity,
                                            getString(R.string.printer_cash_drawer_disabled),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@launch
                                    }
                                    UnifiedEscPosPrinter(printerManager, bluetoothPrinter)
                                        .openCashDrawer(endpoint)
                                        .onSuccess {
                                            Toast.makeText(
                                                this@MainActivity,
                                                getString(R.string.drawer_open_success),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        .onFailure {
                                            Toast.makeText(
                                                this@MainActivity,
                                                getString(R.string.printer_lan_unreachable),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                }
                            },
                            onShowPairingToast = { storeName ->
                                Toast.makeText(
                                    this@MainActivity,
                                    getString(R.string.pairing_connected_toast, storeName),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        )
                    }
                }
            }
        }
    }
}
