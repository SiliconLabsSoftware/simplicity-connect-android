package com.siliconlabs.bledemo.features.demo.wifi_throughput.model

interface WifiThroughputActivityLogListener {
    fun onWifiThroughputTestStarted(
        modeLabel: String,
        ipAddress: String,
        port: String,
    )

    fun onWifiThroughputWaitingForConnection(waitingForClient: Boolean)

    fun onWifiThroughputConnected(peerLabel: String?)

    fun onWifiThroughputPerSecondSample(
        intervalLabel: String,
        transfer: String,
        bandwidthMbps: String,
    )

    fun onWifiThroughputTestCompleted(
        totalBytes: Long,
        bandwidthMbps: String,
    )

    fun onWifiThroughputConnectionFailed()

    fun onWifiThroughputTlsZeroBytes()

    fun onWifiThroughputTestCancelled()
}
