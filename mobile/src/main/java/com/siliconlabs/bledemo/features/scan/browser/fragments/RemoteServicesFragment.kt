package com.siliconlabs.bledemo.features.scan.browser.fragments

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.PropertyContainerBinding
import com.siliconlabs.bledemo.features.scan.browser.activities.DeviceServicesActivity
import com.siliconlabs.bledemo.utils.BLEUtils
import com.siliconlabs.bledemo.utils.Notifications

@SuppressLint("MissingPermission")
class RemoteServicesFragment : ServicesFragment() {
    override val isRemote: Boolean = true

    private var onScrollChangeListener: View.OnScrollChangeListener? = null

    fun setOnScrollChangeListener(listener: View.OnScrollChangeListener) {
        onScrollChangeListener = listener
        if (view != null) {
            binding.swipeRefreshContainer.setOnScrollChangeListener(listener)
        }
    }

    override var services: List<BluetoothGattService> = bluetoothGatt?.services.orEmpty()

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        onScrollChangeListener?.let { binding.swipeRefreshContainer.setOnScrollChangeListener(it) }
    }

    override fun readCharacteristic(bluetoothGattCharacteristic: BluetoothGattCharacteristic) {
        (activity as? DeviceServicesActivity)?.logActivityLogReadRequest(bluetoothGattCharacteristic)
        bluetoothGatt?.readCharacteristic(bluetoothGattCharacteristic)
    }

    override fun readDescriptor(descriptor: BluetoothGattDescriptor) {
        (activity as? DeviceServicesActivity)?.logActivityLogReadDescriptorRequest(descriptor)
        bluetoothGatt?.readDescriptor(descriptor)
    }

    override fun setServicesList(services: List<BluetoothGattService>) {
        this.services = services
    }

    fun toggleNotifications(
        bluetoothGattCharacteristic: BluetoothGattCharacteristic,
        notifyPropertyContainer: PropertyContainerBinding?,
        indicatePropertyContainer: PropertyContainerBinding?,
    ) {
        var notificationsEnabled = currentWriteReadFragment?.notificationsEnabled ?: return
        val requestedSubscription =
            if (notificationsEnabled) {
                Notifications.DISABLED
            } else {
                Notifications.NOTIFY
            }
        (activity as? DeviceServicesActivity)?.logActivityLogDescriptorSubscriptionRequest(
            bluetoothGattCharacteristic,
            requestedSubscription,
        )
        val isNewStateSubmittedCorrectly =
            BLEUtils.setNotificationForCharacteristic(
                bluetoothGatt ?: return,
                bluetoothGattCharacteristic,
                requestedSubscription,
            )

        if (isNewStateSubmittedCorrectly) {
            notificationsEnabled = !notificationsEnabled
        }

        currentWriteReadFragment?.apply {
            this.notificationsEnabled = notificationsEnabled
            this.indicationsEnabled = false
        }

        updatePropertyView(notifyPropertyContainer, notificationsEnabled)
        updatePropertyView(indicatePropertyContainer, isEnabled = false)
    }

    fun toggleIndications(
        bluetoothGattCharacteristic: BluetoothGattCharacteristic,
        indicatePropertyContainer: PropertyContainerBinding?,
        notifyPropertyContainer: PropertyContainerBinding?,
    ) {
        var indicationsEnabled = currentWriteReadFragment?.indicationsEnabled!!
        val requestedSubscription =
            if (indicationsEnabled) {
                Notifications.DISABLED
            } else {
                Notifications.INDICATE
            }
        (activity as? DeviceServicesActivity)?.logActivityLogDescriptorSubscriptionRequest(
            bluetoothGattCharacteristic,
            requestedSubscription,
        )
        val isNewStateSubmittedCorrectly =
            BLEUtils.setNotificationForCharacteristic(
                bluetoothGatt ?: return,
                bluetoothGattCharacteristic,
                requestedSubscription,
            )

        if (isNewStateSubmittedCorrectly) {
            indicationsEnabled = !indicationsEnabled
        }

        currentWriteReadFragment?.apply {
            this.indicationsEnabled = indicationsEnabled
            this.notificationsEnabled = false
        }

        updatePropertyView(indicatePropertyContainer, indicationsEnabled)
        updatePropertyView(notifyPropertyContainer, isEnabled = false)
    }

    private fun updatePropertyView(
        container: PropertyContainerBinding?,
        isEnabled: Boolean,
    ) {
        container?.apply {
            propertyText.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isEnabled) {
                        R.color.silabs_redtheme_primary_color
                    } else {
                        R.color.silabs_black
                    },
                ),
            )
            ImageViewCompat.setImageTintList(
                propertyIcon,
                ColorStateList.valueOf(
                    ContextCompat.getColor(
                        requireContext(),
                        if (isEnabled) {
                            R.color.silabs_redtheme_primary_color
                        } else {
                            R.color.silabs_dark_gray_icon
                        },
                    ),
                ),
            )
        }
    }
}
