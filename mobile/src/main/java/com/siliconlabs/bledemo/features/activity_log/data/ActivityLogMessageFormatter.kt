package com.siliconlabs.bledemo.features.activity_log.data

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.ErrorCodes
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.features.activity_log.data.RangeTestLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry
import com.siliconlabs.bledemo.features.demo.channel_sounding.models.ChannelSoundingLogValueDecoder
import com.siliconlabs.bledemo.features.demo.connected_lighting.models.ConnectedLightingLogValueDecoder
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslLogValueDecoder
import com.siliconlabs.bledemo.features.demo.health_thermometer.models.TemperatureMeasurementParser
import com.siliconlabs.bledemo.features.demo.health_thermometer.models.TemperatureReading
import com.siliconlabs.bledemo.features.demo.range_test.models.RangeTestLogValueDecoder
import com.siliconlabs.bledemo.features.demo.smartlock.models.SmartLockLogValueDecoder
import com.siliconlabs.bledemo.features.demo.throughput.models.ThroughputLogValueDecoder
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.model.LedRGBState
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.models.BlinkyThunderboardLogValueDecoder
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.models.EnvironmentLogValueDecoder
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.motion.models.MotionLogValueDecoder
import com.siliconlabs.bledemo.features.demo.wifi_commissioning.models.WifiCommissioningLogValueDecoder
import com.siliconlabs.bledemo.features.scan.browser.models.logs.ConnectionStateChangeLog
import com.siliconlabs.bledemo.features.scan.browser.models.logs.GattOperationLog
import com.siliconlabs.bledemo.features.scan.browser.models.logs.GattOperationWithDataLog
import com.siliconlabs.bledemo.features.scan.browser.models.logs.GattOperationWithParameterLog
import com.siliconlabs.bledemo.features.scan.browser.models.logs.Log
import com.siliconlabs.bledemo.features.scan.browser.models.logs.TimeoutLog
import com.siliconlabs.bledemo.utils.Converters
import com.siliconlabs.bledemo.utils.Notifications
import com.siliconlabs.bledemo.utils.UuidConsts
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActivityLogMessageFormatter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun formatEntries(log: Log): List<ActivityLogEntry> =
            when (log) {
                is ConnectionStateChangeLog -> {
                    formatConnectionState(log)
                }

                is TimeoutLog -> {
                    listOf(
                        entry(
                            log.logTime,
                            context.getString(R.string.activity_log_connection_timeout),
                            sourceSystem(),
                        ),
                    )
                }

                is GattOperationWithDataLog -> {
                    formatGattDataLog(log)
                }

                is GattOperationWithParameterLog -> {
                    formatGattParameterLog(log)
                }

                else -> {
                    emptyList()
                }
            }

        fun createDemoStartedEntry(time: String): ActivityLogEntry =
            entry(
                time,
                context.getString(R.string.activity_log_demo_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                ),
                pinToTop = true,
            )

        fun createDemoStoppedEntry(
            time: String,
            description: String,
        ): ActivityLogEntry =
            entry(
                time,
                context.getString(R.string.activity_log_demo_stopped),
                lines(
                    sourceCentralApp(),
                    description,
                ),
            )

        fun demoStoppedTitle(): String = context.getString(R.string.activity_log_demo_stopped)

        fun rangeTestBucketLabel(bucket: RangeTestLogBucket): String {
            val label =
                when (bucket) {
                    RangeTestLogBucket.TX -> context.getString(R.string.activity_log_range_test_tab_tx)
                    RangeTestLogBucket.RX -> context.getString(R.string.activity_log_range_test_tab_rx)
                }
            return context.getString(R.string.activity_log_range_test_bucket_label, label)
        }

        fun cbapBucketLabel(bucket: CbapLogBucket): String {
            val label =
                when (bucket) {
                    CbapLogBucket.CENTRAL -> context.getString(R.string.activity_log_cbap_tab_central)
                    CbapLogBucket.PERIPHERAL -> context.getString(R.string.activity_log_cbap_tab_peripheral)
                }
            return context.getString(R.string.activity_log_cbap_bucket_label, label)
        }

        fun eslBucketLabel(bucket: EslLogBucket): String {
            val label =
                when (bucket) {
                    EslLogBucket.ACCESS_POINT -> context.getString(R.string.activity_log_esl_tab_access_point)
                    EslLogBucket.TAG -> context.getString(R.string.activity_log_esl_tab_tag)
                }
            return context.getString(R.string.activity_log_esl_bucket_label, label)
        }

        fun eslControlPointLabel(): String = context.getString(R.string.activity_log_esl_control_point)

        fun createEslImageTransferProgressEntry(
            transferredBytes: Int,
            totalBytes: Int,
            percent: Float,
            chunkData: ByteArray?,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                EslLogValueDecoder.formatImageTransferTitle(context, percent),
                EslLogValueDecoder.formatImageTransferDetailBlock(
                    context = context,
                    sourceLine = sourceCentralApp(),
                    transferredBytes = transferredBytes,
                    totalBytes = totalBytes,
                    percent = percent,
                    chunkData = chunkData,
                ),
            )

        fun createEslQrScanStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_qr_scan_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                ),
            )

        fun createEslProvisioningStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_provisioning_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_qr_scan_valid),
                ),
            )

        fun createEslProvisioningStateEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_provisioning_state),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_esl_provisioning_state_description),
                ),
            )

        fun createEslGroupLedEntry(isOn: Boolean): ActivityLogEntry {
            val state = if (isOn) "on" else "off"
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_group_led),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_group_led_state, state),
                ),
            )
        }

        fun createEslImageOptimizedEntry(
            originalWidth: Int,
            originalHeight: Int,
            optimizedWidth: Int,
            optimizedHeight: Int,
            approximateSizeKb: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_image_optimized),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(
                        R.string.activity_log_esl_image_optimized_details,
                        originalWidth,
                        originalHeight,
                        optimizedWidth,
                        optimizedHeight,
                        approximateSizeKb,
                    ),
                ),
            )

        fun createEslImageUploadOriginalEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_image_upload_original),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_image_upload_original_details),
                ),
            )

        fun createEslImageUploadCancelledEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_image_upload_cancelled),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(
                        R.string.activity_log_esl_error_category,
                        context.getString(R.string.activity_log_esl_error_cancelled),
                    ),
                ),
            )

        fun createEslImageUploadFailedEntry(categoryResId: Int): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_image_upload_failed),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_esl_error_category,
                        context.getString(categoryResId),
                    ),
                ),
            )

        fun createEslTimedCommandScheduledEntry(
            commandName: String,
            time: String,
            groupLabel: String?,
        ): ActivityLogEntry {
            val details =
                mutableListOf(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_timed_command_details, commandName),
                    context.getString(R.string.activity_log_esl_timed_command_time, time),
                )
            if (!groupLabel.isNullOrBlank()) {
                details.add(context.getString(R.string.activity_log_esl_group_label, groupLabel))
            }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_timed_command),
                lines(*details.toTypedArray()),
            )
        }

        fun createEslTagMovedEntry(
            eslId: Int,
            groupLabel: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_tag_moved),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_tag_id, eslId),
                    context.getString(R.string.activity_log_esl_group_label, groupLabel),
                ),
            )

        fun createEslTagUnassociatedEntry(eslId: Int): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_tag_unassociated),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_tag_id, eslId),
                ),
            )

        fun createEslDeleteTimedEntry(succeeded: Boolean): ActivityLogEntry {
            val title =
                if (succeeded) {
                    R.string.activity_log_esl_delete_timed
                } else {
                    R.string.activity_log_esl_delete_timed_failed
                }
            val category =
                if (succeeded) {
                    R.string.activity_log_esl_status_success
                } else {
                    R.string.activity_log_esl_error_command_failure
                }
            return entry(
                currentTime(),
                context.getString(title),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_status_label, context.getString(category)),
                ),
            )
        }

        fun createEslGroupDisplayEntry(
            groupLabel: String,
            time: String?,
        ): ActivityLogEntry {
            val details =
                mutableListOf(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_group_label, groupLabel),
                )
            if (!time.isNullOrBlank()) {
                details.add(context.getString(R.string.activity_log_esl_timed_command_time, time))
            }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_group_display),
                lines(*details.toTypedArray()),
            )
        }

        fun createEslGroupImageUploadEntry(groupLabel: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_esl_group_image_upload),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_esl_group_label, groupLabel),
                ),
            )

        fun disconnectedTitle(): String = context.getString(R.string.activity_log_disconnected)

        fun createDiscoverServicesEntry(time: String): ActivityLogEntry =
            entry(
                time,
                context.getString(R.string.activity_log_discover_services_request),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_discover_services_request_description),
                ),
            )

        fun createGattDiscoverServicesRequestEntry(time: String): ActivityLogEntry =
            entry(
                time,
                context.getString(R.string.activity_log_gatt_discover_services_request),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_gatt_discover_services_request_description),
                ),
            )

        fun createWifiScanStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_scan_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_wifi_scan_started_description),
                ),
            )

        fun createWifiNetworkSelectedEntry(
            network: String,
            security: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_network_selected),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_wifi_network_label, network),
                    context.getString(R.string.activity_log_wifi_security_label, security),
                ),
            )

        fun createWifiPasswordRequestedEntry(network: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_password_requested),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_wifi_network_label, network),
                ),
            )

        fun createWifiPasswordSubmittedEntry(
            network: String,
            passwordLength: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_password_submitted),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_wifi_network_label, network),
                    context.getString(
                        R.string.activity_log_wifi_password_length_label,
                        passwordLength.toString(),
                    ),
                ),
            )

        fun createWifiReadPollingStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_read_polling_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_wifi_read_polling_started_characteristic),
                    context.getString(R.string.activity_log_wifi_read_polling_started_description),
                    context.getString(R.string.activity_log_wifi_read_polling_interval),
                    context.getString(R.string.activity_log_wifi_read_polling_timeout),
                ),
            )

        fun createWifiReadPollingStoppedEntry(message: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_read_polling_stopped),
                lines(
                    sourceCentralApp(),
                    message,
                ),
            )

        fun createWifiNetworkConnectedEntry(network: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_network_connected),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_wifi_network_label, network),
                ),
            )

        fun createRgbColorSetEntry(state: LedRGBState): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_rgb_color_set),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    *BlinkyThunderboardLogValueDecoder.formatRgbColorSetLines(context, state).toTypedArray(),
                ),
            )

        fun createBtnStateEntry(
            buttonIndex: Int,
            pressed: Boolean,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_btn_state),
                lines(
                    sourcePeripheral(),
                    BlinkyThunderboardLogValueDecoder.formatBtnStateLine(context, buttonIndex, pressed),
                ),
            )

        fun createReadRequestEntry(
            time: String,
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ): ActivityLogEntry =
            entry(
                time,
                context.getString(R.string.activity_log_read_request_plain),
                if (isWifiCommissioningRead(characteristic.uuid)) {
                    wifiReadRequestDetailBlock(gatt, characteristic)
                } else {
                    gattDetailBlock(gatt, characteristic, characteristic.value, sourceCentralApp())
                },
            )

        fun createWriteRequestEntry(
            time: String,
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ): ActivityLogEntry {
            if (EslLogValueDecoder.isEslCharacteristic(characteristic.uuid)) {
                return entry(
                    time,
                    EslLogValueDecoder.formatWriteRequestTitle(
                        context,
                        characteristic.uuid,
                        characteristic.value,
                    ),
                    EslLogValueDecoder.formatDetailBlock(
                        context = context,
                        uuid = characteristic.uuid,
                        value = characteristic.value,
                        sourceLine = sourceCentralApp(),
                    ),
                )
            }
            return entry(
                time,
                context.getString(
                    R.string.activity_log_write_request,
                    formatHexSuffix(characteristic.value),
                ),
                gattDetailBlock(gatt, characteristic, characteristic.value, sourceCentralApp()),
            )
        }

        fun createBleBrowserWriteRequestEntry(
            time: String,
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ): ActivityLogEntry =
            entry(
                time,
                context.getString(
                    R.string.activity_log_write_request,
                    formatHexSuffix(characteristic.value),
                ),
                gattDetailBlock(
                    gatt,
                    characteristic,
                    characteristic.value,
                    sourceCentralApp(),
                    hexOnlyPayload = true,
                ),
            )

        fun createEnableNotificationsRequestEntry(
            time: String,
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ): ActivityLogEntry =
            entry(
                time,
                context.getString(R.string.activity_log_enable_notifications_request),
                gattDetailBlock(gatt, characteristic, characteristic.value, sourceCentralApp()),
            )

        fun createDescriptorSubscriptionRequestEntry(
            time: String,
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            subscription: Notifications,
        ): ActivityLogEntry {
            val titleRes =
                when (subscription) {
                    Notifications.NOTIFY -> {
                        R.string.activity_log_enable_notifications_request
                    }

                    Notifications.INDICATE -> {
                        R.string.activity_log_enable_indications_request
                    }

                    Notifications.DISABLED -> {
                        if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 &&
                            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0
                        ) {
                            R.string.activity_log_disable_indications_request
                        } else {
                            R.string.activity_log_disable_notifications_request
                        }
                    }
                }
            return entry(
                time,
                context.getString(titleRes),
                gattDetailBlock(gatt, characteristic, characteristic.value, sourceCentralApp()),
            )
        }

        fun createReadDescriptorRequestEntry(
            time: String,
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
        ): ActivityLogEntry {
            val characteristic = descriptor.characteristic
            return entry(
                time,
                context.getString(R.string.activity_log_read_descriptor_request),
                descriptorDetailBlock(gatt, characteristic, descriptor, descriptor.value, sourceCentralApp()),
            )
        }

        fun createBondingStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_bonding_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_bonding_started_description),
                ),
            )

        fun createDeviceBondedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_device_bonded),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_device_bonded_description),
                ),
            )

        fun createBondRemovedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_bond_removed),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_bond_removed_description),
                ),
            )

        fun createBondFailedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_bond_failed),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_bond_failed_description),
                ),
            )

        fun createConnectionPriorityRequestEntry(priorityLabel: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_connection_priority_request),
                lines(
                    sourceCentralApp(),
                    priorityLabel,
                ),
            )

        fun createGattCacheRefreshedEntry(success: Boolean): ActivityLogEntry =
            if (success) {
                entry(
                    currentTime(),
                    context.getString(R.string.activity_log_gatt_cache_refreshed),
                    lines(
                        sourceCentralApp(),
                        context.getString(R.string.activity_log_gatt_cache_refreshed_description),
                    ),
                )
            } else {
                entry(
                    currentTime(),
                    context.getString(R.string.activity_log_gatt_cache_refresh_failed),
                    lines(
                        sourceCentralApp(),
                        context.getString(R.string.activity_log_gatt_cache_refresh_failed_description),
                    ),
                )
            }

        fun createOtaUploadStartedEntry(
            fileName: String,
            fileSize: Int,
            reliableMode: Boolean,
        ): ActivityLogEntry =
            createBleBrowserOtaInitiatedEntry(
                deviceName = "",
                deviceAddress = "",
                fileName = fileName,
                fileSize = fileSize,
                reliableMode = reliableMode,
                fileType = null,
            )

        fun createBleBrowserOtaUploadStartedEntry(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
            fileSize: Int,
            reliableMode: Boolean,
            fileType: String?,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_upload_started),
                bleBrowserOtaDetailLines(
                    deviceName = deviceName,
                    deviceAddress = deviceAddress,
                    fileName = fileName,
                    fileSize = fileSize,
                    reliableMode = reliableMode,
                    fileType = fileType,
                ),
            )

        fun createBleBrowserOtaInitiatedEntry(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
            fileSize: Int,
            reliableMode: Boolean,
            fileType: String?,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ble_browser_ota_initiated),
                bleBrowserOtaDetailLines(
                    deviceName = deviceName,
                    deviceAddress = deviceAddress,
                    fileName = fileName,
                    fileSize = fileSize,
                    reliableMode = reliableMode,
                    fileType = fileType,
                ),
            )

        fun createBleBrowserOtaFileSelectedEntry(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
            fileSize: Int,
            fileType: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ble_browser_ota_file_selected),
                bleBrowserOtaDetailLines(
                    deviceName = deviceName,
                    deviceAddress = deviceAddress,
                    fileName = fileName,
                    fileSize = fileSize,
                    fileType = fileType,
                ),
            )

        fun createBleBrowserOtaProgressEntry(
            percent: Int,
            packetCount: Int,
            totalPackets: Int,
            deviceName: String,
            deviceAddress: String,
            fileName: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_transfer_progress, percent),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_ota_packets_label, packetCount, totalPackets),
                    bleBrowserOtaDeviceLine(deviceName, deviceAddress),
                    context.getString(R.string.activity_log_ble_browser_ota_file_label, fileName),
                ),
            )

        fun createOtaUploadCompletedEntry(): ActivityLogEntry = createBleBrowserOtaUploadCompletedEntry("", "", "")

        fun createBleBrowserOtaUploadCompletedEntry(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_upload_completed),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_ota_upload_completed_description),
                    *bleBrowserOtaOptionalContextLines(deviceName, deviceAddress, fileName),
                ),
            )

        fun createBleBrowserOtaFirmwareUpdateSuccessEntry(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
            updatedDeviceName: String?,
        ): ActivityLogEntry {
            val detailLines =
                mutableListOf(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_ota_transfer_complete),
                    bleBrowserOtaDeviceLine(deviceName, deviceAddress),
                    context.getString(R.string.activity_log_ble_browser_ota_file_label, fileName),
                )
            updatedDeviceName?.takeIf { it.isNotBlank() }?.let {
                detailLines.add(context.getString(R.string.activity_log_value_label, it))
            }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_ble_browser_ota_firmware_success),
                detailLines.joinToString("\n"),
            )
        }

        fun createBleBrowserOtaRebootStartedEntry(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ble_browser_ota_reboot_started),
                lines(
                    sourceCentralApp(),
                    bleBrowserOtaDeviceLine(deviceName, deviceAddress),
                    context.getString(R.string.activity_log_ble_browser_ota_file_label, fileName),
                ),
            )

        fun createBleBrowserOtaFailedEntry(
            stage: String,
            errorMessage: String,
            deviceName: String,
            deviceAddress: String,
            fileName: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ble_browser_ota_failed),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_ble_browser_ota_stage_label, stage),
                    context.getString(R.string.activity_log_ble_browser_ota_error_label, errorMessage),
                    bleBrowserOtaDeviceLine(deviceName, deviceAddress),
                    context.getString(R.string.activity_log_ble_browser_ota_file_label, fileName),
                ),
            )

        private fun bleBrowserOtaDetailLines(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
            fileSize: Int,
            reliableMode: Boolean? = null,
            fileType: String? = null,
        ): String {
            val detailLines = mutableListOf(sourceCentralApp())
            if (deviceName.isNotBlank() || deviceAddress.isNotBlank()) {
                detailLines.add(bleBrowserOtaDeviceLine(deviceName, deviceAddress))
            }
            detailLines.add(context.getString(R.string.activity_log_ble_browser_ota_file_label, fileName))
            if (fileSize > 0) {
                detailLines.add(context.getString(R.string.activity_log_ble_browser_ota_file_size_label, fileSize))
            }
            reliableMode?.let {
                val mode = if (it) "Reliable" else "Non-reliable"
                detailLines.add(context.getString(R.string.activity_log_ble_browser_ota_mode_label, mode))
            }
            fileType?.takeIf { it.isNotBlank() }?.let {
                detailLines.add(context.getString(R.string.activity_log_ble_browser_ota_file_type_label, it))
            }
            return detailLines.joinToString("\n")
        }

        private fun bleBrowserOtaOptionalContextLines(
            deviceName: String,
            deviceAddress: String,
            fileName: String,
        ): Array<String> {
            val lines = mutableListOf<String>()
            if (deviceName.isNotBlank() || deviceAddress.isNotBlank()) {
                lines.add(bleBrowserOtaDeviceLine(deviceName, deviceAddress))
            }
            if (fileName.isNotBlank()) {
                lines.add(context.getString(R.string.activity_log_ble_browser_ota_file_label, fileName))
            }
            return lines.toTypedArray()
        }

        private fun bleBrowserOtaDeviceLine(
            deviceName: String,
            deviceAddress: String,
        ): String {
            val name = deviceName.ifBlank { context.getString(R.string.unknown) }
            val address = deviceAddress.ifBlank { context.getString(R.string.unknown) }
            return context.getString(R.string.activity_log_ble_browser_ota_device_label, name, address)
        }

        fun createBleBrowserServiceRenamedEntry(
            uuid: String,
            previousName: String,
            newName: String,
        ): ActivityLogEntry =
            createBleBrowserEntityRenamedEntry(
                context.getString(R.string.activity_log_ble_browser_service_renamed),
                uuid,
                previousName,
                newName,
            )

        fun createBleBrowserCharacteristicRenamedEntry(
            uuid: String,
            previousName: String,
            newName: String,
        ): ActivityLogEntry =
            createBleBrowserEntityRenamedEntry(
                context.getString(R.string.activity_log_ble_browser_characteristic_renamed),
                uuid,
                previousName,
                newName,
            )

        fun createBleBrowserSessionRenamedEntry(
            previousName: String,
            newName: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ble_browser_session_renamed),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_ble_browser_session_renamed_description,
                        previousName,
                        newName,
                    ),
                ),
            )

        private fun createBleBrowserEntityRenamedEntry(
            title: String,
            uuid: String,
            previousName: String,
            newName: String,
        ): ActivityLogEntry {
            if (previousName == newName) {
                return entry(currentTime(), title, lines(sourceCentralApp()))
            }
            return entry(
                currentTime(),
                title,
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_ble_browser_entity_renamed_description,
                        uuid,
                        previousName,
                        newName,
                    ),
                ),
            )
        }

        fun createWifiCommissioningCompleteEntry(ipAddress: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_commissioning_complete),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_service_label,
                        context.getString(R.string.connected_device_protocol_aws_iot_lock),
                    ),
                    context.getString(R.string.activity_log_ip_address_label, ipAddress),
                ),
            )

        fun createSmartLockDemoReadyEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_smart_lock_demo_ready),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_smart_lock_demo_ready_description),
                ),
            )

        fun createSmartLockMqttMessageReceivedEntry(
            topic: String,
            payload: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_message_received),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_aws_iot_topic_label, topic),
                    context.getString(R.string.activity_log_smart_lock_mqtt_payload_label, payload),
                ),
            )

        fun createSmartLockControlModeEntry(modeLabel: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_smart_lock_control_mode),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_smart_lock_control_mode_description, modeLabel),
                ),
            )

        fun createSmartLockMqttPublishEntry(
            topic: String,
            body: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_smart_lock_mqtt_publish),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_topic_label, topic),
                    context.getString(R.string.activity_log_aws_iot_body_label, body),
                ),
            )

        fun createSmartLockStatusLoadedEntry(statusValue: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_smart_lock_status_loaded),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_value_label, statusValue),
                ),
            )

        fun createWifiOtaServerStartedEntry(
            ipAddress: String,
            port: String,
            fileName: String,
            fileSize: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_server_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_ip_address_label, ipAddress),
                    context.getString(R.string.activity_log_ota_port_label, port),
                    context.getString(R.string.activity_log_ota_file_name_label, fileName),
                    context.getString(R.string.activity_log_ota_file_size_label, fileSize.toString()),
                ),
            )

        fun createWifiOtaWaitingForClientEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_waiting_for_client),
                lines(
                    sourceSystem(),
                    context.getString(R.string.waiting_for_client_to_connect),
                ),
            )

        fun createWifiOtaClientConnectedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_client_connected),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.client_connected),
                ),
            )

        fun createWifiOtaTransferProgressEntry(
            percent: Int,
            packetCount: Int,
            totalPackets: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_transfer_progress, percent),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_ota_packets_label, packetCount, totalPackets),
                ),
            )

        fun createWifiOtaTransferCompleteEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_transfer_complete),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.firmware_update_completed),
                ),
            )

        fun createWifiOtaServerTimeoutEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_server_timeout),
                lines(
                    sourceSystem(),
                    context.getString(R.string.server_timeout),
                ),
            )

        fun createWifiOtaTcpTimeoutEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_ota_tcp_timeout),
                lines(
                    sourceSystem(),
                    context.getString(R.string.tcp_connect_timeout),
                ),
            )

        fun createWifiThroughputTestStartedEntry(
            modeLabel: String,
            ipAddress: String,
            port: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_test_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_wifi_throughput_mode_label, modeLabel),
                    context.getString(R.string.activity_log_ip_address_label, ipAddress),
                    context.getString(R.string.activity_log_wifi_throughput_port_label, port),
                ),
            )

        fun createWifiThroughputWaitingEntry(waitingForClient: Boolean): ActivityLogEntry {
            val message =
                if (waitingForClient) {
                    context.getString(R.string.activity_log_wifi_throughput_waiting_client)
                } else {
                    context.getString(R.string.activity_log_wifi_throughput_waiting_server)
                }
            return entry(
                currentTime(),
                message,
                lines(
                    sourceSystem(),
                    message,
                ),
            )
        }

        fun createWifiThroughputConnectedEntry(peerLabel: String?): ActivityLogEntry {
            val detailLines =
                buildList {
                    add(sourcePeripheral())
                    peerLabel?.takeIf { it.isNotBlank() }?.let {
                        add(context.getString(R.string.activity_log_ip_address_label, it))
                    }
                }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_connected),
                detailLines.joinToString("\n"),
            )
        }

        fun createWifiThroughputPerSecondEntry(
            intervalLabel: String,
            transfer: String,
            bandwidthMbps: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_per_second, intervalLabel),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_wifi_throughput_transfer_label, transfer),
                    context.getString(R.string.activity_log_wifi_throughput_bandwidth_label, bandwidthMbps),
                ),
            )

        fun createWifiThroughputTestCompletedEntry(
            totalBytes: Long,
            bandwidthMbps: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_test_completed),
                lines(
                    sourceSystem(),
                    context.getString(
                        R.string.activity_log_wifi_throughput_bytes_label,
                        totalBytes.toString(),
                    ),
                    context.getString(R.string.activity_log_wifi_throughput_bandwidth_label, bandwidthMbps),
                ),
            )

        fun createWifiThroughputConnectionFailedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_connection_failed),
                lines(
                    sourceSystem(),
                    context.getString(R.string.connection_couldn_t_be_established),
                ),
            )

        fun createWifiThroughputTlsZeroBytesEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_tls_zero_bytes),
                lines(
                    sourceSystem(),
                    context.getString(R.string.ensure_right_combination_of_fw_is_flashed),
                ),
            )

        fun createWifiThroughputTestCancelledEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_test_cancelled),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                ),
            )

        fun createWifiThroughputDisconnectedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_throughput_disconnected),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.status_connection_lost),
                ),
            )

        fun createEnergyHarvestingScanStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_energy_harvesting_scan_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_energy_harvesting_scan_started_description),
                ),
            )

        fun createEnergyHarvestingDeviceFoundEntry(
            deviceAddress: String,
            deviceIdentifier: String?,
        ): ActivityLogEntry {
            val detailLines =
                buildList {
                    add(sourcePeripheral())
                    add(context.getString(R.string.activity_log_triggered_by_device))
                    add(context.getString(R.string.activity_log_energy_harvesting_device_address_label, deviceAddress))
                    deviceIdentifier?.takeIf { it.isNotBlank() }?.let {
                        add(context.getString(R.string.activity_log_energy_harvesting_device_id_label, it))
                    }
                }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_energy_harvesting_device_found),
                detailLines.joinToString("\n"),
            )
        }

        fun createEnergyHarvestingAdvertisementEntry(
            voltageMv: Int?,
            rssi: Int,
            advIntervalMs: Int,
            deviceAddress: String?,
        ): ActivityLogEntry {
            val detailLines =
                buildList {
                    add(sourcePeripheral())
                    add(context.getString(R.string.activity_log_triggered_by_device))
                    deviceAddress?.takeIf { it.isNotBlank() }?.let {
                        add(context.getString(R.string.activity_log_energy_harvesting_device_address_label, it))
                    }
                    voltageMv?.let {
                        add(context.getString(R.string.activity_log_energy_harvesting_voltage_label, it))
                    }
                    add(context.getString(R.string.activity_log_energy_harvesting_rssi_label, rssi))
                    add(context.getString(R.string.activity_log_energy_harvesting_adv_interval_label, advIntervalMs))
                }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_energy_harvesting_advertisement),
                detailLines.joinToString("\n"),
            )
        }

        fun createEnergyHarvestingScanStoppedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_energy_harvesting_scan_stopped),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                ),
            )

        fun createDevKitSensorConnectedEntry(ipAddress: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_dev_kit_sensor_connected),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_ip_address_label, ipAddress),
                ),
            )

        fun createDevKitSensorHttpGetRequestEntry(endpoint: String): ActivityLogEntry =
            entry(
                currentTime(),
                devKitSensorHttpTitle(R.string.activity_log_dev_kit_sensor_http_get, endpoint),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_dev_kit_sensor_endpoint_label, endpoint),
                ),
            )

        fun createDevKitSensorHttpGetResponseEntry(
            endpoint: String,
            statusCode: Int,
            valueSummary: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                devKitSensorHttpTitle(R.string.activity_log_dev_kit_sensor_http_response, endpoint),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_dev_kit_sensor_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_dev_kit_sensor_status_code_label, statusCode),
                    context.getString(R.string.activity_log_value_label, valueSummary),
                ),
            )

        fun createDevKitSensorHttpPostRequestEntry(
            endpoint: String,
            bodySummary: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                devKitSensorHttpTitle(R.string.activity_log_dev_kit_sensor_http_post, endpoint),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_dev_kit_sensor_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_dev_kit_sensor_body_label, bodySummary),
                ),
            )

        fun createDevKitSensorHttpPostResponseEntry(
            endpoint: String,
            statusCode: Int,
            valueSummary: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                devKitSensorHttpTitle(R.string.activity_log_dev_kit_sensor_http_response, endpoint),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_dev_kit_sensor_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_dev_kit_sensor_status_code_label, statusCode),
                    context.getString(R.string.activity_log_value_label, valueSummary),
                ),
            )

        fun createDevKitSensorAllSensorsLoadedEntry(summary: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_dev_kit_sensor_all_sensors_loaded),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_value_label, summary),
                ),
            )

        fun createWifiProvisioningDeviceConnectedEntry(ipAddress: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_provisioning_device_connected),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_ip_address_label, ipAddress),
                ),
            )

        fun createWifiProvisioningHttpGetRequestEntry(
            endpoint: String,
            targetLabel: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                wifiProvisioningHttpTitle(R.string.activity_log_wifi_provisioning_http_get, targetLabel),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_wifi_provisioning_endpoint_label, endpoint),
                ),
            )

        fun createWifiProvisioningHttpPostRequestEntry(
            endpoint: String,
            targetLabel: String,
            bodySummary: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                wifiProvisioningHttpTitle(R.string.activity_log_wifi_provisioning_http_post, targetLabel),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_wifi_provisioning_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_wifi_provisioning_body_label, bodySummary),
                ),
            )

        fun createWifiProvisioningHttpResponseEntry(
            endpoint: String,
            targetLabel: String,
            statusCode: Int,
            valueSummary: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                wifiProvisioningHttpTitle(R.string.activity_log_wifi_provisioning_http_response, targetLabel),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_wifi_provisioning_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_wifi_provisioning_status_code_label, statusCode),
                    context.getString(R.string.activity_log_value_label, valueSummary),
                ),
            )

        fun createWifiProvisioningHttpFailedEntry(
            endpoint: String,
            targetLabel: String,
            errorMessage: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                wifiProvisioningHttpTitle(R.string.activity_log_wifi_provisioning_http_failed, targetLabel),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_wifi_provisioning_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_wifi_provisioning_error_label, errorMessage),
                ),
            )

        fun createWifiProvisioningNetworksLoadedEntry(count: Int): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_wifi_provisioning_networks_loaded),
                lines(
                    sourcePeripheral(),
                    context.getString(
                        R.string.activity_log_value_label,
                        context.getString(R.string.activity_log_wifi_provisioning_networks_found, count),
                    ),
                ),
            )

        fun createAwsIotDashboardReadyEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_dashboard_ready),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_dashboard_ready_description),
                ),
            )

        fun createAwsIotNetworkOnlineEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_network_online),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_aws_iot_network_online_description),
                ),
            )

        fun createAwsIotCertificateSelectedEntry(fileName: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_certificate_selected),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_file_name_label, fileName),
                ),
            )

        fun createAwsIotTopicsConfiguredEntry(
            subscribeTopic: String,
            publishTopic: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_topics_configured),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_subscribe_topic_label, subscribeTopic),
                    context.getString(R.string.activity_log_aws_iot_publish_topic_label, publishTopic),
                ),
            )

        fun createAwsIotConnectRequestedEntry(
            certificateFile: String,
            endpoint: String,
            subscribeTopic: String,
            publishTopic: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_connect_requested),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_certificate_file_label, certificateFile),
                    context.getString(R.string.activity_log_aws_iot_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_aws_iot_subscribe_topic_label, subscribeTopic),
                    context.getString(R.string.activity_log_aws_iot_publish_topic_label, publishTopic),
                    context.getString(R.string.activity_log_aws_iot_certificate_password_provided),
                ),
            )

        fun createAwsIotCertificateImportStartedEntry(certificateFile: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_certificate_import_started),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_certificate_file_label, certificateFile),
                ),
            )

        fun createAwsIotCertificateImportedEntry(certificateFile: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_certificate_imported),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_certificate_file_label, certificateFile),
                ),
            )

        fun createAwsIotMqttConnectingEntry(
            certificateFile: String,
            endpoint: String,
            subscribeTopic: String,
            publishTopic: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_connecting),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_certificate_file_label, certificateFile),
                    context.getString(R.string.activity_log_aws_iot_endpoint_label, endpoint),
                    context.getString(R.string.activity_log_aws_iot_subscribe_topic_label, subscribeTopic),
                    context.getString(R.string.activity_log_aws_iot_publish_topic_label, publishTopic),
                    context.getString(R.string.activity_log_aws_iot_certificate_password_provided),
                ),
            )

        fun createAwsIotMqttSubscribeEntry(topic: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_subscribe),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_subscribe_topic_label, topic),
                ),
            )

        fun createAwsIotConnectionFailedEntry(reason: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_connection_failed),
                lines(sourceSystem(), reason),
            )

        fun createAwsIotSubscribeFailedEntry(reason: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_subscribe_failed),
                lines(sourceSystem(), reason),
            )

        fun createAwsIotMqttMessageReceivedEntry(
            topic: String,
            payloadSizeBytes: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_message_received),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_aws_iot_topic_label, topic),
                    context.getString(R.string.activity_log_aws_iot_payload_size_label, payloadSizeBytes),
                ),
            )

        fun createAwsIotMqttDecodeFailedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_decode_failed),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_aws_iot_decode_failed_description),
                ),
            )

        fun createAwsIotSensorDataLoadedEntry(sensorValue: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_sensor_data_loaded),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_value_label, sensorValue),
                ),
            )

        fun createAwsIotMqttPublishLedEntry(
            topic: String,
            body: String,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_publish_led),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_topic_label, topic),
                    context.getString(R.string.activity_log_aws_iot_body_label, body),
                ),
            )

        fun createAwsIotLedControlOpenedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_led_control_opened),
                centralAppTriggeredLines(),
            )

        fun createAwsIotLedControlClosedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_led_control_closed),
                centralAppTriggeredLines(),
            )

        fun createAwsIotMotionOpenedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_motion_opened),
                centralAppTriggeredLines(),
            )

        fun createAwsIotMotionClosedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_motion_closed),
                centralAppTriggeredLines(),
            )

        fun createAwsIotPublishFailedEntry(reason: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_publish_failed),
                centralAppTriggeredLines(reason),
            )

        fun createAwsIotMessageTimeoutEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_message_timeout),
                lines(sourceSystem()),
            )

        fun createAwsIotConnectionLostEntry(reason: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_connection_lost),
                lines(sourceSystem(), reason),
            )

        fun createAwsIotMqttUnsubscribeEntry(topic: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_aws_iot_mqtt_unsubscribe),
                centralAppTriggeredLines(
                    context.getString(R.string.activity_log_aws_iot_topic_label, topic),
                ),
            )

        fun createAwsIotDisconnectedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_disconnected),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_disconnected_description),
                ),
            )

        fun createProtocolIdentifiedEntry(gattService: GattService): ActivityLogEntry {
            val serviceLabel = ConnectedLightingLogValueDecoder.protocolLabel(context, gattService)
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_protocol_identified),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_service_label, serviceLabel),
                ),
            )
        }

        fun createPhyUpdateRequestEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_throughput_phy_update_request),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_throughput_phy_update_description),
                ),
            )

        fun createDataTransferEntry(
            speedBitsPerSec: Int,
            packetCount: Int,
            pduSize: Int,
            isUpload: Boolean,
            notifications: Boolean,
        ): ActivityLogEntry {
            val direction = ThroughputLogValueDecoder.directionLabel(context, isUpload)
            val mode = ThroughputLogValueDecoder.transmissionModeLabel(context, notifications)
            val throughput = ThroughputLogValueDecoder.formatThroughputKbps(speedBitsPerSec)
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_throughput_data_transfer),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_throughput_direction_label, direction),
                    context.getString(R.string.activity_log_throughput_mode_label, mode),
                    context.getString(R.string.activity_log_throughput_packets_label, packetCount),
                    context.getString(R.string.activity_log_throughput_throughput_label, throughput),
                    context.getString(R.string.activity_log_throughput_pdu_label, pduSize),
                ),
            )
        }

        fun createTestModeChangedEntry(notifications: Boolean): ActivityLogEntry {
            val mode = ThroughputLogValueDecoder.transmissionModeLabel(context, notifications)
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_throughput_test_mode_changed),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_throughput_mode_label, mode),
                ),
            )
        }

        fun createThroughputTransmissionWriteRequestEntry(toggleOn: Boolean): ActivityLogEntry {
            val hexSuffix = if (toggleOn) "0x01" else "0x00"
            val testState =
                if (toggleOn) {
                    context.getString(R.string.activity_log_throughput_test_active)
                } else {
                    context.getString(R.string.activity_log_throughput_test_inactive)
                }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_write_request, hexSuffix),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_throughput_characteristic_label,
                        ThroughputLogValueDecoder.transmissionOnCharacteristicLabel(context),
                    ),
                    testState,
                ),
            )
        }

        fun createThroughputResultReceivedEntry(value: ByteArray?): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_throughput_result_received),
                lines(
                    sourcePeripheral(),
                    context.getString(
                        R.string.activity_log_throughput_characteristic_label,
                        ThroughputLogValueDecoder.throughputResultCharacteristicLabel(context),
                    ),
                    context.getString(
                        R.string.activity_log_value_label,
                        ThroughputLogValueDecoder.formatResultHexValue(value),
                    ),
                ),
            )

        fun createRangeTestModeSelectedEntry(txMode: Boolean): ActivityLogEntry {
            val modeLabel =
                if (txMode) {
                    context.getString(R.string.activity_log_range_test_mode_tx)
                } else {
                    context.getString(R.string.activity_log_range_test_mode_rx)
                }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_range_test_mode_selected),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_value_label, modeLabel),
                ),
            )
        }

        fun createRangeTestRunningStateEntry(running: Boolean): ActivityLogEntry {
            val stateLabel =
                if (running) {
                    context.getString(R.string.activity_log_range_test_running_on)
                } else {
                    context.getString(R.string.activity_log_range_test_running_off)
                }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_range_test_running_state_changed),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_value_label, stateLabel),
                ),
            )
        }

        fun createRangeTestRxTestStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_range_test_rx_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_range_test_rx_started_description),
                ),
            )

        fun createRangeTestMetricsSummaryEntry(
            bucket: RangeTestLogBucket,
            primaryCount: Int,
            totalCount: Int,
            per: Float?,
            ma: Float?,
            rssi: Int?,
        ): ActivityLogEntry =
            createRangeTestResultEntry(
                title = context.getString(R.string.activity_log_range_test_metrics_summary),
                bucket = bucket,
                primaryCount = primaryCount,
                totalCount = totalCount,
                per = per,
                ma = ma,
                rssi = rssi,
            )

        fun createRangeTestProgressEntry(
            bucket: RangeTestLogBucket,
            primaryCount: Int,
            totalCount: Int,
            per: Float?,
            ma: Float?,
            rssi: Int?,
        ): ActivityLogEntry =
            createRangeTestResultEntry(
                title = context.getString(R.string.activity_log_range_test_progress),
                bucket = bucket,
                primaryCount = primaryCount,
                totalCount = totalCount,
                per = per,
                ma = ma,
                rssi = rssi,
            )

        private fun createRangeTestResultEntry(
            title: String,
            bucket: RangeTestLogBucket,
            primaryCount: Int,
            totalCount: Int,
            per: Float?,
            ma: Float?,
            rssi: Int?,
        ): ActivityLogEntry {
            val detailLines = mutableListOf(sourcePeripheral())
            when (bucket) {
                RangeTestLogBucket.RX -> {
                    if (rssi != null) {
                        detailLines.add(context.getString(R.string.activity_log_range_test_rssi_label, rssi))
                    }
                    detailLines.add(context.getString(R.string.activity_log_range_test_rx_count_label, primaryCount))
                    detailLines.add(context.getString(R.string.activity_log_range_test_rx_total_label, totalCount))
                    detailLines.add(
                        context.getString(
                            R.string.activity_log_range_test_per_label,
                            formatRangeTestPercentage(per ?: 0f),
                        ),
                    )
                    detailLines.add(
                        context.getString(
                            R.string.activity_log_range_test_ma_label,
                            formatRangeTestPercentage(ma ?: 0f),
                        ),
                    )
                }

                RangeTestLogBucket.TX -> {
                    detailLines.add(context.getString(R.string.activity_log_range_test_packets_sent_label, primaryCount))
                    detailLines.add(context.getString(R.string.activity_log_range_test_tx_total_label, totalCount))
                    ma?.let {
                        detailLines.add(
                            context.getString(
                                R.string.activity_log_range_test_ma_label,
                                formatRangeTestPercentage(it),
                            ),
                        )
                    }
                }
            }
            return entry(
                currentTime(),
                title,
                detailLines.joinToString("\n"),
            )
        }

        private fun formatRangeTestPercentage(value: Float): String = String.format(Locale.US, "%.1f", value)

        fun createConnectedEntry(
            time: String,
            deviceName: String,
        ): ActivityLogEntry =
            entry(
                time,
                context.getString(R.string.activity_log_connected),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_device_label, deviceName),
                ),
            )

        fun createDisconnectedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                disconnectedTitle(),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_disconnected_description),
                ),
            )

        fun createBleBrowserSessionEndedEntry(deviceName: String): ActivityLogEntry =
            entry(
                currentTime(),
                bleBrowserSessionEndedTitle(),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_ble_browser_session_ended_description, deviceName),
                ),
            )

        fun bleBrowserSessionEndedTitle(): String = context.getString(R.string.activity_log_ble_browser_session_ended)

        fun bleBrowserCardTitle(deviceName: String): String {
            val deviceLabel = deviceName.trim().ifBlank { context.getString(R.string.unknown) }
            return context.getString(R.string.activity_log_ble_browser_card_title, deviceLabel)
        }

        fun createMotionDataEntry(
            orientationX: Float,
            orientationY: Float,
            orientationZ: Float,
            accelerationX: Float,
            accelerationY: Float,
            accelerationZ: Float,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_motion_data),
                lines(
                    sourcePeripheral(),
                    context.getString(
                        R.string.activity_log_motion_orientation,
                        MotionLogValueDecoder.formatOrientationComponent(orientationX),
                        MotionLogValueDecoder.formatOrientationComponent(orientationY),
                        MotionLogValueDecoder.formatOrientationComponent(orientationZ),
                    ),
                    context.getString(
                        R.string.activity_log_motion_acceleration,
                        MotionLogValueDecoder.formatAccelerationComponent(accelerationX),
                        MotionLogValueDecoder.formatAccelerationComponent(accelerationY),
                        MotionLogValueDecoder.formatAccelerationComponent(accelerationZ),
                    ),
                ),
            )

        fun createChannelSoundingSessionStartedEntry(
            technology: String,
            frequency: String,
            duration: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_session_started),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_channel_sounding_session_started_description,
                        technology,
                        frequency,
                        duration,
                    ),
                ),
            )

        fun createChannelSoundingSessionStoppedEntry(manualStop: Boolean): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_session_stopped),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_channel_sounding_session_stopped_description,
                        ChannelSoundingLogValueDecoder.sessionStopReasonLabel(context, manualStop),
                    ),
                ),
            )

        fun createChannelSoundingMeasurementsPausedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_measurements_paused),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_channel_sounding_measurements_paused_description),
                ),
            )

        fun createChannelSoundingMeasurementsResumedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_measurements_resumed),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_channel_sounding_measurements_resumed_description),
                ),
            )

        fun createChannelSoundingDistanceEntry(
            rawDistanceMeters: Double,
            filteredDistanceMeters: Double,
            confidence: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_distance_measurement),
                lines(
                    sourcePeripheral(),
                    context.getString(
                        R.string.activity_log_channel_sounding_distance_raw,
                        ChannelSoundingLogValueDecoder.formatDistanceMeters(rawDistanceMeters),
                    ),
                    context.getString(
                        R.string.activity_log_channel_sounding_distance_filtered,
                        ChannelSoundingLogValueDecoder.formatDistanceMeters(filteredDistanceMeters),
                    ),
                    context.getString(
                        R.string.activity_log_channel_sounding_confidence_label,
                        ChannelSoundingLogValueDecoder.confidenceLabel(context, confidence),
                    ),
                ),
            )

        fun createChannelSoundingBondingStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_bonding_started),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_channel_sounding_bonding_started_description),
                ),
            )

        fun createChannelSoundingBondedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_bonded),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_channel_sounding_bonded_description),
                ),
            )

        fun createChannelSoundingBondFailedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_bond_failed),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_channel_sounding_bond_failed_description),
                ),
            )

        fun createChannelSoundingConfigUpdatedEntry(
            frequency: String,
            duration: Int,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_config_updated),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_channel_sounding_config_updated_description,
                        frequency,
                        duration,
                    ),
                ),
            )

        fun createChannelSoundingKalmanFilterEntry(enabled: Boolean): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_kalman_filter),
                lines(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_channel_sounding_kalman_filter_description,
                        enabled.toString(),
                    ),
                ),
            )

        fun createChannelSoundingPoorSignalEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_poor_signal),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_channel_sounding_poor_signal_description),
                ),
            )

        fun createChannelSoundingSessionStallEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_session_stall),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_channel_sounding_session_stall_description),
                ),
            )

        fun createChannelSoundingReconnectEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_reconnect),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_channel_sounding_reconnect_description),
                ),
            )

        fun createChannelSoundingOutlierEntry(
            rawDistanceMeters: Double,
            filteredDistanceMeters: Double,
        ): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_channel_sounding_outlier_detected),
                lines(
                    sourcePeripheral(),
                    context.getString(
                        R.string.activity_log_channel_sounding_outlier_description,
                        ChannelSoundingLogValueDecoder.formatDistanceMeters(rawDistanceMeters),
                        ChannelSoundingLogValueDecoder.formatDistanceMeters(filteredDistanceMeters),
                    ),
                ),
            )

        fun createReflectorConnectedEntry(deviceName: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_connected),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                    context.getString(R.string.activity_log_device_label, deviceName),
                ),
            )

        fun createReflectorDisconnectedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_disconnected),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_disconnected_description),
                ),
            )

        fun createReflectorPhaseEntry(
            phaseLabel: String,
            detail: String?,
        ): ActivityLogEntry {
            val detailLines =
                buildList {
                    add(sourceSystem())
                    add(context.getString(R.string.activity_log_reflector_phase_label, phaseLabel))
                    detail?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            return entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_phase_changed),
                detailLines.joinToString("\n"),
            )
        }

        fun createReflectorLockStateEntry(stateLabel: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_lock_state_changed),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_reflector_lock_state_label, stateLabel),
                ),
            )

        fun createReflectorCsStartedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_cs_started),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                ),
            )

        fun createReflectorCsStoppedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_cs_stopped),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_triggered_by_app),
                ),
            )

        fun createReflectorServicesDiscoveredEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_services_discovered),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_reflector_services_discovered_description),
                ),
            )

        fun createReflectorServiceDiscoveryFailedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_service_discovery_failed),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_reflector_service_discovery_failed_description),
                ),
            )

        fun createReflectorNotifySubscribedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_notify_subscribed),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_reflector_notify_subscribed_description),
                ),
            )

        fun createReflectorGattUnavailableEntry(message: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_gatt_unavailable),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_reflector_gatt_unavailable_description, message),
                ),
            )

        fun createReflectorReconnectedEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_reconnected),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_reflector_reconnected_description),
                ),
            )

        fun createReflectorSessionLostEntry(reason: String): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_session_lost),
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_reflector_session_lost_description, reason),
                ),
            )

        fun createReflectorRetrySetupEntry(): ActivityLogEntry =
            entry(
                currentTime(),
                context.getString(R.string.activity_log_reflector_retry_setup),
                lines(
                    sourceCentralApp(),
                    context.getString(R.string.activity_log_reflector_retry_setup_description),
                ),
            )

        fun connectedTitle(): String = context.getString(R.string.activity_log_connected)

        fun discoverServicesRequestTitle(): String = context.getString(R.string.activity_log_discover_services_request)

        fun demoStartedTitle(): String = context.getString(R.string.activity_log_demo_started)

        fun currentTime(): String = TIME_FORMAT.format(Date())

        private fun formatConnectionState(log: ConnectionStateChangeLog): List<ActivityLogEntry> =
            when (log.connectionNewState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    listOf(
                        entry(
                            log.logTime,
                            context.getString(R.string.activity_log_connected),
                            lines(
                                sourceCentralApp(),
                                context.getString(R.string.activity_log_triggered_by_app),
                                context.getString(
                                    R.string.activity_log_device_label,
                                    log.bluetoothGatt.device.name ?: context.getString(R.string.unknown),
                                ),
                            ),
                        ),
                    )
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    listOf(
                        entry(
                            log.logTime,
                            context.getString(R.string.activity_log_disconnected),
                            lines(
                                sourceSystem(),
                                context.getString(R.string.activity_log_disconnected_description),
                            ),
                        ),
                    )
                }

                else -> {
                    emptyList()
                }
            }

        private fun formatGattParameterLog(log: GattOperationWithParameterLog): List<ActivityLogEntry> =
            when (log.operationType) {
                GattOperationLog.Type.SERVICES_DISCOVERED -> formatServicesDiscovered(log)
                GattOperationLog.Type.MTU_CHANGED -> listOf(formatMtuChangedEntry(log))
                GattOperationLog.Type.READ_RSSI -> listOf(formatRssiReadEntry(log))
                GattOperationLog.Type.PHY_UPDATED -> listOf(formatPhyUpdatedEntry(log))
                else -> emptyList()
            }

        private fun formatMtuChangedEntry(log: GattOperationWithParameterLog): ActivityLogEntry {
            val mtu = parseIntParameter(log.gattParameterMessage, "mtu") ?: 0
            return entry(
                log.logTime,
                context.getString(R.string.activity_log_mtu_changed),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_mtu_changed_description, mtu),
                ),
            )
        }

        private fun formatRssiReadEntry(log: GattOperationWithParameterLog): ActivityLogEntry {
            val rssi = parseIntParameter(log.gattParameterMessage, "rssi") ?: 0
            return entry(
                log.logTime,
                context.getString(R.string.activity_log_rssi_read),
                lines(
                    sourcePeripheral(),
                    context.getString(R.string.activity_log_rssi_read_description, rssi),
                ),
            )
        }

        private fun formatPhyUpdatedEntry(log: GattOperationWithParameterLog): ActivityLogEntry {
            val txPhy = parseIntParameter(log.gattParameterMessage, "txPhy") ?: 0
            val rxPhy = parseIntParameter(log.gattParameterMessage, "rxPhy") ?: 0
            return entry(
                log.logTime,
                context.getString(R.string.activity_log_phy_updated),
                lines(
                    sourcePeripheral(),
                    context.getString(
                        R.string.activity_log_phy_updated_description,
                        formatPhyLabel(txPhy),
                        formatPhyLabel(rxPhy),
                    ),
                ),
            )
        }

        private fun parseIntParameter(
            message: String?,
            key: String,
        ): Int? {
            if (message.isNullOrBlank()) return null
            val regex = Regex("""$key\s*=\s*(-?\d+)""")
            return regex
                .find(message)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
        }

        private fun formatPhyLabel(phy: Int): String =
            when (phy) {
                1 -> "1M"
                2 -> "2M"
                3 -> "Coded"
                else -> phy.toString()
            }

        private fun formatServicesDiscovered(log: GattOperationWithParameterLog): List<ActivityLogEntry> {
            val entries = mutableListOf<ActivityLogEntry>()
            val services = log.bluetoothGatt.services
            entries.add(
                entry(
                    log.logTime,
                    context.getString(R.string.activity_log_discover_services_request),
                    lines(
                        sourcePeripheral(),
                        context.getString(R.string.activity_log_discover_services_request_description),
                    ),
                ),
            )
            val requestLines = mutableListOf(sourceCentralApp())
            requestLines.add(context.getString(R.string.activity_log_discover_characteristics_request_description))
            services.forEach { service ->
                requestLines.add(formatServiceBullet(service))
            }
            entries.add(
                entry(
                    log.logTime,
                    context.getString(R.string.activity_log_discover_characteristics_request),
                    requestLines.joinToString("\n"),
                ),
            )
            services.forEach { service ->
                entries.add(buildCharacteristicsDiscoveredEntry(log.logTime, service))
            }
            return entries
        }

        private fun buildCharacteristicsDiscoveredEntry(
            time: String,
            service: android.bluetooth.BluetoothGattService,
        ): ActivityLogEntry {
            val detailLines =
                mutableListOf(
                    sourcePeripheral(),
                    context.getString(
                        R.string.activity_log_service_uuid_label,
                        formatShortServiceUuid(service.uuid) ?: formatUuid(service.uuid),
                    ),
                    context.getString(R.string.activity_log_characteristics_header),
                )
            detailLines.addAll(service.characteristics.map { formatCharacteristicBullet(it) })
            return entry(
                time,
                context.getString(
                    R.string.activity_log_characteristics_discovered,
                    serviceDisplayName(service.uuid),
                ),
                detailLines.joinToString("\n"),
            )
        }

        private fun formatGattDataLog(log: GattOperationWithDataLog): List<ActivityLogEntry> {
            if (ThroughputLogValueDecoder.isSuppressedDataCharacteristic(log.characteristicUuid)) {
                return emptyList()
            }
            if (RangeTestLogValueDecoder.isSuppressedDataCharacteristic(log.characteristicUuid)) {
                return emptyList()
            }
            if (MotionLogValueDecoder.isSuppressedDataCharacteristic(log.characteristicUuid)) {
                return emptyList()
            }
            if (log.operationType == GattOperationLog.Type.WRITE_DESCRIPTOR &&
                isCccdDescriptorUuid(log.characteristicUuid)
            ) {
                return listOf(formatNotificationsEnabledEntry(log))
            }
            if (isCccdDescriptorUuid(log.characteristicUuid)) {
                return emptyList()
            }
            if (log.operationType == GattOperationLog.Type.WRITE_CHARACTERISTIC &&
                log.characteristicUuid == UuidConsts.OTA_DATA
            ) {
                return emptyList()
            }
            val characteristic = resolveCharacteristic(log.bluetoothGatt, log.characteristicUuid)
            return when (log.operationType) {
                GattOperationLog.Type.CHARACTERISTIC_CHANGED -> {
                    listOf(
                        if (characteristic != null) {
                            formatNotificationEntry(log, characteristic)
                        } else {
                            formatNotificationEntryFallback(log)
                        },
                    )
                }

                GattOperationLog.Type.READ_CHARACTERISTIC -> {
                    listOf(
                        if (characteristic != null) {
                            formatReadResponseEntry(log, characteristic)
                        } else {
                            formatReadResponseEntryFallback(log)
                        },
                    )
                }

                GattOperationLog.Type.WRITE_CHARACTERISTIC -> {
                    listOf(
                        if (characteristic != null) {
                            formatWriteConfirmedEntry(log, characteristic)
                        } else {
                            formatWriteConfirmedEntryFallback(log)
                        },
                    )
                }

                GattOperationLog.Type.READ_DESCRIPTOR -> {
                    listOf(
                        formatReadDescriptorResponseEntry(log),
                    )
                }

                else -> {
                    emptyList()
                }
            }
        }

        private fun formatReadDescriptorResponseEntry(log: GattOperationWithDataLog): ActivityLogEntry {
            val descriptor = resolveDescriptor(log.bluetoothGatt, log.characteristicUuid)
            val characteristic = descriptor?.characteristic
            val detail =
                if (descriptor != null && characteristic != null) {
                    descriptorDetailBlock(
                        log.bluetoothGatt,
                        characteristic,
                        descriptor,
                        log.dataValue,
                        sourcePeripheral(),
                        isReadResponse = true,
                    )
                } else {
                    lines(
                        sourcePeripheral(),
                        context.getString(
                            R.string.activity_log_uuid_label,
                            formatUuid(log.characteristicUuid),
                        ),
                        formatPayloadDataLine(log.characteristicUuid, log.dataValue)
                            ?: formatHexDataLine(log.dataValue).orEmpty(),
                    )
                }
            return entry(
                log.logTime,
                context.getString(
                    R.string.activity_log_read_descriptor_response,
                    formatPayloadHexSuffix(log.dataValue),
                ),
                detail,
            )
        }

        private fun formatNotificationEntryFallback(log: GattOperationWithDataLog): ActivityLogEntry {
            if (EslLogValueDecoder.isEslCharacteristic(log.characteristicUuid)) {
                return entry(
                    log.logTime,
                    EslLogValueDecoder.formatNotifyResponseTitle(context),
                    EslLogValueDecoder.formatDetailBlock(
                        context = context,
                        uuid = log.characteristicUuid,
                        value = log.dataValue,
                        sourceLine = sourcePeripheral(),
                        includeNotifyFields = EslLogValueDecoder.isEslControlPoint(log.characteristicUuid),
                    ),
                )
            }
            if (ThroughputLogValueDecoder.isThroughputResultCharacteristic(log.characteristicUuid)) {
                return entry(
                    log.logTime,
                    context.getString(R.string.activity_log_throughput_result_received),
                    lines(
                        sourcePeripheral(),
                        context.getString(
                            R.string.activity_log_throughput_characteristic_label,
                            ThroughputLogValueDecoder.throughputResultCharacteristicLabel(context),
                        ),
                        context.getString(
                            R.string.activity_log_value_label,
                            ThroughputLogValueDecoder.formatResultHexValue(log.dataValue),
                        ),
                    ),
                )
            }
            val detailLines = mutableListOf<String>()
            detailLines.add(sourcePeripheral())
            detailLines.add(
                context.getString(
                    R.string.activity_log_uuid_label,
                    formatShortCharacteristicUuid(log.characteristicUuid) ?: formatUuid(log.characteristicUuid),
                ),
            )
            notificationValueLabel(log.characteristicUuid, log.dataValue, resolveServiceUuid(log))?.let { detailLines.add(it) }
                ?: formatPayloadDataLine(log.characteristicUuid, log.dataValue)?.let { detailLines.add(it) }
            return entry(
                log.logTime,
                context.getString(
                    R.string.activity_log_notify_response,
                    formatPayloadHexSuffix(log.dataValue),
                ),
                detailLines.joinToString("\n"),
            )
        }

        private fun formatReadResponseEntryFallback(log: GattOperationWithDataLog): ActivityLogEntry {
            val characteristic = resolveCharacteristic(log.bluetoothGatt, log.characteristicUuid)
            if (characteristic != null) {
                return formatReadResponseEntry(log, characteristic)
            }
            val detailLines = mutableListOf<String>()
            detailLines.add(sourcePeripheral())
            detailLines.add(
                context.getString(
                    R.string.activity_log_uuid_label,
                    formatCharacteristicUuidLabel(log.characteristicUuid),
                ),
            )
            wifiCharacteristicRoleLine(log.characteristicUuid, log.dataValue)?.let { detailLines.add(it) }
            if (isSmartLockReadResponse(log.characteristicUuid, log.dataValue)) {
                detailLines.addAll(
                    SmartLockLogValueDecoder.formatReadResponseLines(context, log.dataValue),
                )
            } else if (GattCharacteristic.fromUuid(log.characteristicUuid) == GattCharacteristic.WifiCommissioningRead ||
                GattCharacteristic.fromUuid(log.characteristicUuid) == GattCharacteristic.WifiCommissioningNotify
            ) {
                formatHexDataLine(log.dataValue)?.let { detailLines.add(it) }
                detailLines.addAll(
                    WifiCommissioningLogValueDecoder.formatReadResponseLines(
                        context,
                        log.dataValue,
                        log.bluetoothGatt.device.address,
                    ),
                )
            } else {
                readResponseValueLabel(log.characteristicUuid, log.dataValue, resolveServiceUuid(log))?.let { detailLines.add(it) }
                    ?: formatPayloadDataLine(log.characteristicUuid, log.dataValue)?.let { detailLines.add(it) }
            }
            return entry(
                log.logTime,
                context.getString(
                    R.string.activity_log_read_response,
                    formatPayloadHexSuffix(log.dataValue),
                ),
                detailLines.joinToString("\n"),
            )
        }

        private fun formatWriteConfirmedEntryFallback(log: GattOperationWithDataLog): ActivityLogEntry {
            val characteristic = resolveCharacteristic(log.bluetoothGatt, log.characteristicUuid)
            if (characteristic != null) {
                return formatWriteConfirmedEntry(log, characteristic)
            }
            if (EslLogValueDecoder.isEslCharacteristic(log.characteristicUuid)) {
                return entry(
                    log.logTime,
                    EslLogValueDecoder.formatWriteConfirmedTitle(
                        context,
                        log.characteristicUuid,
                        log.dataValue,
                    ),
                    EslLogValueDecoder.formatDetailBlock(
                        context = context,
                        uuid = log.characteristicUuid,
                        value = log.dataValue,
                        sourceLine = sourcePeripheral(),
                    ),
                )
            }
            val detailLines = mutableListOf(sourcePeripheral())
            detailLines.add(
                context.getString(
                    R.string.activity_log_uuid_label,
                    formatCharacteristicUuidLabel(log.characteristicUuid),
                ),
            )
            wifiCharacteristicRoleLine(log.characteristicUuid, log.dataValue)?.let { detailLines.add(it) }
            formatHexDataLine(log.dataValue)?.let { detailLines.add(it) }
            val title =
                if (GattCharacteristic.fromUuid(log.characteristicUuid) == GattCharacteristic.WifiCommissioningWrite ||
                    BlinkyThunderboardLogValueDecoder.isThunderboardIoWriteCharacteristic(log.characteristicUuid)
                ) {
                    context.getString(R.string.activity_log_write_response)
                } else {
                    context.getString(
                        R.string.activity_log_write_confirmed,
                        formatPayloadHexSuffix(log.dataValue),
                    )
                }
            return entry(
                log.logTime,
                title,
                detailLines.joinToString("\n"),
            )
        }

        private fun formatNotificationEntry(
            log: GattOperationWithDataLog,
            characteristic: BluetoothGattCharacteristic,
        ): ActivityLogEntry {
            if (EslLogValueDecoder.isEslCharacteristic(characteristic.uuid)) {
                return entry(
                    log.logTime,
                    EslLogValueDecoder.formatNotifyResponseTitle(context),
                    EslLogValueDecoder.formatDetailBlock(
                        context = context,
                        uuid = characteristic.uuid,
                        value = log.dataValue,
                        sourceLine = sourcePeripheral(),
                        includeNotifyFields = EslLogValueDecoder.isEslControlPoint(characteristic.uuid),
                    ),
                )
            }
            if (ThroughputLogValueDecoder.isThroughputResultCharacteristic(characteristic.uuid)) {
                return entry(
                    log.logTime,
                    context.getString(R.string.activity_log_throughput_result_received),
                    lines(
                        sourcePeripheral(),
                        context.getString(
                            R.string.activity_log_throughput_characteristic_label,
                            ThroughputLogValueDecoder.throughputResultCharacteristicLabel(context),
                        ),
                        context.getString(
                            R.string.activity_log_value_label,
                            ThroughputLogValueDecoder.formatResultHexValue(log.dataValue),
                        ),
                    ),
                )
            }
            if (MotionLogValueDecoder.isMotionDataCharacteristic(characteristic.uuid)) {
                return entry(
                    log.logTime,
                    context.getString(
                        R.string.activity_log_read_response,
                        formatPayloadHexSuffix(log.dataValue),
                    ),
                    gattDetailBlock(
                        log.bluetoothGatt,
                        characteristic,
                        log.dataValue,
                        sourcePeripheral(),
                        isReadResponse = true,
                    ),
                )
            }
            return entry(
                log.logTime,
                if (isIndicationActive(characteristic)) {
                    context.getString(
                        R.string.activity_log_indicate_response,
                        formatPayloadHexSuffix(log.dataValue),
                    )
                } else {
                    context.getString(
                        R.string.activity_log_notify_response,
                        formatPayloadHexSuffix(log.dataValue),
                    )
                },
                gattDetailBlock(
                    log.bluetoothGatt,
                    characteristic,
                    log.dataValue,
                    sourcePeripheral(),
                    isReadResponse = false,
                ),
            )
        }

        private fun formatReadResponseEntry(
            log: GattOperationWithDataLog,
            characteristic: BluetoothGattCharacteristic,
        ): ActivityLogEntry =
            entry(
                log.logTime,
                context.getString(
                    R.string.activity_log_read_response,
                    formatPayloadHexSuffix(log.dataValue),
                ),
                gattDetailBlock(
                    log.bluetoothGatt,
                    characteristic,
                    log.dataValue,
                    sourcePeripheral(),
                    isReadResponse = true,
                ),
            )

        private fun formatWriteConfirmedEntry(
            log: GattOperationWithDataLog,
            characteristic: BluetoothGattCharacteristic,
        ): ActivityLogEntry {
            if (EslLogValueDecoder.isEslCharacteristic(characteristic.uuid)) {
                return entry(
                    log.logTime,
                    EslLogValueDecoder.formatWriteConfirmedTitle(
                        context,
                        characteristic.uuid,
                        log.dataValue,
                    ),
                    EslLogValueDecoder.formatDetailBlock(
                        context = context,
                        uuid = characteristic.uuid,
                        value = log.dataValue,
                        sourceLine = sourcePeripheral(),
                    ),
                )
            }
            val title =
                if (isWifiCommissioningWrite(characteristic.uuid) ||
                    BlinkyThunderboardLogValueDecoder.isThunderboardIoWriteCharacteristic(characteristic.uuid)
                ) {
                    context.getString(R.string.activity_log_write_response)
                } else {
                    context.getString(
                        R.string.activity_log_write_confirmed,
                        formatPayloadHexSuffix(log.dataValue),
                    )
                }
            return entry(
                log.logTime,
                title,
                gattDetailBlock(
                    log.bluetoothGatt,
                    characteristic,
                    log.dataValue,
                    sourcePeripheral(),
                    hexOnlyPayload = true,
                ),
            )
        }

        private fun formatNotificationsEnabledEntry(log: GattOperationWithDataLog): ActivityLogEntry {
            val cccdState = resolveCccdState(log.dataValue)
            return entry(
                log.logTime,
                context.getString(cccdState.titleRes),
                lines(
                    sourcePeripheral(),
                    context.getString(cccdState.descriptionRes),
                ),
            )
        }

        private data class CccdState(
            val titleRes: Int,
            val descriptionRes: Int,
        )

        private fun resolveCccdState(value: ByteArray?): CccdState =
            when {
                isCccdIndicationValue(value) -> {
                    CccdState(
                        R.string.activity_log_indications_enabled,
                        R.string.activity_log_indications_enabled_description,
                    )
                }

                isCccdNotificationValue(value) -> {
                    CccdState(
                        R.string.activity_log_notifications_enabled,
                        R.string.activity_log_notifications_enabled_description,
                    )
                }

                else -> {
                    CccdState(
                        R.string.activity_log_notifications_disabled,
                        R.string.activity_log_notifications_disabled_description,
                    )
                }
            }

        private fun isCccdNotificationValue(value: ByteArray?): Boolean = value != null && value.isNotEmpty() && value[0] == 0x01.toByte()

        private fun isCccdIndicationValue(value: ByteArray?): Boolean = value != null && value.isNotEmpty() && value[0] == 0x02.toByte()

        private fun isIndicationActive(characteristic: BluetoothGattCharacteristic): Boolean {
            val descriptor = characteristic.getDescriptor(CCCD_UUID) ?: return false
            return isCccdIndicationValue(descriptor.value)
        }

        private fun resolveDescriptor(
            gatt: BluetoothGatt,
            descriptorUuid: UUID,
        ): BluetoothGattDescriptor? {
            gatt.services.forEach { service ->
                service.characteristics.forEach { characteristic ->
                    characteristic.descriptors.forEach { descriptor ->
                        if (descriptor.uuid == descriptorUuid) return descriptor
                    }
                }
            }
            return null
        }

        private fun descriptorDetailBlock(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            descriptor: BluetoothGattDescriptor,
            value: ByteArray?,
            source: String,
            isReadResponse: Boolean = false,
        ): String {
            val detailParts =
                mutableListOf(
                    source,
                    context.getString(
                        R.string.activity_log_service_label,
                        formatServiceLabel(characteristic.service.uuid),
                    ),
                    context.getString(
                        R.string.activity_log_uuid_label,
                        formatCharacteristicUuidLabel(characteristic.uuid),
                    ),
                    context.getString(
                        R.string.activity_log_uuid_label,
                        formatUuid(descriptor.uuid),
                    ),
                )
            if (isReadResponse) {
                formatPayloadDataLine(characteristic.uuid, value)?.let { detailParts.add(it) }
                    ?: formatHexDataLine(value)?.let { detailParts.add(it) }
            } else {
                formatHexDataLine(value)?.let { detailParts.add(it) }
            }
            return detailParts.joinToString("\n")
        }

        private fun gattDetailBlock(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray?,
            source: String,
            isReadResponse: Boolean = false,
            hexOnlyPayload: Boolean = false,
        ): String {
            val detailParts =
                mutableListOf(
                    source,
                    context.getString(
                        R.string.activity_log_service_label,
                        formatServiceLabel(characteristic.service.uuid),
                    ),
                    context.getString(
                        R.string.activity_log_properties_label,
                        formatProperties(characteristic.properties),
                    ),
                    context.getString(
                        R.string.activity_log_uuid_label,
                        formatCharacteristicUuidLabel(characteristic.uuid),
                    ),
                )
            wifiCharacteristicRoleLine(characteristic.uuid, value)?.let { detailParts.add(it) }
            if (isReadResponse) {
                if (EnvironmentLogValueDecoder.isEnvironmentCharacteristic(characteristic.uuid)) {
                    formatDataLine(value)?.let { detailParts.add(it) }
                    environmentValueLine(characteristic.uuid, value)?.let { detailParts.add(it) }
                } else if (isSmartLockReadResponse(characteristic.uuid, value)) {
                    detailParts.addAll(
                        SmartLockLogValueDecoder.formatReadResponseLines(context, value),
                    )
                } else if (isWifiCommissioningRead(characteristic.uuid)) {
                    formatHexDataLine(value)?.let { detailParts.add(it) }
                    detailParts.addAll(
                        WifiCommissioningLogValueDecoder.formatReadResponseLines(
                            context,
                            value,
                            gatt.device.address,
                        ),
                    )
                } else if (isThunderboardRgbLeds(characteristic.uuid)) {
                    formatHexDataLine(value)?.let { detailParts.add(it) }
                    detailParts.addAll(BlinkyThunderboardLogValueDecoder.formatRgbLedWriteLines(context, value))
                } else {
                    readResponseValueLabel(characteristic.uuid, value, characteristic.service.uuid)?.let { detailParts.add(it) }
                        ?: formatPayloadDataLine(characteristic.uuid, value)?.let { detailParts.add(it) }
                }
            } else if (isWifiCommissioningWrite(characteristic.uuid)) {
                formatHexDataLine(value)?.let { detailParts.add(it) }
                if (SmartLockLogValueDecoder.isSmartLockWriteCommand(value)) {
                    detailParts.addAll(
                        SmartLockLogValueDecoder.formatWriteDetailLines(context, value),
                    )
                } else {
                    detailParts.addAll(
                        WifiCommissioningLogValueDecoder.formatWriteDetailLines(
                            context,
                            value,
                            gatt.device.address,
                        ),
                    )
                }
            } else if (isWifiCommissioningNotify(characteristic.uuid)) {
                formatHexDataLine(value)?.let { detailParts.add(it) }
                val notifyValue =
                    SmartLockLogValueDecoder.formatNotificationValue(context, value)
                        ?: WifiCommissioningLogValueDecoder.formatNotificationValue(context, value)
                notifyValue?.let { detailParts.add(context.getString(R.string.activity_log_value_label, it)) }
            } else if (isThunderboardRgbLeds(characteristic.uuid)) {
                formatHexDataLine(value)?.let { detailParts.add(it) }
                detailParts.addAll(BlinkyThunderboardLogValueDecoder.formatRgbLedWriteLines(context, value))
            } else if (isThunderboardDigital(characteristic.uuid) && source == sourcePeripheral()) {
                formatHexDataLine(value)?.let { detailParts.add(it) }
                detailParts.addAll(BlinkyThunderboardLogValueDecoder.formatDigitalNotifyLines(context, value))
            } else {
                notificationValueLabel(characteristic.uuid, value, characteristic.service.uuid)?.let { detailParts.add(it) }
                    ?: if (hexOnlyPayload) {
                        formatHexDataLine(value)?.let { detailParts.add(it) }
                    } else {
                        formatPayloadDataLine(characteristic.uuid, value)?.let { detailParts.add(it) }
                    }
            }
            return detailParts.joinToString("\n")
        }

        private fun readResponseValueLabel(
            characteristicUuid: UUID,
            value: ByteArray?,
            serviceUuid: UUID? = null,
        ): String? {
            throughputValueLine(characteristicUuid, value)?.let { return it }
            environmentValueLine(characteristicUuid, value)?.let { return it }
            connectedLightingValueLine(characteristicUuid, value, serviceUuid)?.let { return it }
            temperatureValueLine(characteristicUuid, value)?.let { return it }
            if (!isTemperatureTypeUuid(characteristicUuid)) return null
            val byteValue = firstByteAsInt(value) ?: return null
            val htmType = TemperatureReading.HtmType.values().getOrNull(byteValue) ?: return null
            val typeName = context.getString(htmType.nameResId)
            return context.getString(R.string.activity_log_value_label, "Optional(\"$typeName\")")
        }

        private fun notificationValueLabel(
            characteristicUuid: UUID?,
            value: ByteArray?,
            serviceUuid: UUID? = null,
        ): String? {
            if (characteristicUuid != null) {
                throughputValueLine(characteristicUuid, value)?.let { return it }
                rangeTestValueLine(characteristicUuid, value)?.let { return it }
                connectedLightingValueLine(characteristicUuid, value, serviceUuid)?.let { return it }
                if (GattCharacteristic.fromUuid(characteristicUuid) == GattCharacteristic.WifiCommissioningNotify) {
                    val notifyValue =
                        SmartLockLogValueDecoder.formatNotificationValue(context, value)
                            ?: WifiCommissioningLogValueDecoder.formatNotificationValue(context, value)
                    notifyValue?.let {
                        return context.getString(R.string.activity_log_value_label, it)
                    }
                }
            }
            temperatureValueLine(characteristicUuid, value)?.let { return it }
            if (characteristicUuid == null ||
                GattCharacteristic.fromUuid(characteristicUuid) != GattCharacteristic.ReportButton
            ) {
                return null
            }
            val byteValue = firstByteAsInt(value) ?: return null
            val label =
                when (byteValue) {
                    1 -> context.getString(R.string.activity_log_value_pressed)
                    0 -> context.getString(R.string.activity_log_value_released)
                    else -> return null
                }
            return context.getString(R.string.activity_log_value_label, label)
        }

        private fun wifiCharacteristicRoleLine(
            uuid: UUID,
            value: ByteArray? = null,
        ): String? {
            if (value != null && SmartLockLogValueDecoder.isSmartLockPayload(value)) {
                return SmartLockLogValueDecoder.characteristicRoleLabel(context, uuid)
            }
            return WifiCommissioningLogValueDecoder.characteristicRoleLabel(context, uuid)
        }

        private fun wifiReadRequestDetailBlock(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ): String {
            val detailParts =
                mutableListOf(
                    sourceCentralApp(),
                    context.getString(
                        R.string.activity_log_service_label,
                        formatServiceLabel(characteristic.service.uuid),
                    ),
                    context.getString(
                        R.string.activity_log_properties_label,
                        formatProperties(characteristic.properties),
                    ),
                    context.getString(
                        R.string.activity_log_uuid_label,
                        formatCharacteristicUuidLabel(characteristic.uuid),
                    ),
                )
            wifiCharacteristicRoleLine(characteristic.uuid)?.let { detailParts.add(it) }
            WifiCommissioningLogValueDecoder.consumeReadContext(gatt.device.address)?.let { readContext ->
                detailParts.add(WifiCommissioningLogValueDecoder.readContextLabel(context, readContext))
            }
            return detailParts.joinToString("\n")
        }

        private fun formatCharacteristicUuidLabel(uuid: UUID): String =
            if (WifiCommissioningLogValueDecoder.isWifiCommissioningCharacteristic(uuid)) {
                WifiCommissioningLogValueDecoder.characteristicShortUuid(uuid)
            } else {
                formatShortCharacteristicUuid(uuid) ?: formatUuid(uuid)
            }

        private fun isThunderboardDigital(uuid: UUID): Boolean = GattCharacteristic.fromUuid(uuid) == GattCharacteristic.Digital

        private fun isThunderboardRgbLeds(uuid: UUID): Boolean = GattCharacteristic.fromUuid(uuid) == GattCharacteristic.RgbLeds

        private fun formatPayloadDataLine(
            characteristicUuid: UUID,
            value: ByteArray?,
        ): String? =
            if (BlinkyThunderboardLogValueDecoder.isThunderboardIoDataCharacteristic(characteristicUuid) ||
                EslLogValueDecoder.isEslCharacteristic(characteristicUuid)
            ) {
                formatHexDataLine(value)
            } else {
                formatDataLine(value)
            }

        private fun isWifiCommissioningRead(uuid: UUID): Boolean =
            GattCharacteristic.fromUuid(uuid) == GattCharacteristic.WifiCommissioningRead

        private fun isWifiCommissioningWrite(uuid: UUID): Boolean =
            GattCharacteristic.fromUuid(uuid) == GattCharacteristic.WifiCommissioningWrite

        private fun isWifiCommissioningNotify(uuid: UUID): Boolean =
            GattCharacteristic.fromUuid(uuid) == GattCharacteristic.WifiCommissioningNotify

        private fun isSmartLockReadResponse(
            uuid: UUID,
            value: ByteArray?,
        ): Boolean {
            if (!SmartLockLogValueDecoder.isSmartLockPayload(value)) return false
            return when (GattCharacteristic.fromUuid(uuid)) {
                GattCharacteristic.WifiCommissioningRead,
                GattCharacteristic.WifiCommissioningNotify,
                -> true

                else -> false
            }
        }

        private fun environmentValueLine(
            characteristicUuid: UUID,
            value: ByteArray?,
        ): String? {
            if (!EnvironmentLogValueDecoder.isEnvironmentCharacteristic(characteristicUuid)) return null
            val gattCharacteristic = GattCharacteristic.fromUuid(characteristicUuid)
            val boardLine =
                if (gattCharacteristic == GattCharacteristic.SoundLevel ||
                    gattCharacteristic == GattCharacteristic.Humidity ||
                    gattCharacteristic == GattCharacteristic.EnvironmentTemperature
                ) {
                    EnvironmentLogValueDecoder.formatBoardValueLine(context, characteristicUuid, value)
                } else {
                    null
                }
            if (boardLine != null) return boardLine
            val label = EnvironmentLogValueDecoder.formatValue(context, characteristicUuid, value) ?: return null
            return context.getString(R.string.activity_log_value_label, label)
        }

        private fun throughputValueLine(
            characteristicUuid: UUID,
            value: ByteArray?,
        ): String? {
            if (!ThroughputLogValueDecoder.isThroughputCharacteristic(characteristicUuid)) return null
            val label = ThroughputLogValueDecoder.valueText(context, characteristicUuid, value) ?: return null
            return context.getString(R.string.activity_log_value_label, label)
        }

        private fun rangeTestValueLine(
            characteristicUuid: UUID,
            value: ByteArray?,
        ): String? {
            val characteristic = GattCharacteristic.fromUuid(characteristicUuid) ?: return null
            val label =
                when (characteristic) {
                    GattCharacteristic.RangeTestRadioMode -> {
                        RangeTestLogValueDecoder.formatModeValue(context, value)
                    }

                    GattCharacteristic.RangeTestIsRunning -> {
                        RangeTestLogValueDecoder.formatRunningValue(context, value)
                    }

                    GattCharacteristic.RangeTestTxPower,
                    GattCharacteristic.RangeTestPayload,
                    GattCharacteristic.RangeTestMaSize,
                    GattCharacteristic.RangeTestChannel,
                    GattCharacteristic.RangeTestPacketsRequired,
                    GattCharacteristic.RangeTestSourceId,
                    GattCharacteristic.RangeTestDestinationId,
                    GattCharacteristic.RangeTestLog,
                    GattCharacteristic.RangePhyConfig,
                    -> {
                        val name = RangeTestLogValueDecoder.characteristicLabel(context, characteristic)
                        "$name: ${RangeTestLogValueDecoder.formatHex(value)}"
                    }

                    else -> {
                        return null
                    }
                }
            return context.getString(R.string.activity_log_value_label, label)
        }

        private fun connectedLightingValueLine(
            characteristicUuid: UUID,
            value: ByteArray?,
            serviceUuid: UUID?,
        ): String? {
            if (!ConnectedLightingLogValueDecoder.isConnectedLightingCharacteristic(characteristicUuid)) {
                return null
            }
            val gattService = serviceUuid?.let { GattService.fromUuid(it) }
            val label =
                when (GattCharacteristic.fromUuid(characteristicUuid)) {
                    GattCharacteristic.Light -> {
                        ConnectedLightingLogValueDecoder.lightValueText(context, gattService, value)
                    }

                    GattCharacteristic.TriggerSource -> {
                        ConnectedLightingLogValueDecoder.triggerSourceValueText(
                            context,
                            gattService,
                            value,
                        )
                    }

                    GattCharacteristic.SourceAddress -> {
                        ConnectedLightingLogValueDecoder.sourceAddressValueText(context, value)
                    }

                    else -> {
                        null
                    }
                } ?: return null
            return context.getString(R.string.activity_log_value_label, label)
        }

        private fun resolveServiceUuid(log: GattOperationWithDataLog): UUID? =
            resolveCharacteristic(log.bluetoothGatt, log.characteristicUuid)?.service?.uuid

        private fun temperatureValueLine(
            characteristicUuid: UUID?,
            value: ByteArray?,
        ): String? {
            if (characteristicUuid == null || !isTemperatureMeasurementUuid(characteristicUuid)) return null
            val formatted = TemperatureMeasurementParser.formatLogValue(value) ?: return null
            return context.getString(R.string.activity_log_value_label, formatted)
        }

        private fun isTemperatureMeasurementUuid(uuid: UUID): Boolean =
            GattCharacteristic.fromUuid(uuid) == GattCharacteristic.Temperature ||
                formatShortCharacteristicUuid(uuid) == "2A1C"

        private fun isTemperatureTypeUuid(uuid: UUID): Boolean =
            GattCharacteristic.fromUuid(uuid) == GattCharacteristic.TemperatureType ||
                formatShortCharacteristicUuid(uuid) == "2A1D"

        private fun formatServiceBullet(service: android.bluetooth.BluetoothGattService): String {
            val gattService = GattService.fromUuid(service.uuid)
            if (gattService != null && ConnectedLightingLogValueDecoder.isConnectedLightingService(gattService)) {
                return "- ${ConnectedLightingLogValueDecoder.protocolLabel(context, gattService)}"
            }
            val name = serviceDisplayName(service.uuid)
            val shortUuid = formatShortServiceUuid(service.uuid)
            return if (shortUuid != null) {
                "- $name ($shortUuid)"
            } else {
                "- $name (${formatUuid(service.uuid)})"
            }
        }

        private fun formatCharacteristicBullet(characteristic: BluetoothGattCharacteristic): String {
            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)
            val shortUuid = formatShortCharacteristicUuid(characteristic.uuid) ?: formatUuid(characteristic.uuid)
            return when (gattCharacteristic) {
                GattCharacteristic.ManufacturerName -> {
                    "- Manufacturer Name ($shortUuid)"
                }

                GattCharacteristic.ModelNumberString -> {
                    "- Model Number ($shortUuid)"
                }

                GattCharacteristic.FirmwareRevision -> {
                    "- Firmware Revision ($shortUuid)"
                }

                GattCharacteristic.SystemId -> {
                    "- System Identifier ($shortUuid)"
                }

                GattCharacteristic.DeviceName -> {
                    "- Device Name ($shortUuid)"
                }

                GattCharacteristic.BatteryLevel -> {
                    "- Battery Level ($shortUuid)"
                }

                GattCharacteristic.LedControl -> {
                    "- LED ($shortUuid)"
                }

                GattCharacteristic.ReportButton -> {
                    "- Button ($shortUuid)"
                }

                GattCharacteristic.Temperature -> {
                    "- Temperature Measurement ($shortUuid)"
                }

                GattCharacteristic.TemperatureType -> {
                    "- Temperature Type ($shortUuid)"
                }

                GattCharacteristic.Acceleration -> {
                    "- Acceleration ($shortUuid)"
                }

                GattCharacteristic.Orientation -> {
                    "- Orientation ($shortUuid)"
                }

                GattCharacteristic.Calibration -> {
                    "- Calibration ($shortUuid)"
                }

                GattCharacteristic.EnvironmentTemperature -> {
                    "- Temperature ($shortUuid)"
                }

                GattCharacteristic.Humidity -> {
                    "- Humidity ($shortUuid)"
                }

                GattCharacteristic.Pressure -> {
                    "- Pressure ($shortUuid)"
                }

                GattCharacteristic.SoundLevel -> {
                    "- Sound Level ($shortUuid)"
                }

                GattCharacteristic.AmbientLightReact,
                GattCharacteristic.AmbientLightSense,
                -> {
                    "- Ambient Light ($shortUuid)"
                }

                GattCharacteristic.UvIndex -> {
                    "- UV Index ($shortUuid)"
                }

                GattCharacteristic.HallFieldStrength -> {
                    "- Magnetic Field ($shortUuid)"
                }

                GattCharacteristic.HallState -> {
                    "- Door State ($shortUuid)"
                }

                GattCharacteristic.CO2Reading -> {
                    "- Carbon Dioxide ($shortUuid)"
                }

                GattCharacteristic.TVOCReading -> {
                    "- VOCs ($shortUuid)"
                }

                GattCharacteristic.Light -> {
                    "- Light ($shortUuid)"
                }

                GattCharacteristic.TriggerSource -> {
                    "- Trigger Source ($shortUuid)"
                }

                GattCharacteristic.SourceAddress -> {
                    "- Source Address ($shortUuid)"
                }

                GattCharacteristic.WifiCommissioningWrite -> {
                    "- ${WifiCommissioningLogValueDecoder.characteristicShortUuid(characteristic.uuid)}"
                }

                GattCharacteristic.WifiCommissioningRead -> {
                    "- ${WifiCommissioningLogValueDecoder.characteristicShortUuid(characteristic.uuid)}"
                }

                GattCharacteristic.WifiCommissioningNotify -> {
                    "- ${WifiCommissioningLogValueDecoder.characteristicShortUuid(characteristic.uuid)}"
                }

                GattCharacteristic.Digital -> {
                    "- Digital ($shortUuid)"
                }

                else -> {
                    when {
                        ChannelSoundingLogValueDecoder.isOobPsmCharacteristic(characteristic.uuid) -> {
                            "- ${ChannelSoundingLogValueDecoder.oobPsmCharacteristicLabel(context)} ($shortUuid)"
                        }

                        shortUuid == "2A27" -> {
                            "- Hardware Revision ($shortUuid)"
                        }

                        else -> {
                            "- $shortUuid"
                        }
                    }
                }
            }
        }

        private fun formatServiceLabel(serviceUuid: UUID): String {
            val gattService = GattService.fromUuid(serviceUuid)
            if (gattService != null && ConnectedLightingLogValueDecoder.isConnectedLightingService(gattService)) {
                return ConnectedLightingLogValueDecoder.protocolLabel(context, gattService)
            }
            val name = serviceDisplayName(serviceUuid)
            val shortUuid = formatShortServiceUuid(serviceUuid)
            return if (shortUuid != null) "$name ($shortUuid)" else name
        }

        private fun serviceDisplayName(serviceUuid: UUID): String {
            if (ChannelSoundingLogValueDecoder.isOobService(serviceUuid)) {
                return ChannelSoundingLogValueDecoder.oobServiceLabel(context)
            }
            val gattService = GattService.fromUuid(serviceUuid)
            if (gattService != null) {
                if (ConnectedLightingLogValueDecoder.isConnectedLightingService(gattService)) {
                    return ConnectedLightingLogValueDecoder.protocolLabel(context, gattService)
                }
                gattService.customNameId?.let { return context.getString(it) }
                return gattService.name
                    .replace(Regex("([a-z])([A-Z])"), "$1 $2")
                    .replace("Service", " Service")
                    .trim()
            }
            return formatUuid(serviceUuid)
        }

        private fun formatShortServiceUuid(uuid: UUID): String? {
            val upper = uuid.toString().uppercase(Locale.US)
            val short = Regex("^0000([0-9A-F]{4})-0000-1000-8000-00805F9B34FB$").matchEntire(upper)
            return short?.groupValues?.get(1)
        }

        private fun formatShortCharacteristicUuid(uuid: UUID): String? {
            val upper = uuid.toString().uppercase(Locale.US)
            val short = Regex("^0000([0-9A-F]{4})-0000-1000-8000-00805F9B34FB$").matchEntire(upper)
            return short?.groupValues?.get(1)
        }

        private fun formatUuid(uuid: UUID): String = uuid.toString().uppercase(Locale.US)

        private fun formatPayloadHexSuffix(value: ByteArray?): String {
            if (value == null || value.isEmpty()) return "0x??"
            return "0x" + Converters.bytesToHex(value).lowercase(Locale.US)
        }

        private fun formatHexSuffix(value: ByteArray?): String {
            val byteValue = firstByteAsInt(value) ?: return "0x??"
            return String.format(Locale.US, "0x%02X", byteValue)
        }

        private fun formatProperties(properties: Int): String {
            val labels = mutableListOf<String>()
            if (properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) labels.add("Read")
            if (properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) labels.add("Write")
            if (properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
                labels.add("Write Without Response")
            }
            if (properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) labels.add("Notify")
            if (properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) labels.add("Indicate")
            return labels.joinToString(", ").ifBlank { "None" }
        }

        private fun resolveCharacteristic(
            gatt: BluetoothGatt,
            uuid: UUID,
        ): BluetoothGattCharacteristic? {
            gatt.services.forEach { service ->
                service.getCharacteristic(uuid)?.let { return it }
            }
            return null
        }

        private fun formatHexDataLine(value: ByteArray?): String? {
            if (value == null || value.isEmpty()) {
                return null
            }
            return "data: 0x${Converters.bytesToHex(value).uppercase(Locale.US)} (hex)"
        }

        private fun formatDataLine(value: ByteArray?): String? {
            if (value == null || value.isEmpty()) {
                return null
            }
            val hexData = "0x${Converters.bytesToHex(value).uppercase(Locale.US)} (hex)"
            val asciiData = "${Converters.getAsciiValue(value)} (ascii)"
            val decimalData = "${Converters.getDecimalValue(value)} (dec)"
            return "data: $hexData, $asciiData, $decimalData"
        }

        private fun isCccdDescriptorUuid(uuid: UUID): Boolean =
            uuid == CCCD_UUID || uuid.toString().startsWith("00002902", ignoreCase = true)

        private fun firstByteAsInt(value: ByteArray?): Int? = value?.firstOrNull()?.toInt()?.and(0xFF)

        private fun sourceCentralApp(): String = context.getString(R.string.activity_log_source_central)

        private fun sourcePeripheral(): String = context.getString(R.string.activity_log_source_peripheral)

        private fun sourceSystem(): String = context.getString(R.string.activity_log_source_system)

        private fun centralAppTriggeredLines(vararg detailLines: String): String =
            lines(
                sourceCentralApp(),
                context.getString(R.string.activity_log_triggered_by_app),
                *detailLines,
            )

        private fun peripheralTriggeredLines(vararg detailLines: String): String =
            lines(
                sourcePeripheral(),
                context.getString(R.string.activity_log_triggered_by_device),
                *detailLines,
            )

        private fun sourceAwsIot(): String = context.getString(R.string.activity_log_value_source_aws_iot)

        private fun devKitSensorHttpTitle(
            actionResId: Int,
            endpoint: String,
        ): String =
            context.getString(
                R.string.activity_log_dev_kit_sensor_http_action_title,
                context.getString(actionResId),
                devKitSensorTargetLabel(endpoint),
            )

        private fun wifiProvisioningHttpTitle(
            actionResId: Int,
            targetLabel: String,
        ): String =
            context.getString(
                R.string.activity_log_wifi_provisioning_http_action_title,
                context.getString(actionResId),
                targetLabel,
            )

        private fun devKitSensorTargetLabel(endpoint: String): String =
            when (devKitSensorEndpointPath(endpoint)) {
                "/temperature" -> context.getString(R.string.environment_temp)
                "/humidity" -> context.getString(R.string.environment_humidity)
                "/light" -> context.getString(R.string.environment_ambient)
                "/all_sensors" -> context.getString(R.string.activity_log_dev_kit_sensor_target_all_sensors)
                "/accelerometer" -> context.getString(R.string.activity_log_dev_kit_sensor_target_accelerometer)
                "/gyroscope" -> context.getString(R.string.activity_log_dev_kit_sensor_target_gyroscope)
                "/led" -> context.getString(R.string.dev_kit_sensor_917_led)
                "/status_led" -> context.getString(R.string.activity_log_dev_kit_sensor_target_status_led)
                "/microphone" -> context.getString(R.string.dev_kit_sensor_917_microphone)
                else -> devKitSensorEndpointPath(endpoint).removePrefix("/")
            }

        private fun devKitSensorEndpointPath(endpoint: String): String {
            val rawPath =
                when {
                    "//" in endpoint -> endpoint.substringAfter("://").substringAfter("/", "")
                    endpoint.startsWith("/") -> endpoint.removePrefix("/")
                    else -> endpoint
                }
            return "/${rawPath.substringBefore("?").trimStart('/')}".lowercase()
        }

        private fun entry(
            time: String,
            title: String,
            details: String,
            pinToTop: Boolean = false,
        ): ActivityLogEntry = ActivityLogEntry(time = time, title = title, details = details, pinToTop = pinToTop)

        private fun entry(
            time: String,
            title: String,
            detailLines: List<String>,
            pinToTop: Boolean = false,
        ): ActivityLogEntry = entry(time, title, detailLines.joinToString("\n"), pinToTop)

        private fun lines(vararg parts: String): String = parts.joinToString("\n")

        companion object {
            private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
            private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

            fun formatTime(epochMs: Long): String = TIME_FORMAT.format(Date(epochMs))
        }
    }
