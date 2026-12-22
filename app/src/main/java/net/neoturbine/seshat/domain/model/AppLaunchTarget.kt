package net.neoturbine.seshat.domain.model

/**
 * Top-level entry target requested when launching the app from an external surface such as the
 * home-screen reflection status widget.
 */
enum class AppLaunchTarget(
    val wireValue: String,
) {
    JOURNAL("journal"),
    REFLECTION("reflection"),
    ;

    companion object {
        const val EXTRA_KEY = "net.neoturbine.seshat.extra.LAUNCH_TARGET"

        fun fromWireValue(value: String?): AppLaunchTarget =
            entries.firstOrNull { it.wireValue == value } ?: JOURNAL
    }
}

/**
 * Monotonically numbered one-shot launch request delivered from the activity to the Compose shell
 * so configuration changes never replay external launch navigation.
 */
data class AppLaunchRequest(
    val id: Long,
    val target: AppLaunchTarget,
)
