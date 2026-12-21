package com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel

import com.siliconlabs.bledemo.features.activity_log.data.CbapLogBucket

data class CbapUiLog(
    val bucket: CbapLogBucket,
    val isHighlight: Boolean,
    val message: String,
)
