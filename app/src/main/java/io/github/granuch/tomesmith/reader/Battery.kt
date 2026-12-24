package io.github.granuch.tomesmith.reader

import android.os.BatteryManager

data class Battery(val percent: Int, val charging: Boolean)

/**
 * What the phone says about its battery, in the words of [BatteryManager]; null when it does not
 * tell the level. A full battery on the charger still counts as charging, as in the status bar. A
 * phone that is plugged in but holds the charge back, to spare the battery or because the charger
 * is too weak, does not.
 */
fun batteryOf(level: Int, scale: Int, plugged: Int, status: Int): Battery? {
    if (level < 0 || scale <= 0) return null
    // "Full" alone does not say that the charger is still there.
    val charging = plugged != 0 && (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
    return Battery(level * 100 / scale, charging)
}
