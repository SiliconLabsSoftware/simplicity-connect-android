package com.siliconlabs.bledemo.features.demo.matter_demo.model

data class MatterQrPayloadContext(
    val rawPayload: String,
    val inputMethod: String,
    val version: Int,
    val vendorId: Int,
    val productId: Int,
    val discriminator: Int,
    val setupPinCode: Long,
    val discoveryCapabilities: String,
    val commissioningFlow: Int,
)
