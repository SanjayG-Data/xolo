package app.xolo.routine

import app.xolo.memory.EventKind
import app.xolo.memory.MemoryEvent
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Your routine, worked out by plain code from the event log (arrived / left), not by the AI.
 * A "day" runs from 04:00 to 04:00, so working past midnight still counts as the same day.
 */
data class Routine(
    /** Usual time you first show up (median), or null if there aren't enough days yet. */
    val weekdayStart: LocalTime? = null,
    val weekendStart: LocalTime? = null,
    /** Usual time you leave for the last time that day (your "end of day"). */
    val weekdayEnd: LocalTime? = null,
    val weekendEnd: LocalTime? = null,
    /** Usual length of one sitting, in minutes. */
    val sessionMinutes: Int? = null,
    val weekdaysSeen: Int = 0,
    val weekendDaysSeen: Int = 0,
) {
    fun startOn(day: LocalDate): LocalTime? = if (Patterns.isWeekend(day)) weekendStart else weekdayStart
    fun endOn(day: LocalDate): LocalTime? = if (Patterns.isWeekend(day)) weekendEnd else weekdayEnd

    /** For the prompt and the memory screen: "usually starts around 9:05 on weekdays, ...". */
    fun describe(owner: String): String = buildList {
        weekdayStart?.let { add("usually starts around ${Patterns.clock(it)} on weekdays") }
        weekendStart?.let { add("around ${Patterns.clock(it)} at weekends") }
        weekdayEnd?.let { add("usually finishes around ${Patterns.clock(it)} on weekdays") }
        weekendEnd?.let { add("around ${Patterns.clock(it)} at weekends") }
        sessionMinutes?.let { add("usually sits for about ${Patterns.spokenMinutes(it)} at a time") }
    }.let { if (it.isEmpty()) "" else "$owner " + it.joinToString(", ") }
}

/** One day at the desk. */
data class DayAtDesk(
    val day: LocalDate,
    val firstArrived: LocalDateTime?,
    val lastLeft: LocalDateTime?,
    val minutes: Int,
    val sessions: Int,
    val longestMinutes: Int,
    val chats: Int,
)

/** "Tell me about my week." */
data class WeekSummary(
    val days: List<DayAtDesk>,
    val totalMinutes: Int,
    /** Days you were still at the desk after [Patterns.LATE_HOUR] (or well past your usual end). */
    val lateDays: Int,
    val earliest: LocalDateTime?,
    val latest: LocalDateTime?,
    val longestMinutes: Int,
    val chats: Int,
)

object Patterns {
    /** Day boundary: 04:00. */
    const val DAY_STARTS_HOUR = 4
    /** Still at the desk after this hour counts as a late day. */
    const val LATE_HOUR = 22
    /** Need this many days of a kind (weekday / weekend) before calling something "usual". */
    const val MIN_DAYS = 3

    fun isWeekend(day: LocalDate) = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY

    /** Which "day" a moment belongs to (before 04:00 counts as the day before). */
    fun dayOf(t: LocalDateTime): LocalDate = t.minusHours(DAY_STARTS_HOUR.toLong()).toLocalDate()

    fun dayOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = dayOf(local(ms, zone))

    fun local(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)

    /** Groups the log into days. */
    fun days(events: List<MemoryEvent>, zone: ZoneId = ZoneId.systemDefault()): List<DayAtDesk> =
        // A sitting counts for the day it started (arrive 02:00, leave 05:00 belongs to the night before).
        events.groupBy { e -> dayOf(if (e.kind == EventKind.LEFT && e.minutes != null) e.at - e.minutes * 60_000L else e.at, zone) }
            .toSortedMap().map { (day, list) ->
            val arrived = list.filter { it.kind == EventKind.ARRIVED }.minByOrNull { it.at }
            val lefts = list.filter { it.kind == EventKind.LEFT }
            val last = lefts.maxByOrNull { it.at }
            DayAtDesk(
                day = day,
                firstArrived = arrived?.let { local(it.at, zone) },
                lastLeft = last?.let { local(it.at, zone) },
                minutes = lefts.sumOf { it.minutes ?: 0 },
                sessions = lefts.size,
                longestMinutes = lefts.maxOfOrNull { it.minutes ?: 0 } ?: 0,
                chats = list.count { it.kind == EventKind.CHAT },
            )
        }

    /** The routine from the last weeks of the log. */
    fun routine(events: List<MemoryEvent>, zone: ZoneId = ZoneId.systemDefault()): Routine {
        val days = days(events, zone)
        val (weekend, weekday) = days.partition { isWeekend(it.day) }
        val sessions = events.filter { it.kind == EventKind.LEFT }.mapNotNull { it.minutes }.filter { it >= 5 }
        return Routine(
            weekdayStart = medianTime(weekday.mapNotNull { it.firstArrived }),
            weekendStart = medianTime(weekend.mapNotNull { it.firstArrived }),
            weekdayEnd = medianTime(weekday.mapNotNull { it.lastLeft }),
            weekendEnd = medianTime(weekend.mapNotNull { it.lastLeft }),
            sessionMinutes = if (sessions.size >= MIN_DAYS) sessions.sorted()[sessions.size / 2] else null,
            weekdaysSeen = weekday.count { it.firstArrived != null },
            weekendDaysSeen = weekend.count { it.firstArrived != null },
        )
    }

