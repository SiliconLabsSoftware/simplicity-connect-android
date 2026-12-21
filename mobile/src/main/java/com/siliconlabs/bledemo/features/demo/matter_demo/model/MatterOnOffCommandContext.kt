package com.siliconlabs.bledemo.features.demo.matter_demo.model

import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterLogValueFormatter

data class MatterOnOffCommandContext(
    val nodeId: Long,
    val endpointId: Int,
    val command: MatterLogValueFormatter.OnOffCommand,
    val deviceName: String? = null,
    val resultValue: String? = null,
)
