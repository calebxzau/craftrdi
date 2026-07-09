package calebxzau.craftrdi.client.screen.home

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class HomeViewModel : ViewModel() {
    private val mutableState = MutableStateFlow(HomeState())

    val state: StateFlow<HomeState> = mutableState.asStateFlow()
}

