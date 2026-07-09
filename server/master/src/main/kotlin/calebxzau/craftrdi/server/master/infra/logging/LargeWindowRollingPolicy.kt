package calebxzau.craftrdi.server.master.infra.logging

import ch.qos.logback.core.rolling.FixedWindowRollingPolicy

class LargeWindowRollingPolicy : FixedWindowRollingPolicy() {
    override fun getMaxWindowSize(): Int = MAX_ARCHIVE_COUNT

    private companion object {
        const val MAX_ARCHIVE_COUNT = 255
    }
}
