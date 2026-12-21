package com.siliconlabs.bledemo.features.activity_log.data

enum class RangeTestLogBucket {
    TX,
    RX,
    ;

    companion object {
        fun fromName(name: String?): RangeTestLogBucket? = entries.firstOrNull { it.name == name }
    }
}
