package com.phonewheel.app

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.phonewheel.app.ui.PhoneWheelTheme
import com.phonewheel.app.ui.SettingsScreen

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PhoneWheelRuntime.ensureInitialized(this)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        applyOrientation(PhoneWheelRuntime.steerSettings.flipLandscape)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_OPEN,
                R.anim.slide_in_right,
                R.anim.slide_out_left,
            )
            overrideActivityTransition(
                OVERRIDE_TRANSITION_CLOSE,
                R.anim.slide_in_left,
                R.anim.slide_out_right,
            )
        }

        setContent {
            PhoneWheelTheme {
                SettingsScreen(
                    stateHolder = PhoneWheelRuntime.stateHolder,
                    haptics = PhoneWheelRuntime.haptics,
                    connectionConfig = PhoneWheelRuntime.connectionConfig,
                    steerSettings = PhoneWheelRuntime.steerSettings,
                    appSettings = PhoneWheelRuntime.appSettings,
                    layoutConfig = PhoneWheelRuntime.customLayoutConfig,
                    sensorName = PhoneWheelRuntime.sensorManager.sensorName,
                    onUpdateSteerSettings = { updated ->
                        val flipChanged = updated.flipLandscape != PhoneWheelRuntime.steerSettings.flipLandscape
                        PhoneWheelRuntime.updateSteerSettings(updated)
                        if (flipChanged) {
                            applyOrientation(updated.flipLandscape)
                        }
                    },
                    onUpdateAppSettings = { updated ->
                        PhoneWheelRuntime.updateAppSettings(updated)
                    },
                    onUpdateButtonMapping = { slot, action ->
                        PhoneWheelRuntime.updateButtonMapping(slot, action)
                    },
                    onResetButtonMappings = {
                        PhoneWheelRuntime.resetButtonMappings()
                    },
                    onLaunchLayoutEditor = {
                        PhoneWheelRuntime.startLayoutEditor()
                        finishWithTransition()
                    },
                    onResetLayoutOffsets = {
                        PhoneWheelRuntime.resetLayoutOffsets()
                    },
                    onRecenterWheel = {
                        PhoneWheelRuntime.recenterNow()
                    },
                    onSaveConnection = { cfg ->
                        PhoneWheelRuntime.updateConnection(cfg)
                        finishWithTransition()
                    },
                    onBackToDrive = { finishWithTransition() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        PhoneWheelRuntime.onActivityStarted()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
    }

    override fun onStop() {
        super.onStop()
        PhoneWheelRuntime.onActivityStopped()
    }

    @Suppress("DEPRECATION")
    private fun finishWithTransition() {
        finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
        }
    }

    private fun applyOrientation(flipLandscape: Boolean) {
        requestedOrientation = if (flipLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
