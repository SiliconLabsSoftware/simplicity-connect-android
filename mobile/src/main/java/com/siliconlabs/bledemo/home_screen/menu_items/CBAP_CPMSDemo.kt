package com.siliconlabs.bledemo.home_screen.menu_items

import com.siliconlabs.bledemo.bluetooth.services.BluetoothService

class CBAP_CPMSDemo(
    imageResId: Int,
    title: String,
    description: String,
) : DemoMenuItem(imageResId, title, description) {
    override val connectType = BluetoothService.GattConnectType.CBAP_CPMS_DEMO
}
