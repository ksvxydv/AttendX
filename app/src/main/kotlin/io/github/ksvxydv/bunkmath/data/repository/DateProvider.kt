package io.github.ksvxydv.bunkmath.data.repository

import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** Provides the current local calendar epoch day for ViewModels and scheduling queries. */
interface DateProvider {
    fun todayEpochDay(): Long
}

/** Production [DateProvider] backed by the system default time zone. */
class SystemDateProvider @Inject constructor() : DateProvider {
    override fun todayEpochDay(): Long = LocalDate.now(ZoneId.systemDefault()).toEpochDay()
}
