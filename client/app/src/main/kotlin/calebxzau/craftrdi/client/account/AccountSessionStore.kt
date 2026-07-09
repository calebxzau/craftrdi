package calebxzau.craftrdi.client.account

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

    fun clear() {
        mutableSession.value = null
    }
}
