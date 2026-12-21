package com.siliconlabs.bledemo.features.activity_log.data

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import com.siliconlabs.bledemo.features.activity_log.data.RangeTestLogBucket
import com.siliconlabs.bledemo.utils.Notifications
import com.siliconlabs.bledemo.utils.UuidConsts
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActivityLogGattRequestLogger
    @Inject
    constructor(
        private val repository: ActivityLogRepository,
        private val formatter: ActivityLogMessageFormatter,
    ) {
        fun logReadRequest(
            deviceAddress: String?,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            if (deviceAddress.isNullOrBlank() || gatt == null || characteristic == null) return
            repository.addCentralRequestEntry(
                deviceAddress,
                formatter.createReadRequestEntry(formatter.currentTime(), gatt, characteristic),
            )
        }

        fun logWriteRequest(
            deviceAddress: String?,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            if (deviceAddress.isNullOrBlank() || gatt == null || characteristic == null) return
            repository.addCentralRequestEntry(
                deviceAddress,
                formatter.createWriteRequestEntry(formatter.currentTime(), gatt, characteristic),
            )
        }

        fun logBleBrowserWriteRequest(
            deviceAddress: String?,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            if (deviceAddress.isNullOrBlank() || gatt == null || characteristic == null) return
            if (characteristic.uuid == UuidConsts.OTA_DATA) return
            repository.addCentralRequestEntry(
                deviceAddress,
                formatter.createBleBrowserWriteRequestEntry(formatter.currentTime(), gatt, characteristic),
            )
        }

        fun logEnableNotificationsRequest(
            deviceAddress: String?,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            if (deviceAddress.isNullOrBlank() || gatt == null || characteristic == null) return
            repository.addCentralRequestEntry(
                deviceAddress,
                formatter.createEnableNotificationsRequestEntry(formatter.currentTime(), gatt, characteristic),
            )
        }

        fun logDescriptorSubscriptionRequest(
            deviceAddress: String?,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
            subscription: Notifications,
        ) {
            if (deviceAddress.isNullOrBlank() || gatt == null || characteristic == null) return
            repository.addCentralRequestEntry(
                deviceAddress,
                formatter.createDescriptorSubscriptionRequestEntry(
                    formatter.currentTime(),
                    gatt,
                    characteristic,
                    subscription,
                ),
            )
        }

        fun logReadDescriptorRequest(
            deviceAddress: String?,
            gatt: BluetoothGatt?,
            descriptor: BluetoothGattDescriptor?,
        ) {
            if (deviceAddress.isNullOrBlank() || gatt == null || descriptor == null) return
            repository.addCentralRequestEntry(
                deviceAddress,
                formatter.createReadDescriptorRequestEntry(formatter.currentTime(), gatt, descriptor),
            )
        }

        fun logRangeTestReadRequest(
            sessionId: String,
            bucket: RangeTestLogBucket,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            if (gatt == null || characteristic == null) return
            repository.addRangeTestCentralRequestEntry(
                sessionId,
                bucket,
                formatter.createReadRequestEntry(formatter.currentTime(), gatt, characteristic),
            )
        }

        fun logRangeTestWriteRequest(
            sessionId: String,
            bucket: RangeTestLogBucket,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            if (gatt == null || characteristic == null) return
            repository.addRangeTestCentralRequestEntry(
                sessionId,
                bucket,
                formatter.createWriteRequestEntry(formatter.currentTime(), gatt, characteristic),
            )
        }

        fun logRangeTestEnableNotificationsRequest(
            sessionId: String,
            bucket: RangeTestLogBucket,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            if (gatt == null || characteristic == null) return
            repository.addRangeTestCentralRequestEntry(
                sessionId,
                bucket,
                formatter.createEnableNotificationsRequestEntry(formatter.currentTime(), gatt, characteristic),
            )
        }
    }
