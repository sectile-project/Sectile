package dev.sectile.sdk.config

import dev.sectile.kernel.config.ConfigSection
import dev.sectile.sdk.util.parseHumanDuration
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import kotlin.time.toTimeUnit

fun ConfigSection.getDuration(key: String, unit: DurationUnit = DurationUnit.SECONDS): Duration {
    val obj = get(key)
    return obj as? Duration ?: parseHumanDuration(obj.toString(), unit.toTimeUnit(), throwsOnInvalid = true).toDuration(unit)
}

fun ConfigSection.getDuration(key: String, default: Duration, unit: DurationUnit = DurationUnit.SECONDS): Duration {
    val obj = get(key)
    if (obj is Duration) {
        return obj
    }
    if (obj is String) {
        val parseHumanDuration = parseHumanDuration(obj, unit.toTimeUnit(), throwsOnInvalid = false)
        return if (parseHumanDuration != -1L) parseHumanDuration.toDuration(unit) else default
    }
    return default
}
