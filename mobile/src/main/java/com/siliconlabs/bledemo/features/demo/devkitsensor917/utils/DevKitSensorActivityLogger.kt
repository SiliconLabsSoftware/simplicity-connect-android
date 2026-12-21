package com.siliconlabs.bledemo.features.demo.devkitsensor917.utils

interface DevKitSensorActivityLogger {
    fun logHttpGetRequest(endpoint: String)

    fun logHttpGetResponse(
        endpoint: String,
        statusCode: Int,
        valueSummary: String,
    )

    fun logHttpPostRequest(
        endpoint: String,
        bodySummary: String,
    )

    fun logHttpPostResponse(
        endpoint: String,
        statusCode: Int,
        valueSummary: String,
    )
}
