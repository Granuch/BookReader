package io.github.granuch.tomesmith.reader

import android.os.BatteryManager.BATTERY_PLUGGED_AC
import android.os.BatteryManager.BATTERY_PLUGGED_DOCK
import android.os.BatteryManager.BATTERY_PLUGGED_USB
import android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS
import android.os.BatteryManager.BATTERY_STATUS_CHARGING
import android.os.BatteryManager.BATTERY_STATUS_DISCHARGING
import android.os.BatteryManager.BATTERY_STATUS_FULL
import android.os.BatteryManager.BATTERY_STATUS_NOT_CHARGING
import android.os.BatteryManager.BATTERY_STATUS_UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryTest {
    private val chargers = listOf(BATTERY_PLUGGED_AC, BATTERY_PLUGGED_USB, BATTERY_PLUGGED_WIRELESS, BATTERY_PLUGGED_DOCK)

    @Test fun everyChargerIsShown() {
        for (plugged in chargers) assertEquals(Battery(57, true), batteryOf(57, 100, plugged, BATTERY_STATUS_CHARGING))
    }

    @Test fun aFullBatteryIsShownUntilItIsUnplugged() {
        for (plugged in chargers) assertEquals(Battery(100, true), batteryOf(100, 100, plugged, BATTERY_STATUS_FULL))
        assertEquals(Battery(100, false), batteryOf(100, 100, 0, BATTERY_STATUS_FULL))
    }

    @Test fun nothingIsShownWithoutCharging() {
        for (status in listOf(BATTERY_STATUS_CHARGING, BATTERY_STATUS_DISCHARGING, BATTERY_STATUS_NOT_CHARGING, BATTERY_STATUS_UNKNOWN)) {
            assertEquals(Battery(57, false), batteryOf(57, 100, 0, status))
        }
        // On the charger, but the battery gets nothing.
        for (status in listOf(BATTERY_STATUS_DISCHARGING, BATTERY_STATUS_NOT_CHARGING, BATTERY_STATUS_UNKNOWN)) {
            assertEquals(Battery(80, false), batteryOf(80, 100, BATTERY_PLUGGED_AC, status))
        }
    }

    @Test fun theLevelIsAPartOfTheScale() {
        assertEquals(Battery(50, false), batteryOf(100, 200, 0, BATTERY_STATUS_DISCHARGING))
        assertEquals(Battery(0, true), batteryOf(0, 100, BATTERY_PLUGGED_USB, BATTERY_STATUS_CHARGING))
        assertNull(batteryOf(-1, 100, BATTERY_PLUGGED_USB, BATTERY_STATUS_CHARGING))
        assertNull(batteryOf(50, 0, BATTERY_PLUGGED_USB, BATTERY_STATUS_CHARGING))
    }
}
