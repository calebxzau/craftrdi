package calebxzau.craftrdi.server.master.account

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class PasswordFailureLimiter {
    private val windows = ConcurrentHashMap<UUID, FailureWindow>()

    fun isBlocked(accountId: UUID): Boolean {
        val window = windows[accountId] ?: return false
        if (window.isExpired()) {
            windows.remove(accountId, window)
            return false
        }
        return window.count >= MAX_FAILURES
    }

    fun recordFailure(accountId: UUID) {
        val now = System.currentTimeMillis()
        windows.compute(accountId) { _, current ->
            if (current == null || current.isExpired(now)) {
                FailureWindow(firstFailureAtMillis = now, count = 1)
            } else {
                current.copy(count = current.count + 1)
            }
        }
    }

    fun clear(accountId: UUID) {
        windows.remove(accountId)
    }

    private data class FailureWindow(
        val firstFailureAtMillis: Long,
        val count: Int
    ) {
        fun isExpired(now: Long = System.currentTimeMillis()): Boolean =
            now - firstFailureAtMillis >= WINDOW_MILLIS
    }

    companion object {
        private const val MAX_FAILURES = 5
        private const val WINDOW_MILLIS = 10 * 60 * 1000L
    }
}
