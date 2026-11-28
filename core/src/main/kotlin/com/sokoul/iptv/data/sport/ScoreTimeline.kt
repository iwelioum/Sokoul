package com.sokoul.iptv.data.sport

/** What the score bar over a live channel says at one moment. */
data class ScoreLine(val home: String, val away: String, val score: String?, val clock: String?, val status: EventStatus)

/**
 * "Match my video" (sports-center 4.2): a stream runs behind the provider's data, so the bar shows what was read
 * [delayMs] ago. Until something that old exists it shows nothing: never ahead of the picture.
 */
class ScoreTimeline(private val keepMs: Long = 5 * 60_000L) {
    private val read = ArrayList<Pair<Long, ScoreLine>>()

    fun add(line: ScoreLine, at: Long) {
        read += at to line
        // The newest entry older than what is kept stays: it is still what a long delay shows.
        while (read.size > 1 && read[1].first <= at - keepMs) read.removeAt(0)
    }

    fun shown(now: Long, delayMs: Long): ScoreLine? = read.lastOrNull { it.first <= now - delayMs }?.second

    fun clear() = read.clear()

    companion object {
        /** The delays offered, in seconds. */
        val DELAYS = listOf(0, 15, 30, 45, 60, 90, 120)

        fun delay(stored: String?): Int = stored?.toIntOrNull()?.takeIf { it in DELAYS } ?: 30
        fun next(seconds: Int): Int = DELAYS[(DELAYS.indexOf(seconds) + 1) % DELAYS.size]
    }
}
