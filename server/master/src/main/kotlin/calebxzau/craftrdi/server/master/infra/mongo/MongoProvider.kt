package calebxzau.craftrdi.server.master.infra.mongo

import calebxzau.craftrdi.server.master.config.DatabaseConfig
import com.mongodb.MongoClientSettings
import com.mongodb.ServerAddress
import com.mongodb.kotlin.client.coroutine.MongoClient
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import org.bson.Document
import org.bson.UuidRepresentation

class MongoProvider(config: DatabaseConfig) : AutoCloseable {
    private val client = MongoClient.create(
        MongoClientSettings.builder()
            .applyToClusterSettings {
                it.hosts(listOf(ServerAddress(config.host, config.port)))
            }
            .uuidRepresentation(UuidRepresentation.STANDARD)
            .build()
    )

    val database: MongoDatabase = client.getDatabase(config.name)

    suspend fun ping() {
        database.runCommand(Document("ping", 1))
    }

    override fun close() {
        client.close()
    }
}
