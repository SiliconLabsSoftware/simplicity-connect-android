package com.siliconlabs.bledemo.features.activity_log.data

enum class CbapLogBucket {
    CENTRAL,
    PERIPHERAL,
    ;

    companion object {
        fun fromName(name: String?): CbapLogBucket? {
            return entries.firstOrNull { it.name == name }
        }
    }
}
