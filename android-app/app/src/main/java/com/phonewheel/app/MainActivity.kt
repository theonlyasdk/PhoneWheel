package com.phonewheel.app

import android.Manifest
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.phonewheel.app.ui.DriveScreen
import com.phonewheel.app.ui.GamepadScreen
import com.phonewheel.app.ui.LocalWheelColors
import com.phonewheel.app.ui.PhoneWheelTheme
import com.phonewheel.app.ui.SetupCardScreen
import com.phonewheel.app.ui.SplashZoomOverlay
import com.phonewheel.app.ui.UpdatePromptDialog

class MainActivity : ComponentActivity() {
    companion object {
        private const val REQ_LOCAL_NETWORK = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView -> splashView.remove() }
        }
        super.onCreate(savedInstanceState)
        PhoneWheelRuntime.ensureInitialized(this)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        requestPeakRefreshRate()
        applyOrientation(PhoneWheelRuntime.steerSettings.flipLandscape)
        requestLocalNetworkIfNeeded()
        PhoneWheelRuntime.maybeCheckForUpdatesOnStartup(this)

        setContent {
            PhoneWheelTheme(themeMode = PhoneWheelRuntime.appSettings.themeMode) {
                val isDark = LocalWheelColors.current.isDark
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.isAppearanceLightStatusBars = !isDark
                    controller.isAppearanceLightNavigationBars = !isDark
                }
                var showSplash by remember { mutableStateOf(!PhoneWheelRuntime.hasShownLaunchSplash) }
                val splashReveal = remember {
                    mutableFloatStateOf(if (PhoneWheelRuntime.hasShownLaunchSplash) 1f else 0f)
                }
                val cfg = PhoneWheelRuntime.connectionConfig
                val isReady = cfg.setupDone && cfg.host.isNotBlank() && cfg.pairingCode.length == 6
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // Pure matrix scale-in from depth without offscreen alpha saveLayer
                                val r = splashReveal.floatValue
                                val s = 0.88f + 0.12f * r
                                scaleX = s
                                scaleY = s
                            },
                    ) {
                        if (!isReady) {
                            SetupCardScreen(
                                initialConfig = cfg,
                                haptics = PhoneWheelRuntime.haptics,
                                hasLocalNetworkPermission = PhoneWheelRuntime.hasLocalNetworkPermission,
                                onRequestLocalNetwork = { requestLocalNetworkIfNeeded() },
                                onStartDriving = { updated ->
                                    PhoneWheelRuntime.updateConnection(updated)
                                },
                            )
                        } else {
                            Crossfade(
                                targetState = PhoneWheelRuntime.isGamepadMode,
                                animationSpec = tween(durationMillis = 180),
                                label = "ModeSwitch",
                            ) { gamepadMode ->
                                if (gamepadMode) {
                                    GamepadScreen(
                                        stateHolder = PhoneWheelRuntime.stateHolder,
                                        haptics = PhoneWheelRuntime.haptics,
                                        gyroStickEnabled = PhoneWheelRuntime.gamepadGyroLeftStick,
                                        onToggleGyroStick = { PhoneWheelRuntime.setGamepadGyroStick(it) },
                                        onSwitchToWheel = { PhoneWheelRuntime.switchGamepadMode(false) },
                                        onOpenSettings = { openSettingsActivity() },
                                    )
                                } else {
                                    DriveScreen(
                                        stateHolder = PhoneWheelRuntime.stateHolder,
                                        haptics = PhoneWheelRuntime.haptics,
                                        steerSettings = PhoneWheelRuntime.steerSettings,
                                        appSettings = PhoneWheelRuntime.appSettings,
                                        layoutConfig = PhoneWheelRuntime.customLayoutConfig,
                                        presetStore = PhoneWheelRuntime.presetStore,
                                        isEditingLayout = PhoneWheelRuntime.isEditingLayout,
                                        hasLocalNetworkPermission = PhoneWheelRuntime.hasLocalNetworkPermission,
                                        onRequestLocalNetwork = { requestLocalNetworkIfNeeded() },
                                        onMoveControl = { slot, dx, dy -> PhoneWheelRuntime.moveControlSlot(slot, dx, dy) },
                                        onFinishEditingLayout = { PhoneWheelRuntime.finishLayoutEditor() },
                                        onResetLayoutOffsets = { PhoneWheelRuntime.resetLayoutOffsets() },
                                        onSelectPreset = { id -> PhoneWheelRuntime.selectPreset(id) },
                                        onSwitchToGamepad = { PhoneWheelRuntime.switchGamepadMode(true) },
                                        onOpenSettings = { openSettingsActivity() },
                                    )
                                }
                            }
                        }
                    }

                    if (showSplash) {
                        SplashZoomOverlay(
                            revealState = splashReveal,
                            onFinished = {
                                PhoneWheelRuntime.hasShownLaunchSplash = true
                                splashReveal.floatValue = 1f
                                showSplash = false
                            },
                        )
                    } else if (PhoneWheelRuntime.showUpdateDialog) {
                        UpdatePromptDialog(
                            updateState = PhoneWheelRuntime.updateState,
                            onStartDownload = { PhoneWheelRuntime.startUpdateDownload(this@MainActivity) },
                            onCancelDownload = { PhoneWheelRuntime.cancelUpdateDownload() },
                            onSkipVersion = { tag -> PhoneWheelRuntime.skipUpdateVersion(tag) },
                            onDismiss = { PhoneWheelRuntime.dismissUpdateDialog() },
                        )
                    }
                }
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
        applyOrientation(PhoneWheelRuntime.steerSettings.flipLandscape)
        if (PhoneWheelRuntime.refreshLocalNetworkPermission(this) &&
            PhoneWheelRuntime.connectionConfig.setupDone &&
            !PhoneWheelRuntime.stateHolder.isStreamingActive
        ) {
            PhoneWheelRuntime.startStreaming()
        }
    }

    override fun onStop() {
        super.onStop()
        PhoneWheelRuntime.onActivityStopped()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (PhoneWheelRuntime.appSettings.volumeKeyRecenter &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            PhoneWheelRuntime.recenterNow()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun requestLocalNetworkIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            !PhoneWheelRuntime.refreshLocalNetworkPermission(this)
        ) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK), REQ_LOCAL_NETWORK)
        }
    }

    @Deprecated("Required for standard permission callback without Fragment dependency")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCAL_NETWORK) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            PhoneWheelRuntime.onLocalNetworkPermissionResult(granted)
        }
    }

    @Suppress("DEPRECATION")
    private fun openSettingsActivity() {
        val intent = Intent(this, SettingsActivity::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivity(intent)
        } else {
            val opts = ActivityOptions.makeCustomAnimation(
                this,
                R.anim.slide_in_right,
                R.anim.slide_out_left,
            )
            startActivity(intent, opts.toBundle())
        }
    }

    private fun applyOrientation(flipLandscape: Boolean) {
        requestedOrientation = if (flipLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    private fun requestPeakRefreshRate() {
        val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return
        val currentMode = activeDisplay.mode
        val bestMode = activeDisplay.supportedModes
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxByOrNull { it.refreshRate }
            ?: return
        window.attributes = window.attributes.apply {
            preferredDisplayModeId = bestMode.modeId
            preferredRefreshRate = bestMode.refreshRate
        }
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
