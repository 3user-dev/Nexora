package com.nexora.launcher

sealed interface InstallState {
    data object Idle : InstallState
    data class Running(val message: String, val progress: Float?) : InstallState
    data class Failed(val reason: String) : InstallState
}

sealed interface DesktopState {
    data object Stopped : DesktopState
    data class Starting(val message: String) : DesktopState
    data object Running : DesktopState
    data class Failed(val reason: String) : DesktopState
}
