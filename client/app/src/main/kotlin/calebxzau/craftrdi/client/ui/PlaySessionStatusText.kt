package calebxzau.craftrdi.client.ui

import calebxzau.craftrdi.client.play.PlaySessionStatus

fun PlaySessionStatus.displayName(): String = when (this) {
    PlaySessionStatus.PREPARING -> "准备中"
    PlaySessionStatus.CANCELLING -> "正在取消"
    PlaySessionStatus.RUNNING -> "运行中"
    PlaySessionStatus.STOPPING -> "正在结束"
    PlaySessionStatus.EXITED -> "已退出"
    PlaySessionStatus.FAILED -> "启动失败"
    PlaySessionStatus.CANCELLED -> "已取消"
}
