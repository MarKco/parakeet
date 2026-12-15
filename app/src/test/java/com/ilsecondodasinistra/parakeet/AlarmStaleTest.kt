package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.alarm.AlarmReceiver
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmStaleTest {
    private val armed = 1_000_000_000_000L
    private val minute = 60_000L

    @Test fun anAlarmOnTimeOrABitLateRings() {
        assertFalse(AlarmReceiver.isStale(armed, armed))
        assertFalse(AlarmReceiver.isStale(armed, armed + 3 * minute))
        assertFalse(AlarmReceiver.isStale(armed, armed + AlarmReceiver.STALE_MILLIS))
    }

    @Test fun anAlarmDeliveredLongAfterItsMomentIsALeftover() {
        assertTrue(AlarmReceiver.isStale(armed, armed + AlarmReceiver.STALE_MILLIS + 1))
        assertTrue(AlarmReceiver.isStale(armed, armed + 16 * 60 * minute)) // the clock jumped to the evening
    }

    @Test fun anAlarmArmedBeforeTheMomentWasRecordedNeverGoesStale() {
        assertFalse(AlarmReceiver.isStale(0L, armed + 100 * 60 * minute))
    }

    @Test fun aClockSetBackIsNotStale() {
        assertFalse(AlarmReceiver.isStale(armed, armed - 5 * minute))
    }
}
