package calebxzau.craftrdi.server.master.account

import calebxzau.craftrdi.shared.model.account.AccountClothDto
import calebxzau.craftrdi.shared.model.system.HwSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ColumnType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertReturning
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.postgresql.util.PSQLException
import java.util.UUID

class AccountRepository {
    fun insert(account: NewAccount): AccountRecord = translateUniqueViolation {
        AccountTable.insertReturning {
            it[name] = account.name
            it[qq] = account.qq
            it[pwd] = account.pwd
            it[msid] = account.msid
            it[isSlim] = account.cloth.isSlim
            it[skin] = account.cloth.skin
            it[cape] = account.cloth.cape
        }.single().toAccountRecord()
    }

    fun findById(id: UUID): AccountRecord? =
        AccountTable.selectAll()
            .where { AccountTable.id eq id }
            .singleOrNull()
            ?.toAccountRecord()

    fun findByIdForUpdate(id: UUID): AccountRecord? =
        AccountTable.selectAll()
            .where { AccountTable.id eq id }
            .forUpdate()
            .singleOrNull()
            ?.toAccountRecord()

    fun findByName(name: String): AccountRecord? =
        AccountTable.selectAll()
            .where { AccountTable.name eq name }
            .singleOrNull()
            ?.toAccountRecord()

    fun findByQq(qq: String): AccountRecord? =
        AccountTable.selectAll()
            .where { AccountTable.qq eq qq }
            .singleOrNull()
            ?.toAccountRecord()

    fun findByQqForUpdate(qq: String): AccountRecord? =
        AccountTable.selectAll()
            .where { AccountTable.qq eq qq }
            .forUpdate()
            .singleOrNull()
            ?.toAccountRecord()

    fun findByIds(ids: List<UUID>): List<AccountRecord> =
        if (ids.isEmpty()) {
            emptyList()
        } else {
            AccountTable.selectAll()
                .where { AccountTable.id inList ids }
                .map { it.toAccountRecord() }
        }

    fun findByNames(names: List<String>): List<AccountRecord> =
        if (names.isEmpty()) {
            emptyList()
        } else {
            AccountTable.selectAll()
                .where { AccountTable.name inList names }
                .map { it.toAccountRecord() }
        }

    fun findByLogin(usr: String): AccountRecord? {
        runCatching { UUID.fromString(usr) }.getOrNull()?.let { id ->
            findById(id)?.let { return it }
        }
        return findByQq(usr) ?: findByName(usr)
    }

    fun updateCloth(id: UUID, cloth: AccountClothDto) {
        AccountTable.update({ AccountTable.id eq id }) {
            it[isSlim] = cloth.isSlim
            it[skin] = cloth.skin
            it[cape] = cloth.cape
        }
    }

    fun updateProfile(id: UUID, name: String?, qq: String?, pwd: String?) {
        translateUniqueViolation {
            AccountTable.update({ AccountTable.id eq id }) {
                name?.let { value -> it[AccountTable.name] = value }
                qq?.let { value -> it[AccountTable.qq] = value }
                pwd?.let { value -> it[AccountTable.pwd] = value }
            }
        }
    }

    fun updateMsa(id: UUID, msid: UUID, cloth: AccountClothDto) {
        translateUniqueViolation {
            AccountTable.update({ AccountTable.id eq id }) {
                it[AccountTable.msid] = msid
                it[isSlim] = cloth.isSlim
                it[skin] = cloth.skin
                it[cape] = cloth.cape
            }
        }
    }

    fun updatePassword(id: UUID, pwd: String) {
        AccountTable.update({ AccountTable.id eq id }) {
            it[AccountTable.pwd] = pwd
        }
    }

    fun delete(id: UUID): Boolean =
        AccountTable.deleteWhere { AccountTable.id eq id } == 1
}

class AuthLogRepository {
    fun insert(log: AuthLogRecord) {
        AuthLogTable.insert {
            it[accountId] = log.accountId
            it[ip] = log.ip
            it[hwSpec] = log.hwSpec?.let { spec -> authLogJson.encodeToString(spec) }
        }
    }
}

data class NewAccount(
    val name: String,
    val qq: String,
    val pwd: String,
    val msid: UUID? = null,
    val cloth: AccountClothDto
)

data class AccountRecord(
    val id: UUID,
    val name: String,
    val qq: String,
    val pwd: String,
    val msid: UUID?,
    val cloth: AccountClothDto
)

data class AuthLogRecord(
    val accountId: UUID,
    val ip: String,
    val hwSpec: HwSpec?
)

class AccountUniqueViolation(
    val field: AccountUniqueField,
    cause: Throwable
) : RuntimeException(cause)

enum class AccountUniqueField {
    NAME,
    QQ,
    MSID
}

private object AccountTable : Table("account") {
    val id = javaUUID("id").databaseGenerated()
    val name = varchar("name", 24)
    val qq = varchar("qq", 10)
    val pwd = varchar("pwd", 16)
    val msid = javaUUID("msid").nullable()
    val isSlim = bool("is_slim")
    val skin = text("skin")
    val cape = text("cape").nullable()

    override val primaryKey = PrimaryKey(id)
}

private object AuthLogTable : Table("auth_log") {
    val id = javaUUID("id").databaseGenerated()
    val accountId = javaUUID("account_id")
    val ip = registerColumn<String>("ip", InetColumnType())
    val hwSpec = registerColumn<String>("hw_spec", JsonbColumnType()).nullable()

    override val primaryKey = PrimaryKey(id)
}

private class InetColumnType : ColumnType<String>() {
    override fun sqlType(): String = "INET"

    override fun valueFromDB(value: Any): String = value.toString()

    override fun parameterMarker(value: String?): String = "?::inet"
}

private class JsonbColumnType : ColumnType<String>() {
    override fun sqlType(): String = "JSONB"

    override fun valueFromDB(value: Any): String = value.toString()

    override fun parameterMarker(value: String?): String = "?::jsonb"
}

private val authLogJson = Json.Default

private fun ResultRow.toAccountRecord(): AccountRecord =
    AccountRecord(
        id = this[AccountTable.id],
        name = this[AccountTable.name],
        qq = this[AccountTable.qq],
        pwd = this[AccountTable.pwd],
        msid = this[AccountTable.msid],
        cloth = AccountClothDto(
            isSlim = this[AccountTable.isSlim],
            skin = this[AccountTable.skin],
            cape = this[AccountTable.cape]
        )
    )

private inline fun <T> translateUniqueViolation(block: () -> T): T =
    try {
        block()
    } catch (cause: ExposedSQLException) {
        val field = when (cause.constraintName()) {
            ACCOUNT_NAME_UNIQUE -> AccountUniqueField.NAME
            ACCOUNT_QQ_UNIQUE -> AccountUniqueField.QQ
            ACCOUNT_MSID_UNIQUE -> AccountUniqueField.MSID
            else -> throw cause
        }
        throw AccountUniqueViolation(field, cause)
    }

private fun Throwable.constraintName(): String? =
    generateSequence(this) { it.cause }
        .filterIsInstance<PSQLException>()
        .firstOrNull()
        ?.serverErrorMessage
        ?.constraint

private const val ACCOUNT_NAME_UNIQUE = "account_name_unique"
private const val ACCOUNT_QQ_UNIQUE = "account_qq_unique"
private const val ACCOUNT_MSID_UNIQUE = "account_msid_unique"
