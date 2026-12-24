package com.sanayu.music.partner

import android.content.Context
import androidx.annotation.ArrayRes
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sanayu.music.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** The three moments of the day the app nudges someone to think of the other. */
internal enum class DailyNote(val at: LocalTime, @param:ArrayRes val lines: Int) {
    Morning(LocalTime.of(9, 0), R.array.daily_morning),
    Afternoon(LocalTime.of(14, 0), R.array.daily_afternoon),
    Night(LocalTime.of(21, 30), R.array.daily_night),
}

/** How long from [now] until the next [at]: today if it's still to come, otherwise tomorrow. */
internal fun untilNext(at: LocalTime, now: LocalDateTime): Duration {
    val today = now.toLocalDate().atTime(at)
    return Duration.between(now, if (today.isAfter(now)) today else today.plusDays(1))
}

/** Works out on the phone alone; nothing is sent anywhere. */
class DailyNoteWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun partnerRepository(): PartnerRepository
        fun partnerNotifications(): PartnerNotifications
    }

    override suspend fun doWork(): Result {
        val note = DailyNote.entries.firstOrNull { it.name == inputData.getString(NOTE) } ?: return Result.success()
        val dependencies = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
        val partner = dependencies.partnerRepository().partner.first()
        val name = partner.name
        if (!partner.joined || !partner.dailyNotes || name == null) return Result.success()
        val now = LocalDateTime.now()
        // A phone that was off all morning shouldn't be wished good morning in the evening.
        val late = ChronoUnit.MINUTES.between(now.toLocalDate().atTime(note.at), now)
        if (late !in -30..150) return Result.success()
        val lines = applicationContext.resources.getStringArray(note.lines)
        val (title, text) = lines[now.dayOfYear % lines.size].split("|").let { it[0] to it.getOrElse(1) { "" } }
        dependencies.partnerNotifications().showDailyNote(title.replace("%s", name), text.replace("%s", name))
        return Result.success()
    }

    companion object {
        private const val NOTE = "note"

        /** Safe to call at every start: what is already planned stays as it is. */
        fun plan(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            for (note in DailyNote.entries) {
                val name = "daily_note_${note.name}"
                if (!on) {
                    work.cancelUniqueWork(name)
                    continue
                }
                val request = PeriodicWorkRequestBuilder<DailyNoteWorker>(Duration.ofDays(1))
                    .setInitialDelay(untilNext(note.at, LocalDateTime.now()))
                    .setInputData(workDataOf(NOTE to note.name))
                    .build()
                work.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
    }
}
