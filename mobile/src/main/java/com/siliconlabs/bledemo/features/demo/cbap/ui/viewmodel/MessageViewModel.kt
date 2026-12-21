package com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

// ViewModel for managing chat messages between device and app
class MessageViewModel : ViewModel() {
    // LiveData holding the list of chat commands/messages
    private val _commands = MutableLiveData<List<Command>>(emptyList())
    val commands: LiveData<List<Command>> = _commands

    // Add a message from the device to the chat
    fun deviceAddMessage(message: String) {
        val current = _commands.value ?: emptyList()
        _commands.value = current + Command(message, isFromDevice = true)
    }

    // Add a message from the app to the chat
    fun appAddMessage(message: String) {
        val current = _commands.value ?: emptyList()
        _commands.value = current + Command(message, isFromDevice = false)
    }

    // Clear all chat messages
    fun clearMessage() {
        _commands.value = emptyList()
    }
}

