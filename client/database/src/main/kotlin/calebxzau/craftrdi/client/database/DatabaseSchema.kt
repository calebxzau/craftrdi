package calebxzau.craftrdi.client.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver

internal fun initializeDatabaseSchema(driver: SqlDriver, newDatabase: Boolean) {
    val schema = CraftRdiDatabase.Schema
    if (newDatabase) {
        schema.create(driver).value
    } else {
        val storedVersion = driver.executeQuery(
            identifier = null,
            sql = "PRAGMA user_version",
            mapper = { cursor -> QueryResult.Value(cursor.getLong(0) ?: 0L) },
            parameters = 0
        ).value
        val oldVersion = if (storedVersion == 0L) 1L else storedVersion
        if (oldVersion < schema.version) {
            schema.migrate(driver, oldVersion, schema.version).value
        }
    }
    driver.execute(null, "PRAGMA foreign_keys = ON", 0).value
    driver.execute(null, "PRAGMA user_version = ${schema.version}", 0).value
}
