package com.siliconlabs.bledemo.features.demo.matter_demo.model

data class MatterBleConnectionContext(
    val deviceAddress: String,
    val deviceName: String?,
    val discriminator: Int,
    val connectionId: Int? = null,
    val mtu: Int? = null,
    val nodeId: Long? = null,
)
