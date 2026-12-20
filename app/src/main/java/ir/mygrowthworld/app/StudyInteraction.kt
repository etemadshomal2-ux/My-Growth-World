package ir.mygrowthworld.app

internal const val STUDY_INTERACTION_IDLE_TIMEOUT_MILLIS = 120_000L

/**
 * Returns the portion of an elapsed interval that is still inside the recent-interaction window.
 * The caller supplies inactivity measured at the interval's start.
 */
internal fun calculateActiveStudyMillis(
    elapsedMillis: Long,
    idleMillis: Long,
    idleTimeoutMillis: Long = STUDY_INTERACTION_IDLE_TIMEOUT_MILLIS
): Long {
    val safeElapsed = elapsedMillis.coerceAtLeast(0L)
    val safeIdle = idleMillis.coerceAtLeast(0L)
    val safeTimeout = idleTimeoutMillis.coerceAtLeast(0L)
    val remainingActiveWindow = (safeTimeout - safeIdle).coerceAtLeast(0L)
    return minOf(safeElapsed, remainingActiveWindow)
}
