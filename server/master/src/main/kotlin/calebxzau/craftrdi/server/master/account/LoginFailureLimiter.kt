package calebxzau.craftrdi.server.master.account

import org.bson.types.ObjectId
import java.util.concurrent.ConcurrentHashMap

class LoginFailureLimiter {
    private val windows = ConcurrentHashMap<ObjectId, FailureWindow>()

    fun isBlocked(accountId: ObjectId): Boolean {
        val window = windows[accountId] ?: return false
        if (window.isExpired()) {
            windows.remove(accountId, window)
            return false
        }
        return window.count >= MAX_FAILURES
    }

    fun recordFailure(accountId: ObjectId) {
        val now = System.currentTimeMillis()
        windows.compute(accountId) { _, current ->
            if (current == null || current.isExpired(now)) {
                FailureWindow(firstFailureAtMillis = now, count = 1)
            } else {
                current.copy(count = current.count + 1)
            }
        }
    }

    fun clear(accountId: ObjectId) {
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
        private const val WINDOW_MILLIS = 60 * 60 * 1000L
    }
}
