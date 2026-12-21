package com.siliconlabs.bledemo.features.activity_log.data

enum class EslLogBucket {
    ACCESS_POINT,
    TAG,
    ;

    companion object {
        fun fromName(name: String?): EslLogBucket? {
            return entries.firstOrNull { it.name == name }
        }
    }
}
