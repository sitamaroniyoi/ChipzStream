package com.lagradost.cloudstream3.utils

import com.lagradost.cloudstream4.viewmodels.GithubUpdatePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipzUpdatePolicyTest {

    @Test
    fun isRemoteVersionNewer_detectsUpgradeAndPreventsDowngrade() {
        assertTrue(GithubUpdatePolicy.isRemoteVersionNewer("ChipzStream-1.6.0", "1.5.1"))
        assertTrue(GithubUpdatePolicy.isRemoteVersionNewer("v1.10.0", "1.9.9"))
        assertFalse(GithubUpdatePolicy.isRemoteVersionNewer("ChipzStream-1.6.0", "1.6.0"))
        assertFalse(GithubUpdatePolicy.isRemoteVersionNewer("ChipzStream-1.5.1", "1.6.0"))
    }

    @Test
    fun shouldRunAutoCheck_enforcesSixHourCooldownAndRetriesAfterFailure() {
        val cooldown = GithubUpdatePolicy.AUTO_CHECK_COOLDOWN_MS
        assertTrue(GithubUpdatePolicy.shouldRunAutoCheck(lastSuccessMs = 0L, nowMs = 1_000L))
        assertFalse(
            GithubUpdatePolicy.shouldRunAutoCheck(
                lastSuccessMs = 1_000L,
                nowMs = 1_000L + cooldown - 1L
            )
        )
        assertTrue(
            GithubUpdatePolicy.shouldRunAutoCheck(
                lastSuccessMs = 1_000L,
                nowMs = 1_000L + cooldown
            )
        )
    }
}
