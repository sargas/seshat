package net.neoturbine.seshat.widget

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ReflectionStatus

/**
 * Presentation states rendered by the home-screen reflection status widget.
 *
 * Never exposes task titles, counts, or account identifiers.
 */
enum class ReflectionWidgetState(
    @param:StringRes val titleRes: Int,
    @param:StringRes val subtitleRes: Int,
    @param:StringRes val contentDescriptionRes: Int,
    @param:DrawableRes val iconRes: Int,
    @param:ColorRes val badgeBackgroundColorRes: Int,
    @param:ColorRes val badgeIconColorRes: Int,
    val opensReflection: Boolean,
) {
    MONTHLY_PENDING(
        titleRes = R.string.widget_status_monthly_title,
        subtitleRes = R.string.widget_status_monthly_subtitle,
        contentDescriptionRes = R.string.widget_status_monthly_cd,
        iconRes = R.drawable.ic_event_repeat,
        badgeBackgroundColorRes = R.color.widget_badge_monthly_bg,
        badgeIconColorRes = R.color.widget_badge_monthly_fg,
        opensReflection = true,
    ),
    DAILY_PENDING(
        titleRes = R.string.widget_status_daily_title,
        subtitleRes = R.string.widget_status_daily_subtitle,
        contentDescriptionRes = R.string.widget_status_daily_cd,
        iconRes = R.drawable.ic_menu_book_outlined,
        badgeBackgroundColorRes = R.color.widget_badge_daily_bg,
        badgeIconColorRes = R.color.widget_badge_daily_fg,
        opensReflection = true,
    ),
    CLEAR(
        titleRes = R.string.widget_status_clear_title,
        subtitleRes = R.string.widget_status_clear_subtitle,
        contentDescriptionRes = R.string.widget_status_clear_cd,
        iconRes = R.drawable.ic_seshat_mark,
        badgeBackgroundColorRes = R.color.widget_badge_neutral_bg,
        badgeIconColorRes = R.color.widget_badge_neutral_fg,
        opensReflection = false,
    ),
    SIGNED_OUT(
        titleRes = R.string.widget_status_signed_out_title,
        subtitleRes = R.string.widget_status_signed_out_subtitle,
        contentDescriptionRes = R.string.widget_status_signed_out_cd,
        iconRes = R.drawable.ic_seshat_mark,
        badgeBackgroundColorRes = R.color.widget_badge_neutral_bg,
        badgeIconColorRes = R.color.widget_badge_neutral_fg,
        opensReflection = false,
    ),
    UNAVAILABLE(
        titleRes = R.string.widget_status_unavailable_title,
        subtitleRes = R.string.widget_status_unavailable_subtitle,
        contentDescriptionRes = R.string.widget_status_unavailable_cd,
        iconRes = R.drawable.ic_cloud_off,
        badgeBackgroundColorRes = R.color.widget_badge_neutral_bg,
        badgeIconColorRes = R.color.widget_badge_neutral_fg,
        opensReflection = false,
    ),
    ;

    companion object {
        fun from(status: ReflectionStatus): ReflectionWidgetState =
            when (status) {
                ReflectionStatus.MONTHLY_PENDING -> MONTHLY_PENDING
                ReflectionStatus.DAILY_PENDING -> DAILY_PENDING
                ReflectionStatus.CLEAR -> CLEAR
            }
    }
}
