package com.siliconlabs.bledemo.features.demo.awsiot

object AwsIotSessionState {
    @Volatile
    var isMqttConnected: Boolean = false
}