    /** The middle time of the day (counted from 04:00, so 00:30 is "late", not "early"), or null if too few. */
    fun medianTime(times: List<LocalDateTime>): LocalTime? {
        if (times.size < MIN_DAYS) return null
        val mins = times.map { ((it.hour - DAY_STARTS_HOUR + 24) % 24) * 60 + it.minute }.sorted()
        val m = mins[mins.size / 2]
        // Round to 5 minutes: "around 9:05" sounds natural.
        val rounded = ((m + 2) / 5 * 5).coerceAtMost(24 * 60 - 5)
        val total = (rounded + DAY_STARTS_HOUR * 60) % (24 * 60)
        return LocalTime.of(total / 60, total % 60)
    }

    /** The last 7 days up to [now]. */
    fun week(events: List<MemoryEvent>, routine: Routine, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): WeekSummary {
        val today = dayOf(now)
        val days = days(events, zone).filter { it.day > today.minusDays(7) && it.day <= today && it.firstArrived != null }
        val late = days.count { d ->
            val end = d.lastLeft ?: return@count false
            val usual = routine.endOn(d.day)
            val pastLateHour = end.toLocalDate() > d.day || end.hour >= LATE_HOUR
            val pastUsual = usual != null && minutesOfDay(end) - minutesOfDay(usual) >= 60
            pastLateHour || pastUsual
        }
        return WeekSummary(
            days = days,
            totalMinutes = days.sumOf { it.minutes },
            lateDays = late,
            earliest = days.mapNotNull { it.firstArrived }.minByOrNull { minutesOfDay(it) },
            latest = days.mapNotNull { it.lastLeft }.maxByOrNull { minutesOfDay(it) },
            longestMinutes = days.maxOfOrNull { it.longestMinutes } ?: 0,
            chats = days.sumOf { it.chats },
        )
    }

    /** The week as a note for the AI. */
    fun weekNote(w: WeekSummary, owner: String): String {
        if (w.days.isEmpty()) return "(You have no record of $owner at the desk in the last 7 days. Say so kindly.)"
        val day = { t: LocalDateTime -> t.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() } }
        return buildString {
            append("(What your memory says about $owner's last 7 days: at the desk on ${w.days.size} days, ")
            append("about ${spokenMinutes(w.totalMinutes)} in total")
            if (w.lateDays > 0) append(", worked late on ${w.lateDays} day${if (w.lateDays > 1) "s" else ""}")
            w.earliest?.let { append(", earliest start ${clock(it.toLocalTime())} on ${day(it)}") }
            w.latest?.let { append(", latest finish ${clock(it.toLocalTime())} on ${day(it)}") }
            if (w.longestMinutes > 0) append(", longest sitting ${spokenMinutes(w.longestMinutes)}")
            if (w.chats > 0) append(", you talked ${w.chats} time${if (w.chats > 1) "s" else ""}")
            append(". Tell $owner about the week in 2 or 3 friendly sentences, with a caring remark.)")
        }
    }

    private val weekQuestion = Regex(
        """\b(?:tell me about|how was|how's|what about|summar\w*|recap|review)\b.{0,20}\b(?:my|this|the|last) week\b""" +
            """|\bmy week\b.{0,15}\b(?:like|go|been)\b""" +
            """|\bwhat (?:did|have) i (?:do|done|been doing)\b.{0,15}\b(?:this|last|the) week\b|\bhow much (?:did i|have i) (?:work|worked|sit|sat)\b.{0,15}\bweek\b""",
        RegexOption.IGNORE_CASE,
    )

    fun isWeekQuestion(text: String) = weekQuestion.containsMatchIn(text)

    /** Minutes since 04:00 (so late evening and after-midnight times compare correctly). */
    fun minutesOfDay(t: LocalDateTime) = minutesOfDay(t.toLocalTime())
    fun minutesOfDay(t: LocalTime) = ((t.hour - DAY_STARTS_HOUR + 24) % 24) * 60 + t.minute

    fun clock(t: LocalTime) = "%d:%02d".format(t.hour, t.minute)

    fun spokenMinutes(m: Int): String {
        val h = m / 60; val r = m % 60
        return when {
            h == 0 -> "$r minute${if (r != 1) "s" else ""}"
            r == 0 -> "$h hour${if (h > 1) "s" else ""}"
            else -> "$h hour${if (h > 1) "s" else ""} $r minute${if (r != 1) "s" else ""}"
        }
    }
}
