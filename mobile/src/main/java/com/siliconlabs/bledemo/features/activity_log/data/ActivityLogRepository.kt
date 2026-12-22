package com.siliconlabs.bledemo.features.activity_log.data

import androidx.paging.PagingSource
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.bluetooth.services.BluetoothService
import com.siliconlabs.bledemo.features.activity_log.data.local.ActivityLogArchiveDao
import com.siliconlabs.bledemo.features.activity_log.data.local.ArchivedLogEntryEntity
import com.siliconlabs.bledemo.features.activity_log.data.local.ArchivedSessionEntity
import com.siliconlabs.bledemo.features.activity_log.data.local.ExpandedArchivedLogPagingSource
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogMode
import com.siliconlabs.bledemo.features.activity_log.data.model.ArchivedDemoSession
import com.siliconlabs.bledemo.features.activity_log.data.model.SessionIndexEntry
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterQrPayloadContext
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterIosActivityLogFormatter
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.model.LedRGBState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActivityLogRepository
    @Inject
    constructor(
        private val archiveDao: ActivityLogArchiveDao,
        private val messageFormatter: ActivityLogMessageFormatter,
        private val matterLogFormatter: MatterIosActivityLogFormatter,
    ) {
        @Volatile
        private var bluetoothService: BluetoothService? = null

        private val customEntries = ConcurrentHashMap<String, MutableList<ActivityLogEntry>>()
        private val rangeTestDeviceAddresses = ConcurrentHashMap<String, MutableSet<String>>()
        private val eslDeviceAddresses = ConcurrentHashMap<String, MutableSet<String>>()
        private val sessionSeedSuppression = AtomicInteger(0)

        fun attachBluetoothService(service: BluetoothService?) {
            bluetoothService = service
        }

        /**
         * Runs [block] with session-context seeding disabled (Demo Started / Connected / Discover
         * Services). Demo hosts re-add those from `ActivityLogHost.onLiveActivityLogCleared()` so the
         * page is not empty; after a user clears the log it must show only new events instead.
         */
        fun <T> withSessionSeedEntriesSuppressed(block: () -> T): T {
            sessionSeedSuppression.incrementAndGet()
            return try {
                block()
            } finally {
                sessionSeedSuppression.decrementAndGet()
            }
        }

        private fun isSessionSeedSuppressed(): Boolean = sessionSeedSuppression.get() > 0

        fun isDeviceGattConnected(deviceAddress: String?): Boolean {
            if (deviceAddress.isNullOrBlank()) return false
            return bluetoothService?.isGattConnected(deviceAddress) == true
        }

        fun getLiveEntries(deviceAddress: String): List<ActivityLogEntry> {
            val custom = snapshotCustomEntries(deviceAddress)
            val service = bluetoothService ?: return custom
            val bleEntries = service.getLogsForDevice(deviceAddress).flatMap { messageFormatter.formatEntries(it) }
            return mergeEntries(custom, bleEntries)
        }

        fun addDemoStartedEntry(
            deviceAddress: String,
            startedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            val time = ActivityLogMessageFormatter.formatTime(startedAtEpochMs)
            addCustomEntry(deviceAddress, messageFormatter.createDemoStartedEntry(time))
        }

        fun addConnectedEntry(
            deviceAddress: String,
            connectedAtEpochMs: Long,
            deviceName: String,
        ) {
            if (isSessionSeedSuppressed()) return
            addCustomEntry(
                deviceAddress,
                messageFormatter.createConnectedEntry(
                    ActivityLogMessageFormatter.formatTime(connectedAtEpochMs),
                    deviceName,
                ),
            )
        }

        fun addDiscoverServicesEntry(
            deviceAddress: String,
            requestedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            if (hasDiscoverServicesEntry(deviceAddress)) return
            val time = ActivityLogMessageFormatter.formatTime(requestedAtEpochMs)
            addCustomEntry(deviceAddress, messageFormatter.createDiscoverServicesEntry(time))
        }

        fun hasDiscoverServicesEntry(deviceAddress: String): Boolean =
            snapshotCustomEntries(deviceAddress).any {
                it.title == messageFormatter.discoverServicesRequestTitle()
            }

        fun addDemoStoppedEntry(
            deviceAddress: String,
            description: String,
        ) {
            if (hasDemoStoppedEntry(deviceAddress)) return
            addCustomEntry(
                deviceAddress,
                messageFormatter.createDemoStoppedEntry(messageFormatter.currentTime(), description),
            )
        }

        fun hasDemoStoppedEntry(deviceAddress: String): Boolean =
            snapshotCustomEntries(deviceAddress).any {
                it.title == messageFormatter.demoStoppedTitle()
            }

        fun addCentralRequestEntry(
            deviceAddress: String,
            entry: ActivityLogEntry,
        ) {
            addCustomEntry(deviceAddress, entry)
        }

        fun addGattDiscoverServicesRequestEntry(
            deviceAddress: String,
            requestedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            val time = ActivityLogMessageFormatter.formatTime(requestedAtEpochMs)
            addCustomEntry(deviceAddress, messageFormatter.createGattDiscoverServicesRequestEntry(time))
        }

        fun addWifiScanStartedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createWifiScanStartedEntry())
        }

        fun addWifiNetworkSelectedEntry(
            deviceAddress: String,
            network: String,
            security: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createWifiNetworkSelectedEntry(network, security))
        }

        fun addWifiPasswordRequestedEntry(
            deviceAddress: String,
            network: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createWifiPasswordRequestedEntry(network))
        }

        fun addWifiPasswordSubmittedEntry(
            deviceAddress: String,
            network: String,
            passwordLength: Int,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createWifiPasswordSubmittedEntry(network, passwordLength),
            )
        }

        fun addWifiReadPollingStartedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createWifiReadPollingStartedEntry())
        }

        fun addWifiReadPollingStoppedEntry(
            deviceAddress: String,
            message: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createWifiReadPollingStoppedEntry(message))
        }

        fun addWifiNetworkConnectedEntry(
            deviceAddress: String,
            network: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createWifiNetworkConnectedEntry(network))
        }

        fun addRgbColorSetEntry(
            deviceAddress: String,
            state: LedRGBState,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createRgbColorSetEntry(state))
        }

        fun addBtnStateEntry(
            deviceAddress: String,
            buttonIndex: Int,
            pressed: Boolean,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createBtnStateEntry(buttonIndex, pressed))
        }

        fun addThunderboardDisconnectedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createDisconnectedEntry())
        }

        fun addWifiCommissioningDisconnectedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createDisconnectedEntry())
        }

        fun addWifiCommissioningCompleteEntry(
            deviceAddress: String,
            ipAddress: String,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createWifiCommissioningCompleteEntry(ipAddress),
            )
        }

        fun addSmartLockDemoReadyEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createSmartLockDemoReadyEntry())
        }

        fun addSmartLockMqttMessageReceivedEntry(
            deviceAddress: String,
            topic: String,
            payload: String,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createSmartLockMqttMessageReceivedEntry(topic, payload),
            )
        }

        fun addSmartLockControlModeEntry(
            deviceAddress: String,
            modeLabel: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createSmartLockControlModeEntry(modeLabel))
        }

        fun addSmartLockMqttPublishEntry(
            deviceAddress: String,
            topic: String,
            body: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createSmartLockMqttPublishEntry(topic, body))
        }

        fun addSmartLockStatusLoadedEntry(
            deviceAddress: String,
            statusValue: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createSmartLockStatusLoadedEntry(statusValue))
        }

        fun addSmartLockDisconnectedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createDisconnectedEntry())
        }

        fun addWifiOtaServerStartedEntry(
            sessionKey: String,
            ipAddress: String,
            port: String,
            fileName: String,
            fileSize: Int,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiOtaServerStartedEntry(ipAddress, port, fileName, fileSize),
            )
        }

        fun addWifiOtaWaitingForClientEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiOtaWaitingForClientEntry())
        }

        fun addWifiOtaClientConnectedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiOtaClientConnectedEntry())
        }

        fun addWifiOtaTransferProgressEntry(
            sessionKey: String,
            percent: Int,
            packetCount: Int,
            totalPackets: Int,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiOtaTransferProgressEntry(percent, packetCount, totalPackets),
            )
        }

        fun addWifiOtaTransferCompleteEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiOtaTransferCompleteEntry())
        }

        fun addWifiOtaServerTimeoutEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiOtaServerTimeoutEntry())
        }

        fun addWifiOtaTcpTimeoutEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiOtaTcpTimeoutEntry())
        }

        fun addDevKitSensorConnectedEntry(
            sessionKey: String,
            ipAddress: String,
        ) {
            if (isSessionSeedSuppressed()) return
            addCustomEntry(sessionKey, messageFormatter.createDevKitSensorConnectedEntry(ipAddress))
        }

        fun addDevKitSensorHttpGetRequestEntry(
            sessionKey: String,
            endpoint: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createDevKitSensorHttpGetRequestEntry(endpoint))
        }

        fun addDevKitSensorHttpGetResponseEntry(
            sessionKey: String,
            endpoint: String,
            statusCode: Int,
            valueSummary: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createDevKitSensorHttpGetResponseEntry(endpoint, statusCode, valueSummary),
            )
        }

        fun addDevKitSensorHttpPostRequestEntry(
            sessionKey: String,
            endpoint: String,
            bodySummary: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createDevKitSensorHttpPostRequestEntry(endpoint, bodySummary),
            )
        }

        fun addDevKitSensorHttpPostResponseEntry(
            sessionKey: String,
            endpoint: String,
            statusCode: Int,
            valueSummary: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createDevKitSensorHttpPostResponseEntry(endpoint, statusCode, valueSummary),
            )
        }

        fun addDevKitSensorAllSensorsLoadedEntry(
            sessionKey: String,
            summary: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createDevKitSensorAllSensorsLoadedEntry(summary))
        }

        fun addWifiProvisioningDeviceConnectedEntry(
            sessionKey: String,
            ipAddress: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createWifiProvisioningDeviceConnectedEntry(ipAddress))
        }

        fun addWifiProvisioningHttpGetRequestEntry(
            sessionKey: String,
            endpoint: String,
            targetLabel: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiProvisioningHttpGetRequestEntry(endpoint, targetLabel),
            )
        }

        fun addWifiProvisioningHttpPostRequestEntry(
            sessionKey: String,
            endpoint: String,
            targetLabel: String,
            bodySummary: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiProvisioningHttpPostRequestEntry(endpoint, targetLabel, bodySummary),
            )
        }

        fun addWifiProvisioningHttpResponseEntry(
            sessionKey: String,
            endpoint: String,
            targetLabel: String,
            statusCode: Int,
            valueSummary: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiProvisioningHttpResponseEntry(
                    endpoint,
                    targetLabel,
                    statusCode,
                    valueSummary,
                ),
            )
        }

        fun addWifiProvisioningHttpFailedEntry(
            sessionKey: String,
            endpoint: String,
            targetLabel: String,
            errorMessage: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiProvisioningHttpFailedEntry(endpoint, targetLabel, errorMessage),
            )
        }

        fun addWifiProvisioningNetworksLoadedEntry(
            sessionKey: String,
            count: Int,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createWifiProvisioningNetworksLoadedEntry(count))
        }

        fun addWifiProvisioningDisconnectedEntry(sessionKey: String) {
            if (hasDisconnectedEntry(sessionKey)) return
            addCustomEntry(sessionKey, messageFormatter.createDisconnectedEntry())
        }

        fun addDevKitSensorDisconnectedEntry(sessionKey: String) {
            if (hasDisconnectedEntry(sessionKey)) return
            addCustomEntry(sessionKey, messageFormatter.createDisconnectedEntry())
        }

        private fun hasDisconnectedEntry(deviceAddress: String): Boolean =
            snapshotCustomEntries(deviceAddress).any {
                it.title == messageFormatter.disconnectedTitle()
            }

        fun addWifiThroughputTestStartedEntry(
            sessionKey: String,
            modeLabel: String,
            ipAddress: String,
            port: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiThroughputTestStartedEntry(modeLabel, ipAddress, port),
            )
        }

        fun addWifiThroughputWaitingEntry(
            sessionKey: String,
            waitingForClient: Boolean,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiThroughputWaitingEntry(waitingForClient),
            )
        }

        fun addWifiThroughputConnectedEntry(
            sessionKey: String,
            peerLabel: String?,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiThroughputConnectedEntry(peerLabel),
            )
        }

        fun addWifiThroughputPerSecondEntry(
            sessionKey: String,
            intervalLabel: String,
            transfer: String,
            bandwidthMbps: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiThroughputPerSecondEntry(intervalLabel, transfer, bandwidthMbps),
            )
        }

        fun addWifiThroughputTestCompletedEntry(
            sessionKey: String,
            totalBytes: Long,
            bandwidthMbps: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createWifiThroughputTestCompletedEntry(totalBytes, bandwidthMbps),
            )
        }

        fun addWifiThroughputConnectionFailedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiThroughputConnectionFailedEntry())
        }

        fun addWifiThroughputTlsZeroBytesEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiThroughputTlsZeroBytesEntry())
        }

        fun addWifiThroughputTestCancelledEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiThroughputTestCancelledEntry())
        }

        fun addWifiThroughputDisconnectedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createWifiThroughputDisconnectedEntry())
        }

        fun addEnergyHarvestingScanStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createEnergyHarvestingScanStartedEntry())
        }

        fun addEnergyHarvestingDeviceFoundEntry(
            sessionKey: String,
            deviceAddress: String,
            deviceIdentifier: String?,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createEnergyHarvestingDeviceFoundEntry(deviceAddress, deviceIdentifier),
            )
        }

        fun addEnergyHarvestingAdvertisementEntry(
            sessionKey: String,
            voltageMv: Int?,
            rssi: Int,
            advIntervalMs: Int,
            deviceAddress: String?,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createEnergyHarvestingAdvertisementEntry(
                    voltageMv,
                    rssi,
                    advIntervalMs,
                    deviceAddress,
                ),
            )
        }

        fun addEnergyHarvestingScanStoppedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createEnergyHarvestingScanStoppedEntry())
        }

        fun addAwsIotDashboardReadyEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotDashboardReadyEntry())
        }

        fun addAwsIotNetworkOnlineEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotNetworkOnlineEntry())
        }

        fun addAwsIotCertificateSelectedEntry(
            sessionKey: String,
            fileName: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotCertificateSelectedEntry(fileName))
        }

        fun addAwsIotTopicsConfiguredEntry(
            sessionKey: String,
            subscribeTopic: String,
            publishTopic: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createAwsIotTopicsConfiguredEntry(subscribeTopic, publishTopic),
            )
        }

        fun addAwsIotConnectRequestedEntry(
            sessionKey: String,
            certificateFile: String,
            endpoint: String,
            subscribeTopic: String,
            publishTopic: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createAwsIotConnectRequestedEntry(
                    certificateFile,
                    endpoint,
                    subscribeTopic,
                    publishTopic,
                ),
            )
        }

        fun addAwsIotCertificateImportStartedEntry(
            sessionKey: String,
            certificateFile: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createAwsIotCertificateImportStartedEntry(certificateFile),
            )
        }

        fun addAwsIotCertificateImportedEntry(
            sessionKey: String,
            certificateFile: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createAwsIotCertificateImportedEntry(certificateFile),
            )
        }

        fun addAwsIotMqttConnectingEntry(
            sessionKey: String,
            certificateFile: String,
            endpoint: String,
            subscribeTopic: String,
            publishTopic: String,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createAwsIotMqttConnectingEntry(
                    certificateFile,
                    endpoint,
                    subscribeTopic,
                    publishTopic,
                ),
            )
        }

        fun addAwsIotMqttSubscribeEntry(
            sessionKey: String,
            topic: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotMqttSubscribeEntry(topic))
        }

        fun addAwsIotConnectionFailedEntry(
            sessionKey: String,
            reason: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotConnectionFailedEntry(reason))
        }

        fun addAwsIotSubscribeFailedEntry(
            sessionKey: String,
            reason: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotSubscribeFailedEntry(reason))
        }

        fun addAwsIotMqttMessageReceivedEntry(
            sessionKey: String,
            topic: String,
            payloadSizeBytes: Int,
        ) {
            addCustomEntry(
                sessionKey,
                messageFormatter.createAwsIotMqttMessageReceivedEntry(topic, payloadSizeBytes),
            )
        }

        fun addAwsIotMqttDecodeFailedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotMqttDecodeFailedEntry())
        }

        fun addAwsIotSensorDataLoadedEntry(
            sessionKey: String,
            sensorValue: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotSensorDataLoadedEntry(sensorValue))
        }

        fun addAwsIotMqttPublishLedEntry(
            sessionKey: String,
            topic: String,
            body: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotMqttPublishLedEntry(topic, body))
        }

        fun addAwsIotLedControlOpenedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotLedControlOpenedEntry())
        }

        fun addAwsIotLedControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotLedControlClosedEntry())
        }

        fun addAwsIotMotionOpenedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotMotionOpenedEntry())
        }

        fun addAwsIotMotionClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotMotionClosedEntry())
        }

        fun addAwsIotPublishFailedEntry(
            sessionKey: String,
            reason: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotPublishFailedEntry(reason))
        }

        fun addAwsIotMessageTimeoutEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotMessageTimeoutEntry())
        }

        fun addAwsIotConnectionLostEntry(
            sessionKey: String,
            reason: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotConnectionLostEntry(reason))
        }

        fun addAwsIotMqttUnsubscribeEntry(
            sessionKey: String,
            topic: String,
        ) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotMqttUnsubscribeEntry(topic))
        }

        fun addAwsIotDisconnectedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, messageFormatter.createAwsIotDisconnectedEntry())
        }

        fun addMatterCommissioningScreenOpenedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningScreenOpenedEntry())
        }

        fun addMatterCommissioningStep1Entry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep1Entry())
        }

        fun addMatterQrScannerStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createQrScannerStartedEntry())
        }

        fun addMatterQrCodeDetectedEntry(
            sessionKey: String,
            rawPayload: String,
            payloadLength: Int,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createQrCodeDetectedEntry(rawPayload, payloadLength))
        }

        fun addMatterQrScannerStoppedEntry(
            sessionKey: String,
            reason: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createQrScannerStoppedEntry(reason))
        }

        fun addMatterQrPayloadParseStartedEntry(
            sessionKey: String,
            inputMethod: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createQrPayloadParseStartedEntry(inputMethod))
        }

        fun addMatterCommissioningStep2Entry(
            sessionKey: String,
            qrContext: MatterQrPayloadContext,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep2Entry(qrContext))
        }

        fun addMatterCameraQrPayloadParsedEntry(
            sessionKey: String,
            qrContext: MatterQrPayloadContext,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCameraQrPayloadParsedEntry(qrContext))
        }

        fun addMatterQrInfoConfirmedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createQrInfoConfirmedEntry())
        }

        fun addMatterNetworkModeSelectedEntry(
            sessionKey: String,
            transport: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createNetworkModeSelectedEntry(transport))
        }

        fun addMatterWifiCredentialsSubmittedEntry(
            sessionKey: String,
            ssid: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createWifiCredentialsSubmittedEntry(ssid))
        }

        fun addMatterThreadDatasetSubmittedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createThreadDatasetSubmittedEntry())
        }

        fun addMatterBlePairingStartedEntry(
            sessionKey: String,
            deviceId: Long,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createBlePairingStartedEntry(deviceId))
        }

        fun addMatterCommissioningStep3Entry(
            sessionKey: String,
            deviceId: Long,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep3Entry(deviceId))
        }

        fun addMatterCommissioningStep4Entry(
            sessionKey: String,
            deviceId: Long,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep4Entry(deviceId))
        }

        fun addMatterCommissioningSessionEstablishedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningSessionEstablishedEntry())
        }

        fun addMatterNetworkCredentialsSentEntry(
            sessionKey: String,
            ssid: String?,
            transport: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createNetworkCredentialsSentEntry(ssid, transport))
        }

        fun addMatterProductIdentityReadEntry(
            sessionKey: String,
            vendorId: Int,
            productId: Int,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createProductIdentityReadEntry(vendorId, productId))
        }

        fun addMatterCommissioningStep5Entry(
            sessionKey: String,
            vendorId: Int,
            productId: Int,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep5Entry(vendorId, productId))
        }

        fun addMatterCommissioningStep6Entry(
            sessionKey: String,
            deviceId: Long,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep6Entry(deviceId))
        }

        fun addMatterCommissioningStep7Entry(
            sessionKey: String,
            ssid: String?,
            transport: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep7Entry(ssid, transport))
        }

        fun addMatterCommissioningStep8Entry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep8Entry())
        }

        fun addMatterCommissioningStatusUpdateEntry(
            sessionKey: String,
            status: String,
            phase: String,
            transport: String,
            deviceId: Long,
            vendorId: Int,
            productId: Int,
            discriminator: Int,
            ssid: String?,
            networkCredentialsSent: Boolean,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createCommissioningStatusUpdateEntry(
                    status,
                    phase,
                    transport,
                    deviceId,
                    vendorId,
                    productId,
                    discriminator,
                    ssid,
                    networkCredentialsSent,
                ),
            )
        }

        fun addMatterCommissioningStep9Entry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningStep9Entry())
        }

        fun addMatterCommissioningCompleteEntry(
            sessionKey: String,
            nodeId: Long,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningCompleteEntry(nodeId))
        }

        fun addMatterDescriptorReadStartedEntry(
            sessionKey: String,
            nodeId: Long,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createDescriptorReadStartedEntry(nodeId))
        }

        fun addMatterDeviceTypeDiscoveredEntry(
            sessionKey: String,
            deviceType: Int,
            deviceTypeLabel: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createDeviceTypeDiscoveredEntry(deviceType, deviceTypeLabel))
        }

        fun addMatterCommissioningStep10Entry(
            sessionKey: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createCommissioningStep10Entry(nodeId, deviceType, deviceTypeLabel),
            )
        }

        fun addMatterDeviceSavedEntry(
            sessionKey: String,
            title: String,
            nodeId: Long,
            deviceType: Int,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createDeviceSavedEntry(title, nodeId, deviceType, commissionedVia),
            )
        }

        fun addMatterLightControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createLightControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterDeviceConnectedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createMatterDeviceConnectedEntry())
        }

        fun addMatterOnOffStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createOnOffStateReceivedEntry(state, source))
        }

        fun addMatterOnOffSubscriptionStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createOnOffSubscriptionStartedEntry())
        }

        fun addMatterOnOffCommandSentEntry(
            sessionKey: String,
            command: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createOnOffCommandSentEntry(command))
        }

        fun addMatterOnOffCommandResponseEntry(
            sessionKey: String,
            command: String,
            result: String,
            state: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createOnOffCommandResponseEntry(command, result, state))
        }

        fun addMatterLightControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createLightControlClosedEntry())
        }

        fun addMatterPlugControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createPlugControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterPlugControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createPlugControlClosedEntry())
        }

        fun addMatterDishwasherControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createDishwasherControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterDishwasherControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createDishwasherControlClosedEntry())
        }

        fun addMatterDishwasherOperationalStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createDishwasherOperationalStateReceivedEntry(state, source))
        }

        fun addMatterDishwasherOperationalStateObservationStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createDishwasherOperationalStateObservationStartedEntry())
        }

        fun addMatterDishwasherCommandSentEntry(
            sessionKey: String,
            command: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createDishwasherCommandSentEntry(command))
        }

        fun addMatterDishwasherCommandResponseEntry(
            sessionKey: String,
            command: String,
            result: String,
            state: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createDishwasherCommandResponseEntry(command, result, state))
        }

        fun addMatterSwitchControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createSwitchControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterSwitchControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createSwitchControlClosedEntry())
        }

        fun addMatterDoorControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createDoorControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterLockStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createLockStateReceivedEntry(state, source))
        }

        fun addMatterLockSubscriptionStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createLockSubscriptionStartedEntry())
        }

        fun addMatterLockCommandSentEntry(
            sessionKey: String,
            command: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createLockCommandSentEntry(command))
        }

        fun addMatterLockCommandResponseEntry(
            sessionKey: String,
            command: String,
            result: String,
            state: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createLockCommandResponseEntry(command, result, state))
        }

        fun addMatterDoorControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createDoorControlClosedEntry())
        }

        fun addMatterAirQualityControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createAirQualityControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterAirQualityStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createAirQualityStateReceivedEntry(state, source))
        }

        fun addMatterAirQualitySubscriptionStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createAirQualitySubscriptionStartedEntry())
        }

        fun addMatterAirQualityReadCommandSentEntry(
            sessionKey: String,
            command: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createAirQualityReadCommandSentEntry(command))
        }

        fun addMatterAirQualityReadCommandResponseEntry(
            sessionKey: String,
            command: String,
            result: String,
            state: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createAirQualityReadCommandResponseEntry(command, result, state))
        }

        fun addMatterAirQualityControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createAirQualityControlClosedEntry())
        }

        fun addMatterContactSensorControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createContactSensorControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterContactSensorStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createContactSensorStateReceivedEntry(state, source))
        }

        fun addMatterContactSensorSubscriptionStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createContactSensorSubscriptionStartedEntry())
        }

        fun addMatterContactSensorControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createContactSensorControlClosedEntry())
        }

        fun addMatterOccupancySensorControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOccupancySensorControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterOccupancySensorStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createOccupancySensorStateReceivedEntry(state, source))
        }

        fun addMatterOccupancySensorSubscriptionStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createOccupancySensorSubscriptionStartedEntry())
        }

        fun addMatterOccupancySensorControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createOccupancySensorControlClosedEntry())
        }

        fun addMatterMultipleSensorControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createMultipleSensorControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterMultipleSensorTemperatureReceivedEntry(
            sessionKey: String,
            value: String,
            source: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createMultipleSensorTemperatureReceivedEntry(value, source),
            )
        }

        fun addMatterMultipleSensorHumidityReceivedEntry(
            sessionKey: String,
            value: String,
            source: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createMultipleSensorHumidityReceivedEntry(value, source),
            )
        }

        fun addMatterMultipleSensorControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createMultipleSensorControlClosedEntry())
        }

        fun addMatterThermostatControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createThermostatControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterThermostatReadCommandSentEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createThermostatReadCommandSentEntry())
        }

        fun addMatterThermostatTemperatureReceivedEntry(
            sessionKey: String,
            temperature: String,
            source: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createThermostatTemperatureReceivedEntry(temperature, source),
            )
        }

        fun addMatterThermostatControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createThermostatControlClosedEntry())
        }

        fun addMatterWindowCoverControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createWindowCoverControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterWindowCoverCommandSentEntry(
            sessionKey: String,
            command: String,
            positionLabel: String?,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createWindowCoverCommandSentEntry(command, positionLabel),
            )
        }

        fun addMatterWindowCoverCommandResponseEntry(
            sessionKey: String,
            command: String,
            result: String,
            positionLabel: String?,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createWindowCoverCommandResponseEntry(command, result, positionLabel),
            )
        }

        fun addMatterWindowCoverControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createWindowCoverControlClosedEntry())
        }

        fun addMatterTemperatureSensorControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createTemperatureSensorControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterTemperatureSensorTemperatureReceivedEntry(
            sessionKey: String,
            temperature: String,
            source: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createTemperatureSensorTemperatureReceivedEntry(temperature, source),
            )
        }

        fun addMatterTemperatureSensorSubscriptionStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createTemperatureSensorSubscriptionStartedEntry())
        }

        fun addMatterTemperatureSensorControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createTemperatureSensorControlClosedEntry())
        }

        fun addMatterOvenModeCommandSentEntry(
            sessionKey: String,
            modeId: Int,
            modeLabel: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createOvenModeCommandSentEntry(modeId, modeLabel))
        }

        fun addMatterOvenModeCommandResponseEntry(
            sessionKey: String,
            modeId: Int,
            result: String,
            modeLabel: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenModeCommandResponseEntry(modeId, result, modeLabel),
            )
        }

        fun addMatterWifiCredentialsDialogOpenedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createWifiCredentialsDialogOpenedEntry())
        }

        fun addMatterThreadDatasetDialogOpenedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createThreadDatasetDialogOpenedEntry())
        }

        fun addMatterDescriptorReadFailedEntry(
            sessionKey: String,
            errorMessage: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createDescriptorReadFailedEntry(errorMessage))
        }

        fun addMatterEvseControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createEvseControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterEvseControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createEvseControlClosedEntry())
        }

        fun addMatterEvseChargingStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createEvseChargingStateReceivedEntry(state, source))
        }

        fun addMatterEvseChargingStateObservationStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createEvseChargingStateObservationStartedEntry())
        }

        fun addMatterEvseStateOfChargeReceivedEntry(
            sessionKey: String,
            stateOfCharge: String?,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createEvseStateOfChargeReceivedEntry(stateOfCharge, source))
        }

        fun addMatterEvseModeChangeCommandSentEntry(
            sessionKey: String,
            modeId: Int,
            modeLabel: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createEvseModeChangeCommandSentEntry(modeId, modeLabel))
        }

        fun addMatterEvseModeChangeCommandResponseEntry(
            sessionKey: String,
            modeId: Int,
            result: String,
            modeLabel: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createEvseModeChangeCommandResponseEntry(modeId, result, modeLabel),
            )
        }

        fun addMatterEvseCurrentModeReceivedEntry(
            sessionKey: String,
            modeId: Int,
            modeLabel: String?,
            source: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createEvseCurrentModeReceivedEntry(modeId, modeLabel, source),
            )
        }

        fun addMatterEvseVehicleIdReceivedEntry(
            sessionKey: String,
            vehicleId: String?,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createEvseVehicleIdReceivedEntry(vehicleId, source))
        }

        fun addMatterOvenControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterOvenControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createOvenControlClosedEntry())
        }

        fun addMatterRangeHoodControlOpenedEntry(
            sessionKey: String,
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createRangeHoodControlOpenedEntry(
                    deviceName,
                    nodeId,
                    deviceType,
                    deviceTypeLabel,
                    commissionedVia,
                ),
            )
        }

        fun addMatterRangeHoodControlClosedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createRangeHoodControlClosedEntry())
        }

        fun addMatterRangeHoodFanCommandSentEntry(
            sessionKey: String,
            command: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createRangeHoodFanCommandSentEntry(command))
        }

        fun addMatterRangeHoodFanCommandResponseEntry(
            sessionKey: String,
            command: String,
            result: String,
            state: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createRangeHoodFanCommandResponseEntry(command, result, state))
        }

        fun addMatterRangeHoodFanStateReceivedEntry(
            sessionKey: String,
            state: String,
            source: String,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createRangeHoodFanStateReceivedEntry(state, source))
        }

        fun addMatterRangeHoodFanStateObservationStartedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createRangeHoodFanStateObservationStartedEntry())
        }

        fun addMatterOvenRangeHoodBindingStartedEntry(
            sessionKey: String,
            ovenNodeId: Long,
            rangeHoodNodeId: Long,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenRangeHoodBindingStartedEntry(ovenNodeId, rangeHoodNodeId),
            )
        }

        fun addMatterAclReadEntry(
            sessionKey: String,
            targetNodeId: Long,
            entryCount: Int,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createAclReadEntry(targetNodeId, entryCount))
        }

        fun addMatterAclWriteSentEntry(
            sessionKey: String,
            targetNodeId: Long,
            subjectNodeId: Long,
            entryCount: Int,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createAclWriteSentEntry(targetNodeId, subjectNodeId, entryCount),
            )
        }

        fun addMatterAclWriteResponseEntry(
            sessionKey: String,
            success: Boolean,
            errorMessage: String?,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createAclWriteResponseEntry(success, errorMessage),
            )
        }

        fun addMatterAclVerifyEntry(
            sessionKey: String,
            passed: Boolean,
            ovenNodeId: Long,
            rangeHoodNodeId: Long,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createAclVerifyEntry(passed, ovenNodeId, rangeHoodNodeId),
            )
        }

        fun addMatterBindingWriteSentEntry(
            sessionKey: String,
            sourceNodeId: Long,
            targetNodeId: Long,
            endpoint: Int,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createBindingWriteSentEntry(sourceNodeId, targetNodeId, endpoint),
            )
        }

        fun addMatterBindingWriteResponseEntry(
            sessionKey: String,
            success: Boolean,
            endpoint: Int,
            errorMessage: String?,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createBindingWriteResponseEntry(success, endpoint, errorMessage),
            )
        }

        fun addMatterOvenRangeHoodBindingCompleteEntry(
            sessionKey: String,
            ovenNodeId: Long,
            rangeHoodNodeId: Long,
            endpoint: Int,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenRangeHoodBindingCompleteEntry(
                    ovenNodeId,
                    rangeHoodNodeId,
                    endpoint,
                ),
            )
        }

        fun addMatterOvenRangeHoodBindingFailedEntry(
            sessionKey: String,
            phase: String,
            errorMessage: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenRangeHoodBindingFailedEntry(phase, errorMessage),
            )
        }

        fun addMatterOvenRangeHoodUnbindStartedEntry(
            sessionKey: String,
            ovenNodeId: Long,
            rangeHoodNodeId: Long?,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenRangeHoodUnbindStartedEntry(ovenNodeId, rangeHoodNodeId),
            )
        }

        fun addMatterOvenRangeHoodUnbindCompleteEntry(
            sessionKey: String,
            ovenNodeId: Long,
            endpoint: Int,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenRangeHoodUnbindCompleteEntry(ovenNodeId, endpoint),
            )
        }

        fun addMatterOvenRangeHoodUnbindFailedEntry(
            sessionKey: String,
            errorMessage: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createOvenRangeHoodUnbindFailedEntry(errorMessage),
            )
        }

        fun addMatterSwitchLightBindingStartedEntry(
            sessionKey: String,
            switchNodeId: Long,
            lightNodeId: Long,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createSwitchLightBindingStartedEntry(switchNodeId, lightNodeId),
            )
        }

        fun addMatterSwitchLightBindingCompleteEntry(
            sessionKey: String,
            switchNodeId: Long,
            lightNodeId: Long,
            endpoint: Int,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createSwitchLightBindingCompleteEntry(
                    switchNodeId,
                    lightNodeId,
                    endpoint,
                ),
            )
        }

        fun addMatterSwitchLightBindingFailedEntry(
            sessionKey: String,
            phase: String,
            errorMessage: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createSwitchLightBindingFailedEntry(phase, errorMessage),
            )
        }

        fun addMatterSwitchLightUnbindStartedEntry(
            sessionKey: String,
            switchNodeId: Long,
            lightNodeId: Long?,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createSwitchLightUnbindStartedEntry(switchNodeId, lightNodeId),
            )
        }

        fun addMatterSwitchLightUnbindCompleteEntry(
            sessionKey: String,
            switchNodeId: Long,
            endpoint: Int,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createSwitchLightUnbindCompleteEntry(switchNodeId, endpoint),
            )
        }

        fun addMatterSwitchLightUnbindFailedEntry(
            sessionKey: String,
            errorMessage: String,
        ) {
            addCustomEntry(
                sessionKey,
                matterLogFormatter.createSwitchLightUnbindFailedEntry(errorMessage),
            )
        }

        fun addMatterBleScanFailedEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createBleScanFailedEntry())
        }

        fun addMatterCommissioningFailedEntry(
            sessionKey: String,
            errorCode: Long,
        ) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningFailedEntry(errorCode))
        }

        fun addMatterCommissioningTimeoutEntry(sessionKey: String) {
            addCustomEntry(sessionKey, matterLogFormatter.createCommissioningTimeoutEntry())
        }

        fun addProtocolIdentifiedEntry(
            deviceAddress: String,
            gattService: GattService,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createProtocolIdentifiedEntry(gattService),
            )
        }

        fun addPhyUpdateRequestEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createPhyUpdateRequestEntry())
        }

        fun addDataTransferEntry(
            deviceAddress: String,
            speedBitsPerSec: Int,
            packetCount: Int,
            pduSize: Int,
            isUpload: Boolean,
            notifications: Boolean,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createDataTransferEntry(
                    speedBitsPerSec,
                    packetCount,
                    pduSize,
                    isUpload,
                    notifications,
                ),
            )
        }

        fun addTestModeChangedEntry(
            deviceAddress: String,
            notifications: Boolean,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createTestModeChangedEntry(notifications))
        }

        fun addThroughputTransmissionWriteRequestEntry(
            deviceAddress: String,
            toggleOn: Boolean,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createThroughputTransmissionWriteRequestEntry(toggleOn),
            )
        }

        fun addThroughputResultReceivedEntry(
            deviceAddress: String,
            value: ByteArray?,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createThroughputResultReceivedEntry(value))
        }

        fun addMotionDataEntry(
            deviceAddress: String,
            orientationX: Float,
            orientationY: Float,
            orientationZ: Float,
            accelerationX: Float,
            accelerationY: Float,
            accelerationZ: Float,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createMotionDataEntry(
                    orientationX,
                    orientationY,
                    orientationZ,
                    accelerationX,
                    accelerationY,
                    accelerationZ,
                ),
            )
        }

        fun addMotionDisconnectedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createDisconnectedEntry())
        }

        fun addEnvironmentDisconnectedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createDisconnectedEntry())
        }

        fun addBleBrowserDisconnectedEntry(deviceAddress: String) {
            if (hasDisconnectedEntry(deviceAddress)) return
            addCustomEntry(deviceAddress, messageFormatter.createDisconnectedEntry())
        }

        fun addBleBrowserSessionEndedEntry(
            deviceAddress: String,
            deviceName: String,
        ) {
            if (hasBleBrowserSessionEndedEntry(deviceAddress)) return
            addCustomEntry(deviceAddress, messageFormatter.createBleBrowserSessionEndedEntry(deviceName))
        }

        fun hasBleBrowserSessionEndedEntry(deviceAddress: String): Boolean =
            snapshotCustomEntries(deviceAddress).any {
                it.title == messageFormatter.bleBrowserSessionEndedTitle()
            }

        fun isActiveBleBrowserDevice(deviceAddress: String?): Boolean {
            if (deviceAddress.isNullOrBlank()) return false
            return bluetoothService?.isGattConnected(deviceAddress) == true
        }

        fun addChannelSoundingSessionStartedEntry(
            deviceAddress: String,
            technology: String,
            frequency: String,
            duration: Int,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createChannelSoundingSessionStartedEntry(technology, frequency, duration),
            )
        }

        fun addChannelSoundingSessionStoppedEntry(
            deviceAddress: String,
            manualStop: Boolean,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createChannelSoundingSessionStoppedEntry(manualStop),
            )
        }

        fun addChannelSoundingMeasurementsPausedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingMeasurementsPausedEntry())
        }

        fun addChannelSoundingMeasurementsResumedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingMeasurementsResumedEntry())
        }

        fun addChannelSoundingDistanceEntry(
            deviceAddress: String,
            rawDistanceMeters: Double,
            filteredDistanceMeters: Double,
            confidence: Int,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createChannelSoundingDistanceEntry(
                    rawDistanceMeters,
                    filteredDistanceMeters,
                    confidence,
                ),
            )
        }

        fun addChannelSoundingBondingStartedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingBondingStartedEntry())
        }

        fun addChannelSoundingBondedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingBondedEntry())
        }

        fun addChannelSoundingBondFailedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingBondFailedEntry())
        }

        fun addChannelSoundingConfigUpdatedEntry(
            deviceAddress: String,
            frequency: String,
            duration: Int,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createChannelSoundingConfigUpdatedEntry(frequency, duration),
            )
        }

        fun addChannelSoundingKalmanFilterEntry(
            deviceAddress: String,
            enabled: Boolean,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingKalmanFilterEntry(enabled))
        }

        fun addChannelSoundingPoorSignalEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingPoorSignalEntry())
        }

        fun addChannelSoundingSessionStallEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingSessionStallEntry())
        }

        fun addChannelSoundingReconnectEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createChannelSoundingReconnectEntry())
        }

        fun addChannelSoundingOutlierEntry(
            deviceAddress: String,
            rawDistanceMeters: Double,
            filteredDistanceMeters: Double,
        ) {
            addCustomEntry(
                deviceAddress,
                messageFormatter.createChannelSoundingOutlierEntry(rawDistanceMeters, filteredDistanceMeters),
            )
        }

        fun addReflectorConnectedEntry(
            deviceAddress: String,
            deviceName: String,
        ) {
            if (isSessionSeedSuppressed()) return
            addCustomEntry(deviceAddress, messageFormatter.createReflectorConnectedEntry(deviceName))
        }

        fun addReflectorDisconnectedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorDisconnectedEntry())
        }

        fun addReflectorPhaseEntry(
            deviceAddress: String,
            phaseLabel: String,
            detail: String?,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorPhaseEntry(phaseLabel, detail))
        }

        fun addReflectorLockStateEntry(
            deviceAddress: String,
            stateLabel: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorLockStateEntry(stateLabel))
        }

        fun addReflectorCsStartedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorCsStartedEntry())
        }

        fun addReflectorCsStoppedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorCsStoppedEntry())
        }

        fun addReflectorServicesDiscoveredEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorServicesDiscoveredEntry())
        }

        fun addReflectorServiceDiscoveryFailedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorServiceDiscoveryFailedEntry())
        }

        fun addReflectorNotifySubscribedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorNotifySubscribedEntry())
        }

        fun addReflectorGattUnavailableEntry(
            deviceAddress: String,
            message: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorGattUnavailableEntry(message))
        }

        fun addReflectorReconnectedEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorReconnectedEntry())
        }

        fun addReflectorSessionLostEntry(
            deviceAddress: String,
            reason: String,
        ) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorSessionLostEntry(reason))
        }

        fun addReflectorRetrySetupEntry(deviceAddress: String) {
            addCustomEntry(deviceAddress, messageFormatter.createReflectorRetrySetupEntry())
        }

        fun getRangeTestLiveEntries(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): List<ActivityLogEntry> = getRangeTestLiveEntries(sessionId, bucket, getRangeTestDeviceAddresses(sessionId, bucket))

        fun getRangeTestDeviceAddresses(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): List<String> = rangeTestDeviceAddresses[rangeTestBucketKey(sessionId, bucket)]?.toList().orEmpty()

        fun registerRangeTestDeviceAddress(
            sessionId: String,
            bucket: RangeTestLogBucket,
            address: String,
        ) {
            rangeTestDeviceAddresses
                .getOrPut(rangeTestBucketKey(sessionId, bucket)) { linkedSetOf() }
                .add(address)
        }

        fun unregisterRangeTestDeviceAddress(
            sessionId: String,
            bucket: RangeTestLogBucket,
            address: String,
        ) {
            rangeTestDeviceAddresses[rangeTestBucketKey(sessionId, bucket)]?.remove(address)
        }

        private fun getRangeTestLiveEntries(
            sessionId: String,
            bucket: RangeTestLogBucket,
            deviceAddresses: Collection<String>,
        ): List<ActivityLogEntry> {
            val bucketKey = rangeTestBucketKey(sessionId, bucket)
            val custom = snapshotCustomEntries(bucketKey)
            val bleEntries =
                deviceAddresses.flatMap { address ->
                    val service = bluetoothService ?: return@flatMap emptyList()
                    service.getLogsForDevice(address).flatMap { messageFormatter.formatEntries(it) }
                }
            return mergeEntries(custom, bleEntries)
        }

        fun clearRangeTestSession(sessionId: String) {
            RangeTestLogBucket.entries.forEach { bucket ->
                val bucketKey = rangeTestBucketKey(sessionId, bucket)
                customEntries.remove(bucketKey)
                rangeTestDeviceAddresses.remove(bucketKey)
            }
        }

        fun clearRangeTestBucket(
            sessionId: String,
            bucket: RangeTestLogBucket,
            deviceAddresses: Collection<String>,
        ) {
            customEntries.remove(rangeTestBucketKey(sessionId, bucket))
            deviceAddresses.forEach { address ->
                bluetoothService?.clearLogsForDevice(address)
            }
        }

        fun addRangeTestDemoStartedEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            startedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            val time = ActivityLogMessageFormatter.formatTime(startedAtEpochMs)
            addRangeTestCustomEntry(sessionId, bucket, messageFormatter.createDemoStartedEntry(time))
        }

        fun addRangeTestConnectedEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            connectedAtEpochMs: Long,
            deviceName: String,
        ) {
            if (isSessionSeedSuppressed()) return
            addRangeTestCustomEntry(
                sessionId,
                bucket,
                messageFormatter.createConnectedEntry(
                    ActivityLogMessageFormatter.formatTime(connectedAtEpochMs),
                    deviceName,
                ),
            )
        }

        fun addRangeTestDisconnectedEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ) {
            addRangeTestCustomEntry(sessionId, bucket, messageFormatter.createDisconnectedEntry())
        }

        fun addRangeTestDiscoverServicesEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            requestedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            val time = ActivityLogMessageFormatter.formatTime(requestedAtEpochMs)
            addRangeTestCustomEntry(sessionId, bucket, messageFormatter.createDiscoverServicesEntry(time))
        }

        fun addRangeTestDemoStoppedEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            description: String,
        ) {
            if (hasRangeTestDemoStoppedEntry(sessionId, bucket)) return
            addRangeTestCustomEntry(
                sessionId,
                bucket,
                messageFormatter.createDemoStoppedEntry(messageFormatter.currentTime(), description),
            )
        }

        fun hasRangeTestDemoStoppedEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): Boolean =
            snapshotCustomEntries(rangeTestBucketKey(sessionId, bucket))
                .any { it.title == messageFormatter.demoStoppedTitle() }

        fun addRangeTestCentralRequestEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            entry: ActivityLogEntry,
        ) {
            addRangeTestCustomEntry(sessionId, bucket, entry)
        }

        fun addRangeTestModeSelectedEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            txMode: Boolean,
        ) {
            addRangeTestCustomEntry(sessionId, bucket, messageFormatter.createRangeTestModeSelectedEntry(txMode))
        }

        fun addRangeTestRunningStateEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            running: Boolean,
        ) {
            addRangeTestCustomEntry(sessionId, bucket, messageFormatter.createRangeTestRunningStateEntry(running))
        }

        fun addRangeTestRxTestStartedEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ) {
            addRangeTestCustomEntry(sessionId, bucket, messageFormatter.createRangeTestRxTestStartedEntry())
        }

        fun addRangeTestMetricsSummaryEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            primaryCount: Int,
            totalCount: Int,
            per: Float?,
            ma: Float?,
            rssi: Int?,
        ) {
            addRangeTestCustomEntry(
                sessionId,
                bucket,
                messageFormatter.createRangeTestMetricsSummaryEntry(
                    bucket,
                    primaryCount,
                    totalCount,
                    per,
                    ma,
                    rssi,
                ),
            )
        }

        fun addRangeTestProgressEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            primaryCount: Int,
            totalCount: Int,
            per: Float?,
            ma: Float?,
            rssi: Int?,
        ) {
            addRangeTestCustomEntry(
                sessionId,
                bucket,
                messageFormatter.createRangeTestProgressEntry(
                    bucket,
                    primaryCount,
                    totalCount,
                    per,
                    ma,
                    rssi,
                ),
            )
        }

        fun buildRangeTestArchiveEntries(sessionId: String): List<ActivityLogEntry> {
            val txEntries =
                getRangeTestLiveEntries(sessionId, RangeTestLogBucket.TX)
                    .map { tagRangeTestArchiveEntry(it, RangeTestLogBucket.TX) }
            val rxEntries =
                getRangeTestLiveEntries(sessionId, RangeTestLogBucket.RX)
                    .map { tagRangeTestArchiveEntry(it, RangeTestLogBucket.RX) }
            return consolidateRangeTestArchiveEntries(txEntries + rxEntries)
        }

        private fun tagRangeTestArchiveEntry(
            entry: ActivityLogEntry,
            bucket: RangeTestLogBucket,
        ): ActivityLogEntry {
            if (isRangeTestSessionWideLifecycleEntry(entry)) return entry
            val bucketLine = messageFormatter.rangeTestBucketLabel(bucket)
            val details =
                if (entry.details.isBlank()) {
                    bucketLine
                } else {
                    "$bucketLine\n${entry.details}"
                }
            return entry.copy(details = details)
        }

        private fun consolidateRangeTestArchiveEntries(entries: List<ActivityLogEntry>): List<ActivityLogEntry> {
            if (entries.isEmpty()) return emptyList()
            val demoStartedTitle = messageFormatter.demoStartedTitle()
            val discoverTitle = messageFormatter.discoverServicesRequestTitle()
            val demoStoppedTitle = messageFormatter.demoStoppedTitle()
            val connectedTitle = messageFormatter.connectedTitle()

            val demoStarted = entries.filter { it.title == demoStartedTitle }.minByOrNull { it.time }
            val discoverServices = entries.filter { it.title == discoverTitle }.minByOrNull { it.time }
            val connected =
                entries
                    .filter { it.title == connectedTitle }
                    .distinctBy { it.details }
                    .sortedBy { it.time }
            val demoStopped = entries.filter { it.title == demoStoppedTitle }.maxByOrNull { it.time }
            val sessionWideTitles = setOf(demoStartedTitle, discoverTitle, demoStoppedTitle, connectedTitle)
            val remainder =
                entries
                    .filter { it.title !in sessionWideTitles }
                    .sortedWith(
                        compareBy(
                            { startupSequencePriority(it.title) },
                            { it.time },
                            { entrySequenceOrder(it.title) },
                            { it.title },
                        ),
                    )

            val consolidated =
                buildList {
                    demoStarted?.let(::add)
                    discoverServices?.let(::add)
                    addAll(connected)
                    addAll(remainder)
                    demoStopped?.let(::add)
                }
            return consolidated
        }

        private fun belongsToArchivedRangeTestBucket(
            entry: ActivityLogEntry,
            bucket: RangeTestLogBucket,
        ): Boolean {
            if (isRangeTestSessionWideLifecycleEntry(entry)) return true
            return resolveArchivedRangeTestBucket(entry) == bucket
        }

        private fun resolveArchivedRangeTestBucket(entry: ActivityLogEntry): RangeTestLogBucket? {
            val firstLine =
                entry.details
                    .lines()
                    .firstOrNull()
                    ?.trim()
                    .orEmpty()
            return when (firstLine) {
                messageFormatter.rangeTestBucketLabel(RangeTestLogBucket.TX) -> RangeTestLogBucket.TX
                messageFormatter.rangeTestBucketLabel(RangeTestLogBucket.RX) -> RangeTestLogBucket.RX
                else -> null
            }
        }

        private fun stripRangeTestBucketLabel(entry: ActivityLogEntry): ActivityLogEntry {
            val lines = entry.details.lines()
            if (lines.isEmpty()) return entry
            val firstLine = lines.first().trim()
            val isBucketLine =
                firstLine == messageFormatter.rangeTestBucketLabel(RangeTestLogBucket.TX) ||
                    firstLine == messageFormatter.rangeTestBucketLabel(RangeTestLogBucket.RX)
            if (!isBucketLine) return entry
            return entry.copy(details = lines.drop(1).joinToString("\n"))
        }

        private fun isRangeTestSessionWideLifecycleEntry(entry: ActivityLogEntry): Boolean =
            entry.title == messageFormatter.demoStartedTitle() ||
                entry.title == messageFormatter.discoverServicesRequestTitle() ||
                entry.title == messageFormatter.demoStoppedTitle() ||
                entry.title == messageFormatter.connectedTitle()

        fun mapArchivedEntry(entity: ArchivedLogEntryEntity): List<ActivityLogEntry> {
            val entry = ActivityLogEntry.fromStoredInfo(entity.time, entity.info)
            if (isSessionEndedEntry(entry)) return emptyList()
            return listOf(entry)
        }

        fun clearLiveLogs(deviceAddress: String) {
            bluetoothService?.clearLogsForDevice(deviceAddress)
            customEntries.remove(deviceAddress)
        }

        suspend fun archiveSession(session: ArchivedDemoSession) {
            if (archiveDao.getSession(session.id) != null) {
                archiveDao.deleteEntriesForSession(session.id)
            }
            val sessionEntity =
                ArchivedSessionEntity(
                    id = session.id,
                    demoType = session.demoType,
                    demoName = session.demoName,
                    deviceName = session.deviceName,
                    deviceAddress = session.deviceAddress,
                    startedAt = session.startedAt,
                    endedAt = session.endedAt,
                    endReason = session.endReason,
                    customName = session.customName,
                )
            val displayEntries = session.entries.filterNot(::isSessionEndedEntry)
            val entryEntities =
                displayEntries.mapIndexed { index, entry ->
                    ArchivedLogEntryEntity(
                        sessionId = session.id,
                        position = index,
                        time = entry.time,
                        info = entry.info,
                    )
                }
            archiveDao.insertSessionWithEntries(sessionEntity, entryEntities)
        }

        suspend fun listSessions(): List<SessionIndexEntry> =
            archiveDao.listSessions().map { session ->
                val count = displayEntryCountForSession(session.id)
                SessionIndexEntry(
                    id = session.id,
                    demoType = session.demoType,
                    demoName = session.demoName,
                    deviceName = session.deviceName,
                    startedAt = session.startedAt,
                    endedAt = session.endedAt,
                    endReason = session.endReason,
                    eventCount = count,
                    customName = session.customName,
                )
            }

        suspend fun sessionCount(): Int = archiveDao.sessionCount()

        suspend fun loadSession(id: String): ArchivedDemoSession? {
            val session = archiveDao.getSession(id) ?: return null
            val entries =
                archiveDao
                    .getEntriesForSession(id)
                    .mapNotNull { mapArchivedEntry(it).firstOrNull() }
            return ArchivedDemoSession(
                id = session.id,
                demoType = session.demoType,
                demoName = session.demoName,
                deviceName = session.deviceName,
                deviceAddress = session.deviceAddress,
                startedAt = session.startedAt,
                endedAt = session.endedAt,
                endReason = session.endReason,
                entries = entries,
                customName = session.customName,
            )
        }

        suspend fun updateSessionCustomName(
            sessionId: String,
            customName: String,
        ) {
            archiveDao.updateSessionCustomName(
                sessionId,
                ActivityLogSessionDisplay.normalizeCustomName(customName),
            )
        }

        suspend fun appendSessionEntry(
            sessionId: String,
            entry: ActivityLogEntry,
        ) {
            val existing = archiveDao.getEntriesForSession(sessionId)
            val position = existing.maxOfOrNull { it.position }?.plus(1) ?: 0
            archiveDao.insertEntries(
                listOf(
                    ArchivedLogEntryEntity(
                        sessionId = sessionId,
                        position = position,
                        time = entry.time,
                        info = entry.info,
                    ),
                ),
            )
        }

        suspend fun getSessionDisplayName(sessionId: String): String? {
            val session = archiveDao.getSession(sessionId) ?: return null
            if (ActivityLogSessionDisplay.isBleBrowserDemo(session.demoType)) {
                return ActivityLogSessionDisplay.displayName(
                    session.customName,
                    messageFormatter.bleBrowserCardTitle(session.deviceName),
                )
            }
            return ActivityLogSessionDisplay.displayName(
                session.customName,
                session.demoType,
                session.demoName,
            )
        }

        suspend fun getSessionDemoName(sessionId: String): String? = archiveDao.getSession(sessionId)?.demoName

        suspend fun deleteArchivedSession(sessionId: String) {
            archiveDao.deleteEntriesForSession(sessionId)
            archiveDao.deleteSession(sessionId)
        }

        /**
         * Deletes archived Activity Log sessions older than the configured retention window
         * (by session `endedAt`). Does not affect live/in-memory demo logs.
         * Returns the number of sessions removed.
         */
        suspend fun pruneArchivedSessionsOlderThan(
            retentionDurationMs: Long = ActivityLogRetention.retentionDurationMs(),
            nowEpochMs: Long = System.currentTimeMillis(),
        ): Int {
            if (retentionDurationMs <= 0L) return 0
            val cutoffEpochMs = nowEpochMs - retentionDurationMs
            return archiveDao.pruneSessionsEndedBefore(cutoffEpochMs)
        }

        suspend fun getSessionDemoType(sessionId: String): String? = archiveDao.getSession(sessionId)?.demoType

        fun filterArchivedRangeTestEntries(
            entries: List<ActivityLogEntry>,
            bucket: RangeTestLogBucket,
        ): List<ActivityLogEntry> =
            entries
                .filter { belongsToArchivedRangeTestBucket(it, bucket) }
                .map(::stripRangeTestBucketLabel)

        suspend fun loadArchivedRangeTestEntries(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): List<ActivityLogEntry> {
            val entries = loadSession(sessionId)?.entries.orEmpty()
            return filterArchivedRangeTestEntries(entries, bucket)
        }

        suspend fun entryCountForRangeTestArchivedSession(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): Int =
            filterArchivedRangeTestEntries(
                loadSession(sessionId)?.entries.orEmpty(),
                bucket,
            ).size

        fun pagingEntriesForRangeTestSession(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): PagingSource<Int, ActivityLogEntry> =
            ExpandedArchivedLogPagingSource(
                sessionId = sessionId,
                dao = archiveDao,
                expandEntry = ::mapArchivedEntry,
                entryFilter = { entries -> filterArchivedRangeTestEntries(entries, bucket) },
            )

        fun getCbapLiveEntries(
            sessionId: String,
            bucket: CbapLogBucket,
        ): List<ActivityLogEntry> = snapshotCustomEntries(cbapBucketKey(sessionId, bucket))

        fun clearCbapBucket(
            sessionId: String,
            bucket: CbapLogBucket,
        ) {
            customEntries.remove(cbapBucketKey(sessionId, bucket))
        }

        fun clearCbapLiveLogs(sessionId: String) {
            CbapLogBucket.entries.forEach { bucket ->
                customEntries.remove(cbapBucketKey(sessionId, bucket))
            }
        }

        fun addCbapDemoStartedEntry(
            sessionId: String,
            bucket: CbapLogBucket,
            startedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            val time = ActivityLogMessageFormatter.formatTime(startedAtEpochMs)
            addCbapCustomEntry(sessionId, bucket, messageFormatter.createDemoStartedEntry(time))
        }

        fun addCbapDemoStoppedEntry(
            sessionId: String,
            bucket: CbapLogBucket,
            description: String,
        ) {
            if (hasCbapDemoStoppedEntry(sessionId, bucket)) return
            addCbapCustomEntry(
                sessionId,
                bucket,
                messageFormatter.createDemoStoppedEntry(messageFormatter.currentTime(), description),
            )
        }

        fun hasCbapDemoStoppedEntry(
            sessionId: String,
            bucket: CbapLogBucket,
        ): Boolean =
            snapshotCustomEntries(cbapBucketKey(sessionId, bucket))
                .any { it.title == messageFormatter.demoStoppedTitle() }

        fun addCbapCentralRequestEntry(
            sessionId: String,
            bucket: CbapLogBucket,
            entry: ActivityLogEntry,
        ) {
            addCbapCustomEntry(sessionId, bucket, entry)
        }

        /**
         * Session-context seed rows (session opened, attached certificates, etc.).
         * No-ops while [withSessionSeedEntriesSuppressed] is active so a user clear
         * is not immediately refilled by [ActivityLogHost.onLiveActivityLogCleared].
         */
        fun addCbapSeedEntry(
            sessionId: String,
            bucket: CbapLogBucket,
            entry: ActivityLogEntry,
        ) {
            if (isSessionSeedSuppressed()) return
            addCbapCustomEntry(sessionId, bucket, entry)
        }

        fun buildCbapArchiveEntries(sessionId: String): List<ActivityLogEntry> {
            val centralEntries =
                getCbapLiveEntries(sessionId, CbapLogBucket.CENTRAL)
                    .map { tagCbapArchiveEntry(it, CbapLogBucket.CENTRAL) }
            val peripheralEntries =
                getCbapLiveEntries(sessionId, CbapLogBucket.PERIPHERAL)
                    .map { tagCbapArchiveEntry(it, CbapLogBucket.PERIPHERAL) }
            return consolidateCbapArchiveEntries(centralEntries + peripheralEntries)
        }

        private fun tagCbapArchiveEntry(
            entry: ActivityLogEntry,
            bucket: CbapLogBucket,
        ): ActivityLogEntry {
            if (isCbapSessionWideLifecycleEntry(entry)) return entry
            val bucketLine = messageFormatter.cbapBucketLabel(bucket)
            val details =
                if (entry.details.isBlank()) {
                    bucketLine
                } else {
                    "$bucketLine\n${entry.details}"
                }
            return entry.copy(details = details)
        }

        private fun consolidateCbapArchiveEntries(entries: List<ActivityLogEntry>): List<ActivityLogEntry> {
            if (entries.isEmpty()) return emptyList()
            val demoStartedTitle = messageFormatter.demoStartedTitle()
            val demoStoppedTitle = messageFormatter.demoStoppedTitle()
            val demoStarted = entries.filter { it.title == demoStartedTitle }.minByOrNull { it.time }
            val demoStopped = entries.filter { it.title == demoStoppedTitle }.maxByOrNull { it.time }
            val sessionWideTitles = setOf(demoStartedTitle, demoStoppedTitle)
            val remainder =
                entries
                    .filter { it.title !in sessionWideTitles }
                    .sortedWith(
                        compareBy(
                            { it.time },
                            { it.title },
                        ),
                    )
            return buildList {
                demoStarted?.let(::add)
                addAll(remainder)
                demoStopped?.let(::add)
            }
        }

        fun filterArchivedCbapEntries(
            entries: List<ActivityLogEntry>,
            bucket: CbapLogBucket,
        ): List<ActivityLogEntry> =
            entries
                .filter { belongsToArchivedCbapBucket(it, bucket) }
                .map(::stripCbapBucketLabel)

        suspend fun loadArchivedCbapEntries(
            sessionId: String,
            bucket: CbapLogBucket,
        ): List<ActivityLogEntry> {
            val entries = loadSession(sessionId)?.entries.orEmpty()
            return filterArchivedCbapEntries(entries, bucket)
        }

        suspend fun entryCountForCbapArchivedSession(
            sessionId: String,
            bucket: CbapLogBucket,
        ): Int =
            filterArchivedCbapEntries(
                loadSession(sessionId)?.entries.orEmpty(),
                bucket,
            ).size

        fun pagingEntriesForCbapSession(
            sessionId: String,
            bucket: CbapLogBucket,
        ): PagingSource<Int, ActivityLogEntry> =
            ExpandedArchivedLogPagingSource(
                sessionId = sessionId,
                dao = archiveDao,
                expandEntry = ::mapArchivedEntry,
                entryFilter = { entries -> filterArchivedCbapEntries(entries, bucket) },
            )

        private fun belongsToArchivedCbapBucket(
            entry: ActivityLogEntry,
            bucket: CbapLogBucket,
        ): Boolean {
            if (isCbapSessionWideLifecycleEntry(entry)) return true
            return resolveArchivedCbapBucket(entry) == bucket
        }

        private fun resolveArchivedCbapBucket(entry: ActivityLogEntry): CbapLogBucket? {
            val firstLine =
                entry.details
                    .lines()
                    .firstOrNull()
                    ?.trim()
                    .orEmpty()
            return when (firstLine) {
                messageFormatter.cbapBucketLabel(CbapLogBucket.CENTRAL) -> CbapLogBucket.CENTRAL
                messageFormatter.cbapBucketLabel(CbapLogBucket.PERIPHERAL) -> CbapLogBucket.PERIPHERAL
                else -> null
            }
        }

        private fun stripCbapBucketLabel(entry: ActivityLogEntry): ActivityLogEntry {
            val lines = entry.details.lines()
            if (lines.isEmpty()) return entry
            val firstLine = lines.first().trim()
            val isBucketLine =
                firstLine == messageFormatter.cbapBucketLabel(CbapLogBucket.CENTRAL) ||
                    firstLine == messageFormatter.cbapBucketLabel(CbapLogBucket.PERIPHERAL)
            if (!isBucketLine) return entry
            return entry.copy(details = lines.drop(1).joinToString("\n"))
        }

        private fun isCbapSessionWideLifecycleEntry(entry: ActivityLogEntry): Boolean =
            entry.title == messageFormatter.demoStartedTitle() ||
                entry.title == messageFormatter.demoStoppedTitle()

        private fun addCbapCustomEntry(
            sessionId: String,
            bucket: CbapLogBucket,
            entry: ActivityLogEntry,
        ) {
            addCustomEntry(cbapBucketKey(sessionId, bucket), entry)
        }

        private fun cbapBucketKey(
            sessionId: String,
            bucket: CbapLogBucket,
        ): String = "$sessionId#${bucket.name}"

        fun getEslLiveEntries(
            sessionId: String,
            bucket: EslLogBucket,
        ): List<ActivityLogEntry> = getEslLiveEntries(sessionId, bucket, getEslDeviceAddresses(sessionId, bucket))

        fun getEslCombinedLiveEntries(sessionId: String): List<ActivityLogEntry> {
            val custom =
                EslLogBucket.entries.flatMap { bucket ->
                    snapshotCustomEntries(eslBucketKey(sessionId, bucket))
                }
            val addresses =
                EslLogBucket.entries
                    .flatMap { getEslDeviceAddresses(sessionId, it) }
                    .distinct()
            val bleEntries =
                addresses.flatMap { address ->
                    val service = bluetoothService ?: return@flatMap emptyList()
                    service
                        .getLogsForDevice(address)
                        .flatMap { messageFormatter.formatEntries(it) }
                }
            return consolidateEslArchiveEntries(mergeEntries(custom, bleEntries))
        }

        fun getEslDeviceAddresses(sessionId: String): List<String> =
            EslLogBucket.entries
                .flatMap { getEslDeviceAddresses(sessionId, it) }
                .distinct()

        fun getEslDeviceAddresses(
            sessionId: String,
            bucket: EslLogBucket,
        ): List<String> = eslDeviceAddresses[eslBucketKey(sessionId, bucket)]?.toList().orEmpty()

        fun registerEslDeviceAddress(
            sessionId: String,
            bucket: EslLogBucket,
            address: String,
        ) {
            eslDeviceAddresses
                .getOrPut(eslBucketKey(sessionId, bucket)) { linkedSetOf() }
                .add(address)
        }

        fun unregisterEslDeviceAddress(
            sessionId: String,
            bucket: EslLogBucket,
            address: String,
        ) {
            eslDeviceAddresses[eslBucketKey(sessionId, bucket)]?.remove(address)
        }

        private fun getEslLiveEntries(
            sessionId: String,
            bucket: EslLogBucket,
            deviceAddresses: Collection<String>,
        ): List<ActivityLogEntry> {
            val bucketKey = eslBucketKey(sessionId, bucket)
            val custom = snapshotCustomEntries(bucketKey)
            val bleEntries =
                deviceAddresses.flatMap { address ->
                    val service = bluetoothService ?: return@flatMap emptyList()
                    service
                        .getLogsForDevice(address)
                        .flatMap { messageFormatter.formatEntries(it) }
                        .filter { belongsToEslBleBucket(it, bucket) }
                }
            return mergeEntries(custom, bleEntries)
        }

        fun clearEslSession(sessionId: String) {
            EslLogBucket.entries.forEach { bucket ->
                val bucketKey = eslBucketKey(sessionId, bucket)
                customEntries.remove(bucketKey)
                eslDeviceAddresses.remove(bucketKey)
            }
        }

        fun clearEslBucket(
            sessionId: String,
            bucket: EslLogBucket,
            deviceAddresses: Collection<String>,
        ) {
            customEntries.remove(eslBucketKey(sessionId, bucket))
            deviceAddresses.forEach { address ->
                bluetoothService?.clearLogsForDevice(address)
            }
        }

        fun clearEslCombinedLiveLogs(sessionId: String) {
            val addresses = getEslDeviceAddresses(sessionId)
            EslLogBucket.entries.forEach { bucket ->
                customEntries.remove(eslBucketKey(sessionId, bucket))
            }
            addresses.forEach { address ->
                bluetoothService?.clearLogsForDevice(address)
            }
        }

        fun addEslImageTransferProgressEntry(
            sessionId: String,
            transferredBytes: Int,
            totalBytes: Int,
            percent: Float,
            chunkData: ByteArray?,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslImageTransferProgressEntry(
                    transferredBytes,
                    totalBytes,
                    percent,
                    chunkData,
                ),
            )
        }

        fun addEslQrScanStartedEntry(sessionId: String) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslQrScanStartedEntry(),
            )
        }

        fun addEslProvisioningStartedEntry(sessionId: String) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslProvisioningStartedEntry(),
            )
        }

        fun addEslProvisioningStateEntry(sessionId: String) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslProvisioningStateEntry(),
            )
        }

        fun addEslGroupLedEntry(
            sessionId: String,
            isOn: Boolean,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslGroupLedEntry(isOn),
            )
        }

        fun addEslImageOptimizedEntry(
            sessionId: String,
            originalWidth: Int,
            originalHeight: Int,
            optimizedWidth: Int,
            optimizedHeight: Int,
            approximateSizeKb: Int,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslImageOptimizedEntry(
                    originalWidth,
                    originalHeight,
                    optimizedWidth,
                    optimizedHeight,
                    approximateSizeKb,
                ),
            )
        }

        fun addEslImageUploadOriginalEntry(sessionId: String) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslImageUploadOriginalEntry(),
            )
        }

        fun addEslImageUploadCancelledEntry(sessionId: String) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslImageUploadCancelledEntry(),
            )
        }

        fun addEslImageUploadFailedEntry(
            sessionId: String,
            categoryResId: Int,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslImageUploadFailedEntry(categoryResId),
            )
        }

        fun addEslTimedCommandScheduledEntry(
            sessionId: String,
            commandName: String,
            time: String,
            groupLabel: String?,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslTimedCommandScheduledEntry(commandName, time, groupLabel),
            )
        }

        fun addEslTagMovedEntry(
            sessionId: String,
            eslId: Int,
            groupLabel: String,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslTagMovedEntry(eslId, groupLabel),
            )
        }

        fun addEslTagUnassociatedEntry(
            sessionId: String,
            eslId: Int,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslTagUnassociatedEntry(eslId),
            )
        }

        fun addEslDeleteTimedEntry(
            sessionId: String,
            succeeded: Boolean,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslDeleteTimedEntry(succeeded),
            )
        }

        fun addEslGroupDisplayEntry(
            sessionId: String,
            groupLabel: String,
            time: String?,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslGroupDisplayEntry(groupLabel, time),
            )
        }

        fun addEslGroupImageUploadEntry(
            sessionId: String,
            groupLabel: String,
        ) {
            addEslCustomEntry(
                sessionId,
                EslLogBucket.TAG,
                messageFormatter.createEslGroupImageUploadEntry(groupLabel),
            )
        }

        fun addEslDemoStartedEntry(
            sessionId: String,
            bucket: EslLogBucket,
            startedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            val time = ActivityLogMessageFormatter.formatTime(startedAtEpochMs)
            addEslCustomEntry(sessionId, bucket, messageFormatter.createDemoStartedEntry(time))
        }

        fun addEslConnectedEntry(
            sessionId: String,
            bucket: EslLogBucket,
            connectedAtEpochMs: Long,
            deviceName: String,
        ) {
            if (isSessionSeedSuppressed()) return
            addEslCustomEntry(
                sessionId,
                bucket,
                messageFormatter.createConnectedEntry(
                    ActivityLogMessageFormatter.formatTime(connectedAtEpochMs),
                    deviceName,
                ),
            )
        }

        fun addEslDisconnectedEntry(
            sessionId: String,
            bucket: EslLogBucket,
        ) {
            addEslCustomEntry(sessionId, bucket, messageFormatter.createDisconnectedEntry())
        }

        fun addEslDiscoverServicesEntry(
            sessionId: String,
            bucket: EslLogBucket,
            requestedAtEpochMs: Long,
        ) {
            if (isSessionSeedSuppressed()) return
            val time = ActivityLogMessageFormatter.formatTime(requestedAtEpochMs)
            addEslCustomEntry(sessionId, bucket, messageFormatter.createDiscoverServicesEntry(time))
        }

        fun addEslDemoStoppedEntry(
            sessionId: String,
            bucket: EslLogBucket,
            description: String,
        ) {
            if (hasEslDemoStoppedEntry(sessionId, bucket)) return
            addEslCustomEntry(
                sessionId,
                bucket,
                messageFormatter.createDemoStoppedEntry(messageFormatter.currentTime(), description),
            )
        }

        fun hasEslDemoStoppedEntry(
            sessionId: String,
            bucket: EslLogBucket,
        ): Boolean =
            snapshotCustomEntries(eslBucketKey(sessionId, bucket))
                .any { it.title == messageFormatter.demoStoppedTitle() }

        fun buildEslArchiveEntries(sessionId: String): List<ActivityLogEntry> = getEslCombinedLiveEntries(sessionId)

        private fun consolidateEslArchiveEntries(entries: List<ActivityLogEntry>): List<ActivityLogEntry> {
            if (entries.isEmpty()) return emptyList()
            val demoStartedTitle = messageFormatter.demoStartedTitle()
            val discoverTitle = messageFormatter.discoverServicesRequestTitle()
            val demoStoppedTitle = messageFormatter.demoStoppedTitle()
            val connectedTitle = messageFormatter.connectedTitle()

            val demoStarted = entries.filter { it.title == demoStartedTitle }.minByOrNull { it.time }
            val discoverServices = entries.filter { it.title == discoverTitle }.minByOrNull { it.time }
            val connected =
                entries
                    .filter { it.title == connectedTitle }
                    .distinctBy { it.details }
                    .sortedBy { it.time }
            val demoStopped = entries.filter { it.title == demoStoppedTitle }.maxByOrNull { it.time }
            val sessionWideTitles = setOf(demoStartedTitle, discoverTitle, demoStoppedTitle, connectedTitle)
            val remainder =
                entries
                    .filter { it.title !in sessionWideTitles }
                    .sortedWith(
                        compareBy(
                            { startupSequencePriority(it.title) },
                            { it.time },
                            { entrySequenceOrder(it.title) },
                            { it.title },
                        ),
                    )

            val consolidated =
                buildList {
                    demoStarted?.let(::add)
                    discoverServices?.let(::add)
                    addAll(connected)
                    addAll(remainder)
                    demoStopped?.let(::add)
                }
            return consolidated
        }

        fun filterArchivedEslEntries(
            entries: List<ActivityLogEntry>,
            bucket: EslLogBucket,
        ): List<ActivityLogEntry> =
            entries
                .filter { belongsToArchivedEslBucket(it, bucket) }
                .map(::stripEslBucketLabel)

        suspend fun loadArchivedEslEntries(
            sessionId: String,
            bucket: EslLogBucket,
        ): List<ActivityLogEntry> {
            val entries = loadSession(sessionId)?.entries.orEmpty()
            return filterArchivedEslEntries(entries, bucket)
        }

        suspend fun entryCountForEslArchivedSession(
            sessionId: String,
            bucket: EslLogBucket,
        ): Int =
            filterArchivedEslEntries(
                loadSession(sessionId)?.entries.orEmpty(),
                bucket,
            ).size

        fun pagingEntriesForEslSession(
            sessionId: String,
            bucket: EslLogBucket,
        ): PagingSource<Int, ActivityLogEntry> =
            ExpandedArchivedLogPagingSource(
                sessionId = sessionId,
                dao = archiveDao,
                expandEntry = ::mapArchivedEntry,
                entryFilter = { entries -> filterArchivedEslEntries(entries, bucket) },
            )

        private fun belongsToArchivedEslBucket(
            entry: ActivityLogEntry,
            bucket: EslLogBucket,
        ): Boolean {
            if (isEslSessionWideLifecycleEntry(entry)) return true
            return resolveArchivedEslBucket(entry) == bucket
        }

        private fun resolveArchivedEslBucket(entry: ActivityLogEntry): EslLogBucket? {
            val firstLine =
                entry.details
                    .lines()
                    .firstOrNull()
                    ?.trim()
                    .orEmpty()
            return when (firstLine) {
                messageFormatter.eslBucketLabel(EslLogBucket.ACCESS_POINT) -> EslLogBucket.ACCESS_POINT
                messageFormatter.eslBucketLabel(EslLogBucket.TAG) -> EslLogBucket.TAG
                else -> null
            }
        }

        private fun stripEslBucketLabel(entry: ActivityLogEntry): ActivityLogEntry {
            val lines = entry.details.lines()
            if (lines.isEmpty()) return entry
            val firstLine = lines.first().trim()
            val isBucketLine =
                firstLine == messageFormatter.eslBucketLabel(EslLogBucket.ACCESS_POINT) ||
                    firstLine == messageFormatter.eslBucketLabel(EslLogBucket.TAG)
            if (!isBucketLine) return entry
            return entry.copy(details = lines.drop(1).joinToString("\n"))
        }

        private fun isEslSessionWideLifecycleEntry(entry: ActivityLogEntry): Boolean =
            entry.title == messageFormatter.demoStartedTitle() ||
                entry.title == messageFormatter.discoverServicesRequestTitle() ||
                entry.title == messageFormatter.demoStoppedTitle() ||
                entry.title == messageFormatter.connectedTitle()

        private fun belongsToEslBleBucket(
            entry: ActivityLogEntry,
            bucket: EslLogBucket,
        ): Boolean {
            val details = entry.details
            val controlPointLabel = messageFormatter.eslControlPointLabel()
            val isControlPoint =
                details.contains(ESL_CONTROL_POINT_UUID_FRAGMENT, ignoreCase = true) ||
                    details.contains(controlPointLabel, ignoreCase = true)
            return when (bucket) {
                EslLogBucket.ACCESS_POINT -> !isControlPoint
                EslLogBucket.TAG -> isControlPoint
            }
        }

        private fun addEslCustomEntry(
            sessionId: String,
            bucket: EslLogBucket,
            entry: ActivityLogEntry,
        ) {
            addCustomEntry(eslBucketKey(sessionId, bucket), entry)
        }

        private fun eslBucketKey(
            sessionId: String,
            bucket: EslLogBucket,
        ): String = "$sessionId#${bucket.name}"

        fun pagingEntriesForSession(sessionId: String): PagingSource<Int, ActivityLogEntry> =
            ExpandedArchivedLogPagingSource(sessionId, archiveDao, ::mapArchivedEntry)

        suspend fun entryCountForSession(sessionId: String): Int = displayEntryCountForSession(sessionId)

        suspend fun getAllLogEntriesForExport(
            mode: ActivityLogMode,
            deviceAddress: String?,
            sessionId: String?,
        ): List<ActivityLogEntry> {
            return when (mode) {
                ActivityLogMode.LIVE -> {
                    val address = deviceAddress ?: return emptyList()
                    getLiveEntries(address)
                }

                ActivityLogMode.ARCHIVED -> {
                    val id = sessionId ?: return emptyList()
                    loadSession(id)?.entries.orEmpty()
                }
            }
        }

        suspend fun clearAllArchivedSessions() {
            archiveDao.clearAll()
        }

        fun buildArchiveSession(
            id: String,
            demoType: String,
            demoName: String,
            deviceName: String,
            deviceAddress: String,
            startedAt: Long,
            endedAt: Long,
            endReason: String,
            lifecycleStopInfo: String,
            entries: List<ActivityLogEntry>? = null,
        ): ArchivedDemoSession =
            ArchivedDemoSession(
                id = id,
                demoType = demoType,
                demoName = demoName,
                deviceName = deviceName,
                deviceAddress = deviceAddress,
                startedAt = startedAt,
                endedAt = endedAt,
                endReason = endReason,
                entries = entries ?: getLiveEntries(deviceAddress),
            )

        private fun addRangeTestCustomEntry(
            sessionId: String,
            bucket: RangeTestLogBucket,
            entry: ActivityLogEntry,
        ) {
            addCustomEntry(rangeTestBucketKey(sessionId, bucket), entry)
        }

        private fun rangeTestBucketKey(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): String = "$sessionId#${bucket.name}"

        private fun addCustomEntry(
            deviceAddress: String,
            entry: ActivityLogEntry,
        ) {
            customEntries.getOrPut(deviceAddress) { mutableListOf() }.add(entry)
        }

        private fun snapshotCustomEntries(deviceAddress: String): List<ActivityLogEntry> = customEntries[deviceAddress]?.toList().orEmpty()

        private fun mergeEntries(
            custom: List<ActivityLogEntry>,
            bleEntries: List<ActivityLogEntry>,
        ): List<ActivityLogEntry> {
            val discoverTitle = messageFormatter.discoverServicesRequestTitle()
            val demoStarted = custom.filter { it.title == messageFormatter.demoStartedTitle() }
            val otherCustom = custom.filter { it.title != messageFormatter.demoStartedTitle() }
            val hasCustomConnected = otherCustom.any { it.title == messageFormatter.connectedTitle() }
            val bleHasDiscoverServices = bleEntries.any { it.title == discoverTitle }
            val filteredCustom =
                if (bleHasDiscoverServices) {
                    otherCustom.filter { it.title != discoverTitle }
                } else {
                    otherCustom
                }
            val filteredBleEntries =
                bleEntries.filter { entry ->
                    if (hasCustomConnected && entry.title == messageFormatter.connectedTitle()) {
                        return@filter false
                    }
                    true
                }
            val sorted =
                (filteredCustom + filteredBleEntries).sortedWith(
                    compareBy(
                        { startupSequencePriority(it.title) },
                        { it.time },
                        { entrySequenceOrder(it.title) },
                        { it.title },
                    ),
                )
            return demoStarted + sorted
        }

        private fun startupSequencePriority(title: String): Int =
            when (title) {
                messageFormatter.connectedTitle() -> 0
                messageFormatter.discoverServicesRequestTitle() -> 1
                else -> 2
            }

        private fun entrySequenceOrder(title: String): Int =
            when (title) {
                messageFormatter.connectedTitle() -> 0
                messageFormatter.discoverServicesRequestTitle() -> 1
                messageFormatter.disconnectedTitle() -> 10
                messageFormatter.demoStoppedTitle() -> 11
                else -> 5
            }

        private suspend fun displayEntryCountForSession(sessionId: String): Int =
            archiveDao.getEntriesForSession(sessionId).count { entity ->
                !isSessionEndedEntry(ActivityLogEntry.fromStoredInfo(entity.time, entity.info))
            }

        private fun isSessionEndedEntry(entry: ActivityLogEntry): Boolean = entry.title.startsWith(SESSION_ENDED_PREFIX)

        companion object {
            private const val SESSION_ENDED_PREFIX = "Session ended:"
            private const val ESL_CONTROL_POINT_UUID_FRAGMENT = "35100002"

            private fun formatArchiveTime(epochMs: Long): String {
                val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
                return formatter.format(Date(epochMs))
            }
        }
    }
