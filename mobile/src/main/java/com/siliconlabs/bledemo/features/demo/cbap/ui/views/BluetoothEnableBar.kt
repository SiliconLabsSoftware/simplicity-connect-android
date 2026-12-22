package com.siliconlabs.bledemo.features.demo.cbap.ui.views
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.siliconlabs.bledemo.R
import timber.log.Timber

@SuppressLint("MissingPermission")
class BluetoothEnableBar(
    context: Context,
    attrs: AttributeSet?,
) : RelativeLayout(context, attrs) {
    constructor(context: Context) : this(context, null)

    fun show() {
        val bluetoothEnableMsg: TextView = findViewById(R.id.bluetooth_enable_msg)
        val bluetoothEnableBtn: TextView = findViewById(R.id.bluetooth_enable_btn)
        bluetoothEnableMsg.setText(R.string.cbap_bluetooth_bar_disabled)
        setBackgroundColor(ContextCompat.getColor(context, R.color.red_dark))
        bluetoothEnableBtn.visibility = VISIBLE
        visibility = VISIBLE
        Timber.i("BluetoothEnableBar: show() called, bar is now visible.")
    }

    fun hide() {
        visibility = GONE
        Timber.i("BluetoothEnableBar: hide() called, bar is now hidden.")
    }

    fun setOmBluetoothEnableButtonClickListener(listener: (View) -> Unit) {
        val bluetoothEnableBtn: TextView = findViewById(R.id.bluetooth_enable_btn)
        bluetoothEnableBtn.setOnClickListener(listener)
    }

    fun changeEnableBluetoothAdapterToConnecting() {
        BluetoothAdapter.getDefaultAdapter().enable()
        val bluetoothEnableBtn: TextView = findViewById(R.id.bluetooth_enable_btn)
        val bluetoothEnableMsg: TextView = findViewById(R.id.bluetooth_enable_msg)
        bluetoothEnableBtn.visibility = GONE
        bluetoothEnableMsg.setText(R.string.cbap_bluetooth_bar_turning_on)
        setBackgroundColor(ContextCompat.getColor(context, R.color.primary))
        Timber.i("BluetoothEnableBar: changeEnableBluetoothAdapterToConnecting() called, bar is now showing connecting state.")
    }
}
