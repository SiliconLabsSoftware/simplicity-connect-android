package com.siliconlabs.bledemo.features.activity_log.host

interface ActivityLogHost {
    fun onLogFragmentShown()

    fun onLogFragmentHidden()

    fun getLiveLogDeviceAddress(): String?

    fun isLogHostDeviceConnected(): Boolean

    fun onDisconnectedExitToDemos() {}

    fun onLiveActivityLogCleared() {}

    fun suppressDisconnectedPrompt(): Boolean = false
}
