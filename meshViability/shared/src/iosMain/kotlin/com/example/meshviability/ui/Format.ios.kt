package com.example.meshviability.ui

import platform.Foundation.*

actual fun localUtcOffsetMs(epochMs: Long): Long {
    val date = NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0)
    return NSTimeZone.localTimeZone.secondsFromGMTForDate(date) * 1000L
}
