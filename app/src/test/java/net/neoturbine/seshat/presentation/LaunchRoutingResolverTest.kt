package net.neoturbine.seshat.presentation

import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.ReflectionStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchRoutingResolverTest {
    @Test
    fun `non-reflection launch targets always resolve to NONE`() {
        ReflectionStatus.entries.forEach { status ->
            assertEquals(
                LaunchRoutingAction.NONE,
                resolveLaunchRoutingAction(
                    target = AppLaunchTarget.JOURNAL,
                    hasLoadError = false,
                    reflectionStatus = status,
                ),
            )
            assertEquals(
                LaunchRoutingAction.NONE,
                resolveLaunchRoutingAction(
                    target = AppLaunchTarget.JOURNAL,
                    hasLoadError = true,
                    reflectionStatus = status,
                ),
            )
        }
    }

    @Test
    fun `reflection launch with load error resolves to OPEN_FEED`() {
        ReflectionStatus.entries.forEach { status ->
            assertEquals(
                LaunchRoutingAction.OPEN_FEED,
                resolveLaunchRoutingAction(
                    target = AppLaunchTarget.REFLECTION,
                    hasLoadError = true,
                    reflectionStatus = status,
                ),
            )
        }
    }

    @Test
    fun `reflection launch maps reflection status to expected destination`() {
        assertEquals(
            LaunchRoutingAction.OPEN_MONTHLY_REFLECTION,
            resolveLaunchRoutingAction(
                target = AppLaunchTarget.REFLECTION,
                hasLoadError = false,
                reflectionStatus = ReflectionStatus.MONTHLY_PENDING,
            ),
        )
        assertEquals(
            LaunchRoutingAction.OPEN_DAILY_REFLECTION,
            resolveLaunchRoutingAction(
                target = AppLaunchTarget.REFLECTION,
                hasLoadError = false,
                reflectionStatus = ReflectionStatus.DAILY_PENDING,
            ),
        )
        assertEquals(
            LaunchRoutingAction.OPEN_FEED_ALREADY_CAUGHT_UP,
            resolveLaunchRoutingAction(
                target = AppLaunchTarget.REFLECTION,
                hasLoadError = false,
                reflectionStatus = ReflectionStatus.CLEAR,
            ),
        )
    }
}
