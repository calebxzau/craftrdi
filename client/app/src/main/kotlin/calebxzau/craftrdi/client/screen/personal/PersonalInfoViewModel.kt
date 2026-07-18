package calebxzau.craftrdi.client.screen.personal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.ApiResult
import calebxzau.craftrdi.shared.model.account.AccountDeleteRequest
import calebxzau.craftrdi.shared.model.account.AccountProfileUpdateRequest
import calebxzau.craftrdi.shared.model.account.playerNameValidationError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PersonalInfoState(
    val isRenameDialogOpen: Boolean = false,
    val newName: String = "",
    val nameError: String? = null,
    val isDeleteDialogOpen: Boolean = false,
    val deletePassword: String = "",
    val deletePasswordError: String? = null,
    val isSubmitting: Boolean = false
)

sealed interface PersonalInfoEvent {
    data object NameUpdated : PersonalInfoEvent
    data class AccountDeleted(val warning: String? = null) : PersonalInfoEvent
    data class Message(val text: String) : PersonalInfoEvent
}

class PersonalInfoViewModel(
    private val accountApi: AccountApi,
    private val accountSessionStore: AccountSessionStore,
    private val savedAccountStore: SavedAccountStore
) : ViewModel() {
    private val mutableState = MutableStateFlow(PersonalInfoState())
    private val eventChannel = Channel<PersonalInfoEvent>(Channel.BUFFERED)

    val state: StateFlow<PersonalInfoState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    fun openRenameDialog() {
        val currentName = accountSessionStore.session.value?.account?.name ?: return
        mutableState.value = PersonalInfoState(
            isRenameDialogOpen = true,
            newName = currentName
        )
    }

    fun closeRenameDialog() {
        if (mutableState.value.isSubmitting) return
        mutableState.value = PersonalInfoState()
    }

    fun openDeleteDialog() {
        if (accountSessionStore.session.value == null) return
        mutableState.value = PersonalInfoState(isDeleteDialogOpen = true)
    }

    fun closeDeleteDialog() {
        if (mutableState.value.isSubmitting) return
        mutableState.value = PersonalInfoState()
    }

    fun onDeletePasswordChanged(value: String) {
        mutableState.update {
            it.copy(
                deletePassword = value,
                deletePasswordError = null
            )
        }
    }

    fun onNameChanged(value: String) {
        mutableState.update {
            it.copy(
                newName = value,
                nameError = playerNameValidationError(value.trim())
            )
        }
    }

    fun submitName() {
        val current = mutableState.value
        if (current.isSubmitting) return

        val session = accountSessionStore.session.value ?: return
        val newName = current.newName.trim()
        val nameError = playerNameValidationError(newName)
            ?: if (newName == session.account.name) "新昵称不能与当前昵称相同" else null
        mutableState.value = current.copy(newName = newName, nameError = nameError)
        if (nameError != null) return

        mutableState.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            try {
                when (
                    val result = accountApi.updateProfile(
                        token = session.token,
                        request = AccountProfileUpdateRequest(name = newName)
                    )
                ) {
                    is ApiResult.Success -> {
                        val sessionUpdated = accountSessionStore.updateAccount(
                            expectedToken = session.token,
                            account = result.data
                        )
                        mutableState.value = PersonalInfoState()
                        if (sessionUpdated) {
                            eventChannel.send(PersonalInfoEvent.NameUpdated)
                        }
                    }

                    is ApiResult.Failure -> eventChannel.send(PersonalInfoEvent.Message(result.message))
                }
            } finally {
                mutableState.update { it.copy(isSubmitting = false) }
            }
        }
    }

    fun submitDeleteAccount() {
        val current = mutableState.value
        if (current.isSubmitting) return

        val session = accountSessionStore.session.value ?: return
        if (current.deletePassword.isEmpty()) {
            mutableState.update { it.copy(deletePasswordError = "请输入密码") }
            return
        }

        mutableState.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            try {
                when (
                    val result = accountApi.deleteAccount(
                        token = session.token,
                        request = AccountDeleteRequest(pwd = current.deletePassword)
                    )
                ) {
                    is ApiResult.Success -> {
                        val warning = savedAccountStore.delete(session.account.qq)
                            .exceptionOrNull()
                            ?.let { "账号已删除，但本地登录记录清理失败" }
                        accountSessionStore.clear()
                        mutableState.value = PersonalInfoState()
                        eventChannel.send(PersonalInfoEvent.AccountDeleted(warning))
                    }

                    is ApiResult.Failure -> eventChannel.send(PersonalInfoEvent.Message(result.message))
                }
            } finally {
                mutableState.update { it.copy(isSubmitting = false) }
            }
        }
    }
}
