package calebxzau.craftrdi.client.account

import calebxzau.craftrdi.shared.model.account.AccountDto
import calebxzau.craftrdi.shared.model.account.AccountLoginResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AccountSessionStore {
    private val mutableSession = MutableStateFlow<AccountLoginResponse?>(null)

    val session: StateFlow<AccountLoginResponse?> = mutableSession.asStateFlow()

    fun setLoggedIn(response: AccountLoginResponse) {
        mutableSession.value = response
    }

    fun updateAccount(expectedToken: String, account: AccountDto): Boolean {
        while (true) {
            val current = mutableSession.value ?: return false
            if (current.token != expectedToken) return false
            if (mutableSession.compareAndSet(current, current.copy(account = account))) return true
        }
    }

    fun clear() {
        mutableSession.value = null
    }
}
