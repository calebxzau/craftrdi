package calebxzau.craftrdi.client.modcatalog.brief.database

fun main() {
    val summary = ModBriefSqliteConverter.convert()
    println("跳过转换: ${summary.skipped}")
    println("模组数: ${summary.modCount}")
    println("项目数: ${summary.projectCount}")
    println("搜索词数: ${summary.searchTermCount}")
    println("数据库大小: ${summary.outputBytes}")
    println("耗时: ${summary.elapsedMillis}ms")
    println("输出文件: ${summary.outputFile}")
}
