package com.examos.data.repository

import com.examos.core.model.AttemptStatus
import com.examos.core.model.ExamAttempt
import com.examos.core.model.ExamCategory
import com.examos.core.model.ExamProfile
import com.examos.core.model.TestMode
import org.junit.Assert.assertEquals
import org.junit.Test

class TimerReconciliationTest {

    private fun sampleAttempt() = ExamAttempt(
        id = "att_timer",
        profileId = "p1",
        blueprintId = "bp1",
        title = "Resilience Test",
        testMode = TestMode.FULL_LENGTH_MOCK,
        examProfileSnapshot = ExamProfile(
            id = "e1",
            name = "UPSC CSE",
            shortName = "UPSC",
            category = ExamCategory.CIVIL_SERVICES_DEFENCE,
            durationMinutes = 60,
            totalQuestions = 10,
            maxMarks = 20.0
        ),
        questionSnapshots = emptyList(),
        responses = emptyMap(),
        status = AttemptStatus.IN_PROGRESS,
        startedAtEpochMs = 1_000_000L,
        startedElapsedRealtimeMs = 500_000L,
        lastHeartbeatEpochMs = 1_600_000L, // 10 min elapsed
        lastHeartbeatElapsedRealtimeMs = 1_100_000L,
        accumulatedActiveMs = 600_000L,
        totalDurationMs = 3_600_000L // 60 min total
    )

    @Test
    fun `reconciles remaining time monotonically when device clock jumps without reboot`() {
        val attempt = sampleAttempt()
        // Monotonic elapsed moved forward by 5 minutes (300_000ms), even if wall clock changed!
        val (acc, rem) = TimerReconciler.compute(
            attempt = attempt,
            nowEpochMs = 9_999_999L,
            nowElapsedRealtimeMs = 1_400_000L
        )
        assertEquals(900_000L, acc)
        assertEquals(2_700_000L, rem)
    }

    @Test
    fun `reconciles elapsed time via persisted wall-clock delta after device reboot`() {
        val attempt = sampleAttempt()
        // Device rebooted: elapsedRealtime reset to 45_000ms (< 1_100_000L), wall clock moved 20 min (1_200_000ms)
        val (acc, rem) = TimerReconciler.compute(
            attempt = attempt,
            nowEpochMs = 2_800_000L,
            nowElapsedRealtimeMs = 45_000L
        )
        assertEquals(1_800_000L, acc)
        assertEquals(1_800_000L, rem)
    }
}
