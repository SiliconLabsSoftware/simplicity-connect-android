package com.siliconlabs.bledemo.features.demo.cbap.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import timber.log.Timber

class BleManager(
    private val context: Context,
) {
    var onBluetoothStateChanged: ((Boolean) -> Unit)? = null
    var onBondStateChanged: (() -> Unit)? = null

    @Volatile
    private var receiversRegistered = false

    fun isBluetoothCurrentlyEnabled(): Boolean = BluetoothAdapter.getDefaultAdapter()?.isEnabled == true

    val bluetoothAdapterStateChangeListener: BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                val action = intent.action
                if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                    val state =
                        intent.getIntExtra(
                            BluetoothAdapter.EXTRA_STATE,
                            BluetoothAdapter.ERROR,
                        )
                    when (state) {
                        BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> {
                            onBluetoothStateChanged?.invoke(false)
                        }

                        BluetoothAdapter.STATE_ON -> {
                            onBluetoothStateChanged?.invoke(true)
                        }

                        BluetoothAdapter.STATE_TURNING_ON -> {
                        }
                    }
                }
            }
        }

    val bluetoothAdapterReceiver: BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                when (intent.action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        Timber.i("BluetoothAdapter.ACTION_STATE_CHANGED")
                        val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                        if (state == BluetoothAdapter.STATE_OFF) {
                            Timber.e("BluetoothAdapter.STATE_OFF")
                        }
                    }

                    BluetoothDevice.ACTION_PAIRING_REQUEST -> {
                        try {
                            Timber.i("BluetoothDevice.ACTION_PAIRING_REQUEST")
                        } catch (e: Exception) {
                            Timber.e("Error occurs when trying to auto pair ERROR: $e")
                            e.printStackTrace()
                        }
                    }

                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        Timber.i("BluetoothDevice.ACTION_BOND_STATE_CHANGED")
                        onBondStateChanged?.invoke()
                    }
                }
            }
        }

    fun registerReceivers() {
        if (receiversRegistered) return
        val filter1 = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        val filter2 =
            IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(
                bluetoothAdapterStateChangeListener,
                filter1,
                Context.RECEIVER_NOT_EXPORTED,
            )
            context.registerReceiver(
                bluetoothAdapterReceiver,
                filter2,
                Context.RECEIVER_NOT_EXPORTED,
            )
        } else {
            context.registerReceiver(bluetoothAdapterStateChangeListener, filter1)
            context.registerReceiver(bluetoothAdapterReceiver, filter2)
        }
        receiversRegistered = true
    }

    fun unregisterReceivers() {
        if (!receiversRegistered) return
        runCatching { context.unregisterReceiver(bluetoothAdapterStateChangeListener) }
        runCatching { context.unregisterReceiver(bluetoothAdapterReceiver) }
        receiversRegistered = false
    }
}
