package com.siliconlabs.bledemo.features.scan.browser.fragments

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import com.siliconlabs.bledemo.features.iop_test.models.CommonUUID
import com.siliconlabs.bledemo.features.scan.browser.activities.DeviceServicesActivity
import java.util.UUID

class LocalServicesFragment : ServicesFragment() {
    override val isRemote: Boolean = false

    override var services: List<BluetoothGattService> = getAllServices()

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null) {
            displayLocalServerScreen()
        }
    }

    override fun readCharacteristic(bluetoothGattCharacteristic: BluetoothGattCharacteristic) {
        updateCurrentCharacteristicView(bluetoothGattCharacteristic.uuid)
    }

    override fun readDescriptor(descriptor: BluetoothGattDescriptor) {
        updateDescriptorView(descriptor)
    }

    override fun setServicesList(services: List<BluetoothGattService>) {
        this.services = getAllServices()
    }

    /**
     * Shows the Local (Server) UI: restore the configured GATT database if a demo
     * (e.g. CBAP) polluted the shared server, refresh the list, and set the toolbar
     * to this phone's Bluetooth adapter name (screenshot #1 — not "Local (Server)" / CBAP).
     */
    private fun displayLocalServerScreen() {
        val deviceServicesActivity = activity as? DeviceServicesActivity ?: return
        deviceServicesActivity.bluetoothService?.reloadConfiguredGattServer()
        init(emptyList())
        // Always re-apply after list refresh so the title stays the adapter name.
        deviceServicesActivity.setToolbarTitle(deviceServicesActivity.resolveLocalServerTitle())
        deviceServicesActivity.window?.decorView?.post {
            if (!isAdded || isHidden) return@post
            deviceServicesActivity.setToolbarTitle(deviceServicesActivity.resolveLocalServerTitle())
        }
    }

    private fun getAllServices(): List<BluetoothGattService> =
        mutableListOf<BluetoothGattService>()
            .apply {
                addAll(createMandatorySystemServices())
                addAll(getConfiguredLocalServerServices())
            }.toList()

    /**
     * Local (Server) must show the app / GATT Configurator database only — never CBAP demo
     * services that share the same Android GATT server while the CBAP peripheral is running.
     */
    private fun getConfiguredLocalServerServices(): List<BluetoothGattService> {
        val serverServices =
            (activity as? DeviceServicesActivity)
                ?.bluetoothService
                ?.bluetoothGattServer
                ?.services
                .orEmpty()

        val hasCbapPlus = serverServices.any { it.uuid == CBAP_PLUS_SERVICE_UUID }
        return serverServices.filter { service ->
            when {
                service.uuid == CBAP_PLUS_SERVICE_UUID -> false

                // CBAP peripheral also registers Automation IO; hide it only with CBAP+.
                hasCbapPlus && service.uuid == AUTOMATION_IO_SERVICE_UUID -> false

                else -> true
            }
        }
    }

    private fun createMandatorySystemServices(): Collection<BluetoothGattService> {
        val list = ArrayList<BluetoothGattService>()
        val genericAccessServiceUuid = UUID.fromString(CommonUUID.Service.UUID_GENERIC_ACCESS.toString())
        val deviceNameCharUuid = UUID.fromString(CommonUUID.Characteristic.DEVICE_NAME.toString())
        val appearanceCharUuid = UUID.fromString(CommonUUID.Characteristic.APPEARANCE.toString())
        val centralAddressResolutionCharUuid =
            UUID.fromString(CommonUUID.Characteristic.CENTRAL_ADDRESS_RESOLUTION.toString())
        val genericAttributeServiceUuid =
            UUID.fromString(CommonUUID.Service.UUID_GENERIC_ATTRIBUTE.toString())
        val serviceChangedCharUuid =
            UUID.fromString(CommonUUID.Characteristic.SERVICE_CHANGED.toString())

        BluetoothGattService(genericAttributeServiceUuid, 0).let {
            val bluetoothGattCharacteristicDeviceNameChar =
                BluetoothGattCharacteristic(serviceChangedCharUuid, 32, 0)
            it.addCharacteristic(bluetoothGattCharacteristicDeviceNameChar)
            list.add(it)
        }

        BluetoothGattService(genericAccessServiceUuid, 0).let {
            val bluetoothGattCharacteristicDeviceNameChar =
                BluetoothGattCharacteristic(deviceNameCharUuid, 2, 0)
            val bluetoothGattCharacteristicAppearanceChar =
                BluetoothGattCharacteristic(appearanceCharUuid, 2, 0)
            val bluetoothGattCharacteristicCentralAddressResolutionChar =
                BluetoothGattCharacteristic(centralAddressResolutionCharUuid, 2, 0)
            it.addCharacteristic(bluetoothGattCharacteristicDeviceNameChar)
            it.addCharacteristic(bluetoothGattCharacteristicAppearanceChar)
            it.addCharacteristic(bluetoothGattCharacteristicCentralAddressResolutionChar)
            list.add(it)
        }

        return list
    }

    companion object {
        private val CBAP_PLUS_SERVICE_UUID =
            UUID.fromString("d8818cc6-8147-414d-918e-dd40d0285610")
        private val AUTOMATION_IO_SERVICE_UUID =
            UUID.fromString("00001815-0000-1000-8000-00805f9b34fb")
    }
}
