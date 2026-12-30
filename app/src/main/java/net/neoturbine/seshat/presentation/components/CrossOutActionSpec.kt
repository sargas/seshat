package net.neoturbine.seshat.presentation.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.neoturbine.seshat.R

internal data class CrossOutActionSpec(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
)

internal fun crossOutActionSpec(isCrossedOut: Boolean): CrossOutActionSpec =
    if (isCrossedOut) {
        CrossOutActionSpec(labelRes = R.string.action_restore, iconRes = R.drawable.ic_undo)
    } else {
        CrossOutActionSpec(labelRes = R.string.action_cross_out, iconRes = R.drawable.ic_strikethrough)
    }
