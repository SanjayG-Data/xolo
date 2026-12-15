package app.xolo.memory

/** Kinds of things in the event log. Never images, audio or full conversations. */
enum class EventKind(val label: String) {
    ARRIVED("arrived"),
    LEFT("left"),
    CHAT("talked"),
}

data class MemoryEvent(val id: Long, val at: Long, val kind: EventKind, val detail: String, val minutes: Int?)

/** Something Xolo knows about you. [source]: "told" (you said "remember…") or "noticed" (5c). */
data class Fact(val id: Long, val at: Long, val text: String, val source: String)

/** A timer, alarm or reminder waiting to ring. [kind] is a skills.AlarmKind name. */
data class StoredAlarm(val id: Long, val at: Long, val kind: String, val label: String, val seconds: Long?)

/** One night's diary entry. [day] = "2026-12-15" (a day runs from 04:00 to 04:00). */
data class DiaryEntry(val id: Long, val day: String, val text: String)

/** A piece of an imported note (long notes are split into pieces for searching). */
data class NotePiece(val id: Long, val at: Long, val title: String, val text: String)
