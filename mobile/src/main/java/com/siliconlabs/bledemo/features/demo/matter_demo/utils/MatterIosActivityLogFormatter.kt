package com.siliconlabs.bledemo.features.demo.matter_demo.utils

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterMultipleSensorFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterQrPayloadContext
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MatterIosActivityLogFormatter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun createCommissioningScreenOpenedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_screen_opened,
            )

        fun createCommissioningStep1Entry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_1,
                context.getString(R.string.activity_log_matter_step_summary_step_1),
                context.getString(R.string.activity_log_matter_step_1_action),
                context.getString(R.string.activity_log_matter_step_1_requirement),
            )

        fun createQrScannerStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_qr_scanner_started,
                context.getString(R.string.activity_log_matter_label_input_method_camera),
                context.getString(R.string.activity_log_matter_label_metadata_type_qr),
            )

        fun createQrCodeDetectedEntry(
            rawPayload: String,
            payloadLength: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_qr_code_detected,
                context.getString(R.string.activity_log_matter_label_raw_payload, rawPayload),
                context.getString(R.string.activity_log_matter_label_payload_length, payloadLength),
            )

        fun createQrScannerStoppedEntry(reason: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_qr_scanner_stopped,
                context.getString(R.string.activity_log_matter_label_reason, reason),
            )

        fun createQrPayloadParseStartedEntry(inputMethod: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_qr_payload_parse_started,
                context.getString(R.string.activity_log_matter_label_input_method, inputMethod),
            )

        fun createCommissioningStep2Entry(qrContext: MatterQrPayloadContext): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_2,
                context.getString(R.string.activity_log_matter_step_summary_step_2),
                context.getString(R.string.activity_log_matter_label_input_method, qrContext.inputMethod),
                context.getString(R.string.activity_log_matter_label_commissioning_mode_standard),
                context.getString(R.string.activity_log_matter_label_raw_payload, qrContext.rawPayload),
                context.getString(R.string.activity_log_matter_label_vendor_id, qrContext.vendorId),
                context.getString(R.string.activity_log_matter_label_product_id, qrContext.productId),
                context.getString(R.string.activity_log_matter_label_discriminator, qrContext.discriminator),
                context.getString(R.string.activity_log_matter_label_discovery_ble),
            )

        fun createCameraQrPayloadParsedEntry(qrContext: MatterQrPayloadContext): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_camera_qr_payload_parsed,
                context.getString(R.string.activity_log_matter_label_input_method, qrContext.inputMethod),
                context.getString(R.string.activity_log_matter_label_raw_payload, qrContext.rawPayload),
                context.getString(R.string.activity_log_matter_label_version, qrContext.version),
                context.getString(R.string.activity_log_matter_label_vendor_id, qrContext.vendorId),
                context.getString(R.string.activity_log_matter_label_product_id, qrContext.productId),
                context.getString(R.string.activity_log_matter_label_discriminator, qrContext.discriminator),
                context.getString(
                    R.string.activity_log_matter_label_setup_pin,
                    MatterLogValueFormatter.maskSetupPin(qrContext.setupPinCode),
                ),
                context.getString(R.string.activity_log_matter_label_discovery_capabilities_ble),
                context.getString(
                    R.string.activity_log_matter_label_commissioning_flow,
                    qrContext.commissioningFlow,
                ),
            )

        fun createQrInfoConfirmedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_qr_info_confirmed)

        fun createNetworkModeSelectedEntry(transport: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_network_mode_selected,
                context.getString(R.string.activity_log_matter_label_transport, transport),
            )

        fun createWifiCredentialsSubmittedEntry(ssid: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_wifi_credentials_submitted,
                context.getString(R.string.activity_log_matter_label_transport, context.getString(R.string.matter_wifi)),
                context.getString(R.string.activity_log_matter_label_ssid, ssid),
                context.getString(R.string.activity_log_matter_label_password_provided),
            )

        fun createThreadDatasetSubmittedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_thread_dataset_submitted,
                context.getString(
                    R.string.activity_log_matter_label_transport,
                    context.getString(R.string.matter_thread),
                ),
            )

        fun createBlePairingStartedEntry(deviceId: Long): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_ble_pairing_started,
                context.getString(R.string.activity_log_matter_label_device_id, deviceId),
                context.getString(R.string.activity_log_matter_label_connection_ble),
            )

        fun createCommissioningStep3Entry(deviceId: Long): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_3,
                context.getString(R.string.activity_log_matter_step_summary_step_3),
                context.getString(R.string.activity_log_matter_label_device_id, deviceId),
                context.getString(R.string.activity_log_matter_step_3_action),
            )

        fun createCommissioningStep4Entry(deviceId: Long): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_4,
                context.getString(R.string.activity_log_matter_step_summary_step_4),
                context.getString(R.string.activity_log_matter_label_session_transport_ble),
                context.getString(R.string.activity_log_matter_label_device_id, deviceId),
                context.getString(R.string.activity_log_matter_step_4_note),
            )

        fun createCommissioningSessionEstablishedEntry(): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_commissioning_session_established,
                context.getString(R.string.activity_log_matter_label_session_transport_ble),
            )

        fun createNetworkCredentialsSentEntry(
            ssid: String?,
            transport: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_network_credentials_sent,
                context.getString(R.string.activity_log_matter_label_transport, transport),
                ssid?.let { context.getString(R.string.activity_log_matter_label_ssid, it) },
            )

        fun createProductIdentityReadEntry(
            vendorId: Int,
            productId: Int,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_product_identity_read,
                context.getString(R.string.activity_log_matter_label_vendor_id, vendorId),
                context.getString(R.string.activity_log_matter_label_product_id, productId),
            )

        fun createCommissioningStep5Entry(
            vendorId: Int,
            productId: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_5,
                context.getString(R.string.activity_log_matter_step_summary_step_5),
                context.getString(R.string.activity_log_matter_label_vendor_id, vendorId),
                context.getString(R.string.activity_log_matter_label_product_id, productId),
                context.getString(R.string.activity_log_matter_step_5_action),
            )

        fun createCommissioningStep6Entry(deviceId: Long): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_6,
                context.getString(R.string.activity_log_matter_step_summary_step_6),
                context.getString(R.string.activity_log_matter_label_device_id, deviceId),
                context.getString(R.string.activity_log_matter_step_6_action),
            )

        fun createCommissioningStep7Entry(
            ssid: String?,
            transport: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_7,
                context.getString(R.string.activity_log_matter_step_summary_step_7),
                context.getString(R.string.activity_log_matter_label_transport, transport),
                ssid?.let { context.getString(R.string.activity_log_matter_label_ssid, it) },
                context.getString(R.string.activity_log_matter_step_7_action),
            )

        fun createCommissioningStep8Entry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_8,
                context.getString(R.string.activity_log_matter_step_summary_step_8),
                context.getString(R.string.activity_log_matter_step_8_status),
                context.getString(R.string.activity_log_matter_step_8_action),
            )

        fun createCommissioningStatusUpdateEntry(
            status: String,
            phase: String,
            transport: String,
            deviceId: Long,
            vendorId: Int,
            productId: Int,
            discriminator: Int,
            ssid: String?,
            networkCredentialsSent: Boolean,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_status_update,
                context.getString(R.string.activity_log_matter_label_status, status),
                context.getString(R.string.activity_log_matter_label_phase, phase),
                context.getString(R.string.activity_log_matter_label_transport, transport),
                context.getString(R.string.activity_log_matter_label_device_id, deviceId),
                context.getString(R.string.activity_log_matter_label_vendor_id, vendorId),
                context.getString(R.string.activity_log_matter_label_product_id, productId),
                context.getString(R.string.activity_log_matter_label_discriminator, discriminator),
                ssid?.let { context.getString(R.string.activity_log_matter_label_wifi_ssid, it) },
                context.getString(
                    R.string.activity_log_matter_label_network_credentials_sent,
                    if (networkCredentialsSent) {
                        context.getString(R.string.activity_log_value_yes)
                    } else {
                        context.getString(R.string.activity_log_value_no)
                    },
                ),
            )

        fun createCommissioningStep9Entry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_9,
                context.getString(R.string.activity_log_matter_step_summary_step_9),
                context.getString(R.string.activity_log_matter_step_9_action),
            )

        fun createCommissioningStep10Entry(
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_commissioning_step_10,
                context.getString(R.string.activity_log_matter_step_summary_step_10),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_step_10_action),
            )

        fun createCommissioningCompleteEntry(nodeId: Long): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_commissioning_complete,
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
            )

        fun createDescriptorReadStartedEntry(nodeId: Long): ActivityLogEntry =
            centralSourceOnlyEntry(
                R.string.activity_log_matter_descriptor_read_started,
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
            )

        fun createDeviceTypeDiscoveredEntry(
            deviceType: Int,
            deviceTypeLabel: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_device_type_discovered,
                context.getString(R.string.activity_log_matter_label_device_type, deviceType),
                context.getString(R.string.activity_log_matter_label_name, deviceTypeLabel),
            )

        fun createDeviceSavedEntry(
            title: String,
            nodeId: Long,
            deviceType: Int,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_device_saved,
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_title, title),
                context.getString(R.string.activity_log_matter_label_device_type, deviceType),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createLightControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_light_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createSwitchControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_switch_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createMatterDeviceConnectedEntry(): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_device_connected,
                context.getString(R.string.activity_log_matter_descriptor_read_succeeded),
            )

        fun createOnOffStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_onoff_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.onOffClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, ON_OFF_ENDPOINT),
            )

        fun createOnOffSubscriptionStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_onoff_subscription_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.onOffClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, ON_OFF_ENDPOINT),
            )

        fun createOnOffCommandSentEntry(command: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_onoff_command_sent,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.onOffClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, ON_OFF_ENDPOINT),
            )

        fun createOnOffCommandResponseEntry(
            command: String,
            result: String,
            state: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_onoff_command_response,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(R.string.activity_log_matter_label_result, result),
                context.getString(R.string.activity_log_matter_label_state, state),
            )

        fun createLightControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_light_control_closed)

        fun createPlugControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_plug_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createPlugControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_plug_control_closed)

        fun createDishwasherControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_dishwasher_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createDishwasherControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_dishwasher_control_closed)

        fun createDishwasherOperationalStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_dishwasher_operational_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.dishwasherClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, DISHWASHER_ENDPOINT),
            )

        fun createDishwasherOperationalStateObservationStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_dishwasher_operational_state_observation_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.dishwasherClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, DISHWASHER_ENDPOINT),
            )

        fun createDishwasherCommandSentEntry(command: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_dishwasher_command_sent,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.dishwasherClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, DISHWASHER_ENDPOINT),
            )

        fun createDishwasherCommandResponseEntry(
            command: String,
            result: String,
            state: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_dishwasher_command_response,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(R.string.activity_log_matter_label_result, result),
                context.getString(R.string.activity_log_matter_label_state, state),
            )

        fun createSwitchControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_switch_control_closed)

        fun createDoorControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_door_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createLockStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_lock_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.doorLockClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, DOOR_LOCK_ENDPOINT),
            )

        fun createLockSubscriptionStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_lock_subscription_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.doorLockClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, DOOR_LOCK_ENDPOINT),
            )

        fun createLockCommandSentEntry(command: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_lock_command_sent,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.doorLockClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, DOOR_LOCK_ENDPOINT),
            )

        fun createLockCommandResponseEntry(
            command: String,
            result: String,
            state: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_lock_command_response,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(R.string.activity_log_matter_label_result, result),
                context.getString(R.string.activity_log_matter_label_state, state),
            )

        fun createDoorControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_door_control_closed)

        fun createAirQualityControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_air_quality_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createAirQualityStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_air_quality_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.airQualityClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, AIR_QUALITY_ENDPOINT),
            )

        fun createAirQualitySubscriptionStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_air_quality_subscription_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.airQualityClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, AIR_QUALITY_ENDPOINT),
            )

        fun createAirQualityReadCommandSentEntry(command: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_air_quality_read_command_sent,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.airQualityClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, AIR_QUALITY_ENDPOINT),
            )

        fun createAirQualityReadCommandResponseEntry(
            command: String,
            result: String,
            state: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_air_quality_read_command_response,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(R.string.activity_log_matter_label_result, result),
                context.getString(R.string.activity_log_matter_label_state, state),
            )

        fun createAirQualityControlClosedEntry(): ActivityLogEntry =
            centralAppEntry(R.string.activity_log_matter_air_quality_control_closed)

        fun createContactSensorControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_contact_sensor_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createContactSensorStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_contact_sensor_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.contactSensorClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, CONTACT_SENSOR_ENDPOINT),
            )

        fun createContactSensorSubscriptionStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_contact_sensor_subscription_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.contactSensorClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, CONTACT_SENSOR_ENDPOINT),
            )

        fun createContactSensorControlClosedEntry(): ActivityLogEntry =
            centralAppEntry(R.string.activity_log_matter_contact_sensor_control_closed)

        fun createOccupancySensorControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_occupancy_sensor_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createOccupancySensorStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_occupancy_sensor_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.occupancySensorClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, OCCUPANCY_SENSOR_ENDPOINT),
            )

        fun createOccupancySensorSubscriptionStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_occupancy_sensor_subscription_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.occupancySensorClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, OCCUPANCY_SENSOR_ENDPOINT),
            )

        fun createOccupancySensorControlClosedEntry(): ActivityLogEntry =
            centralAppEntry(R.string.activity_log_matter_occupancy_sensor_control_closed)

        fun createMultipleSensorControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_multiple_sensor_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createMultipleSensorTemperatureReceivedEntry(
            value: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_multiple_sensor_temperature_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, value),
                context.getString(R.string.activity_log_matter_multiple_sensor_temperature_cluster_name),
                context.getString(
                    R.string.activity_log_matter_label_endpoint,
                    MatterMultipleSensorFragment.TEMPERATURE_ENDPOINT,
                ),
            )

        fun createMultipleSensorHumidityReceivedEntry(
            value: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_multiple_sensor_humidity_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, value),
                context.getString(R.string.activity_log_matter_multiple_sensor_humidity_cluster_name),
                context.getString(
                    R.string.activity_log_matter_label_endpoint,
                    MatterMultipleSensorFragment.HUMIDITY_ENDPOINT,
                ),
            )

        fun createMultipleSensorControlClosedEntry(): ActivityLogEntry =
            centralAppEntry(R.string.activity_log_matter_multiple_sensor_control_closed)

        fun createThermostatControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_thermostat_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createThermostatReadCommandSentEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_thermostat_read_command_sent,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.thermostatClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, THERMOSTAT_ENDPOINT),
            )

        fun createThermostatTemperatureReceivedEntry(
            temperature: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_thermostat_temperature_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_temperature, temperature),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.thermostatClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, THERMOSTAT_ENDPOINT),
            )

        fun createThermostatControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_thermostat_control_closed)

        fun createWindowCoverControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_window_cover_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createWindowCoverCommandSentEntry(
            command: String,
            positionLabel: String?,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_window_cover_command_sent,
                context.getString(R.string.activity_log_matter_label_command, command),
                positionLabel?.let { context.getString(R.string.activity_log_matter_label_position, it) },
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.windowCoverClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, WINDOW_COVER_ENDPOINT),
            )

        fun createWindowCoverCommandResponseEntry(
            command: String,
            result: String,
            positionLabel: String?,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_window_cover_command_response,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(R.string.activity_log_matter_label_result, result),
                positionLabel?.let { context.getString(R.string.activity_log_matter_label_position, it) },
            )

        fun createWindowCoverControlClosedEntry(): ActivityLogEntry =
            centralAppEntry(R.string.activity_log_matter_window_cover_control_closed)

        fun createTemperatureSensorControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_temp_sensor_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createTemperatureSensorTemperatureReceivedEntry(
            temperature: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_temp_sensor_temperature_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_temperature, temperature),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.temperatureSensorClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, TEMP_SENSOR_ENDPOINT),
            )

        fun createTemperatureSensorSubscriptionStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_temp_sensor_subscription_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.temperatureSensorClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, TEMP_SENSOR_ENDPOINT),
            )

        fun createTemperatureSensorControlClosedEntry(): ActivityLogEntry =
            centralAppEntry(R.string.activity_log_matter_temp_sensor_control_closed)

        fun createOvenModeCommandSentEntry(
            modeId: Int,
            modeLabel: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_mode_command_sent,
                context.getString(R.string.activity_log_matter_label_mode, modeLabel),
                context.getString(R.string.activity_log_matter_label_mode_id, modeId),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.ovenModeClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, ON_OFF_ENDPOINT),
            )

        fun createOvenModeCommandResponseEntry(
            modeId: Int,
            result: String,
            modeLabel: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_oven_mode_command_response,
                context.getString(R.string.activity_log_matter_label_mode, modeLabel),
                context.getString(R.string.activity_log_matter_label_mode_id, modeId),
                context.getString(R.string.activity_log_matter_label_result, result),
            )

        fun createWifiCredentialsDialogOpenedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_wifi_credentials_dialog_opened,
                context.getString(R.string.activity_log_matter_label_transport, context.getString(R.string.matter_wifi)),
            )

        fun createThreadDatasetDialogOpenedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_thread_dataset_dialog_opened,
                context.getString(R.string.activity_log_matter_label_transport, context.getString(R.string.matter_thread)),
            )

        fun createDescriptorReadFailedEntry(errorMessage: String): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_descriptor_read_failed,
                context.getString(R.string.activity_log_matter_error_label, errorMessage),
            )

        fun createEvseControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_evse_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createEvseControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_evse_control_closed)

        fun createEvseChargingStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_evse_charging_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.evseClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, EVSE_ENDPOINT),
            )

        fun createEvseChargingStateObservationStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_evse_charging_state_observation_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.evseClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, EVSE_ENDPOINT),
            )

        fun createEvseStateOfChargeReceivedEntry(
            stateOfCharge: String?,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_evse_state_of_charge_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(
                    R.string.activity_log_matter_label_state_of_charge,
                    stateOfCharge ?: context.getString(R.string.activity_log_matter_value_not_available),
                ),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.evseClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, EVSE_ENDPOINT),
            )

        fun createEvseModeChangeCommandSentEntry(
            modeId: Int,
            modeLabel: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_evse_mode_change_command_sent,
                context.getString(R.string.activity_log_matter_label_mode_id, modeId),
                context.getString(R.string.activity_log_matter_label_mode, modeLabel),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.evseModeClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, EVSE_ENDPOINT),
            )

        fun createEvseModeChangeCommandResponseEntry(
            modeId: Int,
            result: String,
            modeLabel: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_evse_mode_change_command_response,
                context.getString(R.string.activity_log_matter_label_mode_id, modeId),
                context.getString(R.string.activity_log_matter_label_mode, modeLabel),
                context.getString(R.string.activity_log_matter_label_result, result),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.evseModeClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, EVSE_ENDPOINT),
            )

        fun createEvseCurrentModeReceivedEntry(
            modeId: Int,
            modeLabel: String?,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_evse_current_mode_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_mode_id, modeId),
                context.getString(
                    R.string.activity_log_matter_label_mode,
                    modeLabel ?: context.getString(R.string.activity_log_matter_value_not_available),
                ),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.evseModeClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, EVSE_ENDPOINT),
            )

        fun createEvseVehicleIdReceivedEntry(
            vehicleId: String?,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_evse_vehicle_id_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(
                    R.string.activity_log_matter_label_vehicle_id,
                    vehicleId ?: context.getString(R.string.activity_log_matter_value_not_available),
                ),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.evseClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, EVSE_ENDPOINT),
            )

        fun createOvenControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createOvenControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_oven_control_closed)

        fun createRangeHoodControlOpenedEntry(
            deviceName: String,
            nodeId: Long,
            deviceType: Int,
            deviceTypeLabel: String,
            commissionedVia: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_range_hood_control_opened,
                context.getString(R.string.activity_log_matter_label_device, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_node_id, nodeId),
                context.getString(R.string.activity_log_matter_label_device_type_with_name, deviceType, deviceTypeLabel),
                context.getString(R.string.activity_log_matter_label_commissioned_via, commissionedVia),
            )

        fun createRangeHoodControlClosedEntry(): ActivityLogEntry = centralAppEntry(R.string.activity_log_matter_range_hood_control_closed)

        fun createRangeHoodFanCommandSentEntry(command: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_range_hood_fan_command_sent,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.rangeHoodFanClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, RANGE_HOOD_FAN_ENDPOINT),
            )

        fun createRangeHoodFanCommandResponseEntry(
            command: String,
            result: String,
            state: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_range_hood_fan_command_response,
                context.getString(R.string.activity_log_matter_label_command, command),
                context.getString(R.string.activity_log_matter_label_result, result),
                context.getString(R.string.activity_log_matter_label_state, state),
            )

        fun createRangeHoodFanStateReceivedEntry(
            state: String,
            source: String,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_range_hood_fan_state_received,
                context.getString(R.string.activity_log_matter_label_source_read, source),
                context.getString(R.string.activity_log_matter_label_state, state),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.rangeHoodFanClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, RANGE_HOOD_FAN_ENDPOINT),
            )

        fun createRangeHoodFanStateObservationStartedEntry(): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_range_hood_fan_state_observation_started,
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    MatterLogValueFormatter.rangeHoodFanClusterName(context),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, RANGE_HOOD_FAN_ENDPOINT),
            )

        fun createOvenRangeHoodBindingStartedEntry(
            ovenNodeId: Long,
            rangeHoodNodeId: Long,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_range_hood_binding_started,
                context.getString(R.string.activity_log_matter_label_source_node_id, ovenNodeId),
                context.getString(R.string.activity_log_matter_label_target_node_id, rangeHoodNodeId),
            )

        fun createAclReadEntry(
            targetNodeId: Long,
            entryCount: Int,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_acl_read,
                context.getString(R.string.activity_log_matter_label_node_id, targetNodeId),
                context.getString(R.string.activity_log_matter_label_entry_count, entryCount),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    context.getString(R.string.activity_log_matter_access_control_cluster_name),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, ACL_CLUSTER_ENDPOINT),
            )

        fun createAclWriteSentEntry(
            targetNodeId: Long,
            subjectNodeId: Long,
            entryCount: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_acl_write_sent,
                context.getString(R.string.activity_log_matter_label_target_node_id, targetNodeId),
                context.getString(R.string.activity_log_matter_label_subject_node_id, subjectNodeId),
                context.getString(R.string.activity_log_matter_label_entry_count, entryCount),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    context.getString(R.string.activity_log_matter_access_control_cluster_name),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, ACL_CLUSTER_ENDPOINT),
            )

        fun createAclWriteResponseEntry(
            success: Boolean,
            errorMessage: String?,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_acl_write_response,
                context.getString(
                    R.string.activity_log_matter_label_result,
                    if (success) {
                        context.getString(R.string.activity_log_matter_result_success)
                    } else {
                        context.getString(R.string.activity_log_matter_result_failed)
                    },
                ),
                errorMessage?.let { context.getString(R.string.activity_log_matter_error_label, it) },
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    context.getString(R.string.activity_log_matter_access_control_cluster_name),
                ),
            )

        fun createAclVerifyEntry(
            passed: Boolean,
            ovenNodeId: Long,
            rangeHoodNodeId: Long,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_acl_verify,
                context.getString(R.string.activity_log_matter_label_source_node_id, ovenNodeId),
                context.getString(R.string.activity_log_matter_label_target_node_id, rangeHoodNodeId),
                context.getString(
                    R.string.activity_log_matter_label_result,
                    if (passed) {
                        context.getString(R.string.activity_log_matter_result_success)
                    } else {
                        context.getString(R.string.activity_log_matter_result_failed)
                    },
                ),
            )

        fun createBindingWriteSentEntry(
            sourceNodeId: Long,
            targetNodeId: Long,
            endpoint: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_binding_write_sent,
                context.getString(R.string.activity_log_matter_label_source_node_id, sourceNodeId),
                context.getString(R.string.activity_log_matter_label_target_node_id, targetNodeId),
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    context.getString(R.string.activity_log_matter_binding_cluster_name),
                ),
                context.getString(R.string.activity_log_matter_label_endpoint, endpoint),
            )

        fun createBindingWriteResponseEntry(
            success: Boolean,
            endpoint: Int,
            errorMessage: String?,
        ): ActivityLogEntry =
            peripheralEntry(
                R.string.activity_log_matter_binding_write_response,
                context.getString(R.string.activity_log_matter_label_endpoint, endpoint),
                context.getString(
                    R.string.activity_log_matter_label_result,
                    if (success) {
                        context.getString(R.string.activity_log_matter_result_success)
                    } else {
                        context.getString(R.string.activity_log_matter_result_failed)
                    },
                ),
                errorMessage?.let { context.getString(R.string.activity_log_matter_error_label, it) },
                context.getString(
                    R.string.activity_log_matter_label_cluster,
                    context.getString(R.string.activity_log_matter_binding_cluster_name),
                ),
            )

        fun createOvenRangeHoodBindingCompleteEntry(
            ovenNodeId: Long,
            rangeHoodNodeId: Long,
            endpoint: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_range_hood_binding_complete,
                context.getString(R.string.activity_log_matter_label_source_node_id, ovenNodeId),
                context.getString(R.string.activity_log_matter_label_target_node_id, rangeHoodNodeId),
                context.getString(R.string.activity_log_matter_label_endpoint, endpoint),
            )

        fun createOvenRangeHoodBindingFailedEntry(
            phase: String,
            errorMessage: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_range_hood_binding_failed,
                context.getString(R.string.activity_log_matter_label_phase, phase),
                context.getString(R.string.activity_log_matter_error_label, errorMessage),
            )

        fun createOvenRangeHoodUnbindStartedEntry(
            ovenNodeId: Long,
            rangeHoodNodeId: Long?,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_range_hood_unbind_started,
                context.getString(R.string.activity_log_matter_label_source_node_id, ovenNodeId),
                rangeHoodNodeId?.let {
                    context.getString(R.string.activity_log_matter_label_target_node_id, it)
                },
            )

        fun createOvenRangeHoodUnbindCompleteEntry(
            ovenNodeId: Long,
            endpoint: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_range_hood_unbind_complete,
                context.getString(R.string.activity_log_matter_label_source_node_id, ovenNodeId),
                context.getString(R.string.activity_log_matter_label_endpoint, endpoint),
            )

        fun createOvenRangeHoodUnbindFailedEntry(errorMessage: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_oven_range_hood_unbind_failed,
                context.getString(R.string.activity_log_matter_error_label, errorMessage),
            )

        fun createSwitchLightBindingStartedEntry(
            switchNodeId: Long,
            lightNodeId: Long,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_switch_light_binding_started,
                context.getString(R.string.activity_log_matter_label_source_node_id, switchNodeId),
                context.getString(R.string.activity_log_matter_label_target_node_id, lightNodeId),
            )

        fun createSwitchLightBindingCompleteEntry(
            switchNodeId: Long,
            lightNodeId: Long,
            endpoint: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_switch_light_binding_complete,
                context.getString(R.string.activity_log_matter_label_source_node_id, switchNodeId),
                context.getString(R.string.activity_log_matter_label_target_node_id, lightNodeId),
                context.getString(R.string.activity_log_matter_label_endpoint, endpoint),
            )

        fun createSwitchLightBindingFailedEntry(
            phase: String,
            errorMessage: String,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_switch_light_binding_failed,
                context.getString(R.string.activity_log_matter_label_phase, phase),
                context.getString(R.string.activity_log_matter_error_label, errorMessage),
            )

        fun createSwitchLightUnbindStartedEntry(
            switchNodeId: Long,
            lightNodeId: Long?,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_switch_light_unbind_started,
                context.getString(R.string.activity_log_matter_label_source_node_id, switchNodeId),
                lightNodeId?.let {
                    context.getString(R.string.activity_log_matter_label_target_node_id, it)
                },
            )

        fun createSwitchLightUnbindCompleteEntry(
            switchNodeId: Long,
            endpoint: Int,
        ): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_switch_light_unbind_complete,
                context.getString(R.string.activity_log_matter_label_source_node_id, switchNodeId),
                context.getString(R.string.activity_log_matter_label_endpoint, endpoint),
            )

        fun createSwitchLightUnbindFailedEntry(errorMessage: String): ActivityLogEntry =
            centralAppEntry(
                R.string.activity_log_matter_switch_light_unbind_failed,
                context.getString(R.string.activity_log_matter_error_label, errorMessage),
            )

        fun createCommissioningFailedEntry(errorCode: Long): ActivityLogEntry =
            entry(
                R.string.activity_log_matter_commissioning_failed,
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_matter_error_label, errorCode.toString()),
                ),
            )

        fun createCommissioningTimeoutEntry(): ActivityLogEntry =
            entry(
                R.string.activity_log_matter_commissioning_timeout,
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_matter_commissioning_timeout),
                ),
            )

        fun createBleScanFailedEntry(): ActivityLogEntry =
            entry(
                R.string.activity_log_matter_ble_scan_failed,
                lines(
                    sourceSystem(),
                    context.getString(R.string.activity_log_matter_ble_scan_failed),
                ),
            )

        fun deviceTypeLabel(deviceType: Int): String = MatterDeviceTypeLabelResolver.label(context, deviceType)

        private fun centralAppEntry(
            titleRes: Int,
            vararg details: String?,
        ): ActivityLogEntry {
            val detailLines =
                buildList {
                    add(sourceCentralApp())
                    add(triggeredByApp())
                    details.filterNotNull().forEach { add(it) }
                }
            return entry(titleRes, detailLines.joinToString("\n"))
        }

        private fun centralSourceOnlyEntry(
            titleRes: Int,
            vararg details: String?,
        ): ActivityLogEntry {
            val detailLines =
                buildList {
                    add(sourceCentralApp())
                    details.filterNotNull().forEach { add(it) }
                }
            return entry(titleRes, detailLines.joinToString("\n"))
        }

        private fun peripheralEntry(
            titleRes: Int,
            vararg details: String?,
        ): ActivityLogEntry {
            val detailLines =
                buildList {
                    add(sourcePeripheral())
                    details.filterNotNull().forEach { add(it) }
                }
            return entry(titleRes, detailLines.joinToString("\n"))
        }

        private fun entry(
            titleRes: Int,
            details: String,
        ): ActivityLogEntry =
            ActivityLogEntry(
                time = currentTime(),
                title = context.getString(titleRes),
                details = details,
            )

        private fun lines(vararg parts: String): String = parts.joinToString("\n")

        private fun sourceCentralApp(): String = context.getString(R.string.activity_log_source_central)

        private fun sourcePeripheral(): String = context.getString(R.string.activity_log_source_peripheral)

        private fun sourceSystem(): String = context.getString(R.string.activity_log_source_system)

        private fun triggeredByApp(): String = context.getString(R.string.activity_log_triggered_by_app)

        private fun currentTime(): String = SimpleDateFormat(TIME_FORMAT, Locale.US).format(Date())

        companion object {
            private const val TIME_FORMAT = "HH:mm:ss.SSS"
            private const val ON_OFF_ENDPOINT = 1
            private const val DOOR_LOCK_ENDPOINT = 1
            private const val ACL_CLUSTER_ENDPOINT = 0
            private const val AIR_QUALITY_ENDPOINT = 1
            private const val EVSE_ENDPOINT = 1
            private const val DISHWASHER_ENDPOINT = 1
            private const val RANGE_HOOD_FAN_ENDPOINT = 1
            private const val CONTACT_SENSOR_ENDPOINT = 1
            private const val OCCUPANCY_SENSOR_ENDPOINT = 1
            private const val THERMOSTAT_ENDPOINT = 1
            private const val WINDOW_COVER_ENDPOINT = 1
            private const val TEMP_SENSOR_ENDPOINT = 1
        }
    }
