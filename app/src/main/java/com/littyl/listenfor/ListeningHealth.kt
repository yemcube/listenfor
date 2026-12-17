package com.littyl.listenfor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Problems that stop or weaken listening, each with a plain fix. W1 fills it; W2 renders it. */
enum class HealthIssue(val blocking: Boolean) {
    MicPermissionMissing(true),
    NotificationsBlocked(true),
    FullScreenAlertsBlocked(false),
    BatteryRestricted(false),
    MicInUseByAnotherApp(true),
    StoppedBySystem(true),
    NoDoorSoundTaught(false),
    StorageLow(false),
    GlowRevoked(false),
    /** An offer, not a fault. Home only, for phones that finished the shorter setup. */
    GlowOffer(false),
}

data class ListeningHealth(
    val listening: Boolean = false,
    val issues: List<HealthIssue> = emptyList(),
)

object HealthBus {
    private val state = MutableStateFlow(ListeningHealth())
    val health: StateFlow<ListeningHealth> = state
    fun publish(value: ListeningHealth) { state.value = value }
}
