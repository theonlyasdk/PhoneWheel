package com.phonewheel.app.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.phonewheel.app.R

enum class CarIconType {
    CLUTCH,
    HORN,
    LIGHTS,
    SHIFT_UP,
    SHIFT_DOWN,
    CAMERA,
    HANDBRAKE,
    LOCK,
    ENGINE,
    EXIT_CAR,
    MENU,
    SETTINGS,
    STEERING,
    CALIBRATE,
    WIFI,
    PEDALS,
    GAMEPAD,
    LAYOUT,
    HAPTICS,
    DISPLAY,
    INFO,
    EXTERNAL,
    PRESETS,
    ARROW_LEFT,
    PLUS,
    COPY,
    ROTATE_CCW,
    PENCIL,
}

/** Official Lucide stroke icons (imported from lucide-static SVG as Android Vector Drawables). */
@Composable
fun CarControlIcon(
    type: CarIconType,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
) {
    val resId = when (type) {
        CarIconType.CLUTCH -> R.drawable.ic_lucide_clutch
        CarIconType.HORN -> R.drawable.ic_lucide_horn
        CarIconType.LIGHTS -> R.drawable.ic_lucide_lights
        CarIconType.SHIFT_UP -> R.drawable.ic_lucide_shift_up
        CarIconType.SHIFT_DOWN -> R.drawable.ic_lucide_shift_down
        CarIconType.CAMERA -> R.drawable.ic_lucide_camera
        CarIconType.HANDBRAKE -> R.drawable.ic_lucide_handbrake
        CarIconType.LOCK -> R.drawable.ic_lucide_lock
        CarIconType.ENGINE -> R.drawable.ic_lucide_engine
        CarIconType.EXIT_CAR -> R.drawable.ic_lucide_exit_car
        CarIconType.MENU -> R.drawable.ic_lucide_menu
        CarIconType.SETTINGS -> R.drawable.ic_lucide_settings
        CarIconType.STEERING -> R.drawable.ic_lucide_steering
        CarIconType.CALIBRATE -> R.drawable.ic_lucide_calibrate
        CarIconType.WIFI -> R.drawable.ic_lucide_wifi
        CarIconType.PEDALS -> R.drawable.ic_lucide_pedals
        CarIconType.GAMEPAD -> R.drawable.ic_lucide_gamepad
        CarIconType.LAYOUT -> R.drawable.ic_lucide_layout
        CarIconType.HAPTICS -> R.drawable.ic_lucide_haptics
        CarIconType.DISPLAY -> R.drawable.ic_lucide_display
        CarIconType.INFO -> R.drawable.ic_lucide_info
        CarIconType.EXTERNAL -> R.drawable.ic_lucide_external
        CarIconType.PRESETS -> R.drawable.ic_lucide_presets
        CarIconType.ARROW_LEFT -> R.drawable.ic_lucide_arrow_left
        CarIconType.PLUS -> R.drawable.ic_lucide_plus
        CarIconType.COPY -> R.drawable.ic_lucide_copy
        CarIconType.ROTATE_CCW -> R.drawable.ic_lucide_rotate_ccw
        CarIconType.PENCIL -> R.drawable.ic_lucide_pencil
    }

    Icon(
        painter = painterResource(id = resId),
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size),
    )
}
