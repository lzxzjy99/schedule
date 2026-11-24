package com.lzx21.schedule.platform.time

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import java.time.Clock
import java.time.LocalDateTime
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** A fresh snapshot on collection, then system minute/date/clock changes; no background timer. */
fun timetableTime(context: Context, clock: Clock = Clock.system(BitAcademicCalendar.zone)): Flow<LocalDateTime> = callbackFlow {
    val schoolClock = clock.withZone(BitAcademicCalendar.zone)
    fun publish() { trySend(LocalDateTime.now(schoolClock)) }
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { publish() }
    }
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_TIME_TICK)
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_DATE_CHANGED)
        addAction(Intent.ACTION_TIMEZONE_CHANGED)
    }
    if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    else context.registerReceiver(receiver, filter) // All actions above are protected system broadcasts.
    publish()
    awaitClose { context.unregisterReceiver(receiver) }
}.distinctUntilChanged()
