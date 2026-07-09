package calebxzau.craftrdi.server.master.account

import calebxzau.craftrdi.shared.model.account.AccountClothDto
import com.mongodb.MongoWriteException
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.`in`
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.Updates
import com.mongodb.client.model.Updates.combine
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId
import java.util.UUID

class AccountRepository(
    database: MongoDatabase
) {
    private val collection = database.getCollection<AccountDocument>("account")

    suspend fun ensureIndexes() {
        collection.createIndex(
            Indexes.ascending("name"),
            IndexOptions().unique(true).name(NAME_INDEX)
        )
        collection.createIndex(
            Indexes.ascending("qq"),
            IndexOptions().unique(true).name(QQ_INDEX)
        )
    }

    suspend fun insert(account: AccountDocument) {
        collection.insertOne(account)
    }

    suspend fun findById(id: ObjectId): AccountDocument? =
        collection.find(eq("_id", id)).firstOrNull()

    suspend fun findByName(name: String): AccountDocument? =
        collection.find(eq("name", name)).firstOrNull()

    suspend fun findByQq(qq: String): AccountDocument? =
        collection.find(eq("qq", qq)).firstOrNull()

    suspend fun findByIds(ids: List<ObjectId>): List<AccountDocument> =
        if (ids.isEmpty()) emptyList() else collection.find(`in`("_id", ids)).toList()

    suspend fun findByNames(names: List<String>): List<AccountDocument> =
        if (names.isEmpty()) emptyList() else collection.find(`in`("name", names)).toList()

    suspend fun findByLogin(usr: String): AccountDocument? {
        if (ObjectId.isValid(usr)) {
            findById(ObjectId(usr))?.let { return it }
        }
        return findByQq(usr) ?: findByName(usr)
    }

    suspend fun updateCloth(id: ObjectId, cloth: AccountClothDto) {
        collection.updateOne(eq("_id", id), Updates.set(AccountDocument::cloth.name, cloth))
    }

    suspend fun updateProfile(id: ObjectId, name: String?, qq: String?, pwd: String?) {
        val updates = buildList {
            name?.let { add(Updates.set(AccountDocument::name.name, it)) }
            qq?.let { add(Updates.set(AccountDocument::qq.name, it)) }
            pwd?.let { add(Updates.set(AccountDocument::pwd.name, it)) }
        }
        if (updates.isNotEmpty()) {
            collection.updateOne(eq("_id", id), combine(updates))
        }
    }

    suspend fun updateMsa(id: ObjectId, msid: UUID, cloth: AccountClothDto) {
        collection.updateOne(
            eq("_id", id),
            combine(
                Updates.set(AccountDocument::msid.name, msid),
                Updates.set(AccountDocument::cloth.name, cloth)
            )
        )
    }

    suspend fun updatePassword(id: ObjectId, pwd: String) {
        collection.updateOne(eq("_id", id), Updates.set(AccountDocument::pwd.name, pwd))
    }

    companion object {
        const val NAME_INDEX = "account_name_unique"
        const val QQ_INDEX = "account_qq_unique"
    }
}

class AuthLogRepository(
    database: MongoDatabase
) {
    private val collection = database.getCollection<AuthLogDocument>("auth_log")

    suspend fun insert(log: AuthLogDocument) {
        collection.insertOne(log)
    }
}

data class AccountDocument(
    @BsonId val id: ObjectId = ObjectId(),
    val name: String,
    val qq: String,
    val pwd: String,
    val msid: UUID? = null,
    val cloth: AccountClothDto
)

data class AuthLogDocument(
    val id: ObjectId = ObjectId(),
    val accountId: ObjectId,
    val ip: String,
    val userAgent: String?
)

fun MongoWriteException.duplicateFieldMessage(): String? {
    val text = message ?: return null
    return when {
        AccountRepository.NAME_INDEX in text -> "昵称被占用"
        AccountRepository.QQ_INDEX in text -> "QQ被占用"
        "name" in text -> "昵称被占用"
        "qq" in text -> "QQ被占用"
        else -> null
    }
}
