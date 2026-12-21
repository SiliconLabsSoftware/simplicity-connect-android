package com.siliconlabs.bledemo.base.activities

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.MenuItem
import android.widget.Toast
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.services.BluetoothService
import com.siliconlabs.bledemo.features.demo.common.DemoGattExitHelper
import com.siliconlabs.bledemo.home_screen.dialogs.SelectDeviceDialog
import com.siliconlabs.bledemo.utils.CustomToastManager
import kotlinx.coroutines.CoroutineScope

abstract class BaseDemoActivity : BaseActivity() {
    private lateinit var bluetoothBinding: BluetoothService.Binding
    protected var service: BluetoothService? = null

    protected var connectionAddress: String? = null
    protected var gatt: BluetoothGatt? = null

    private val bluetoothAdapterStateChangeListener: BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                val action = intent.action
                if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF) finish()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindBluetoothService()
        setupActionBar()
        registerReceiver(bluetoothAdapterStateChangeListener, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        connectionAddress = intent.getStringExtra(SelectDeviceDialog.DEVICE_ADDRESS_EXTRA)
    }

    override fun onDestroy() {
        super.onDestroy()
        val isGattConnected = service?.isGattConnected(connectionAddress) ?: false

        gatt?.let { service?.disconnectGatt(it.device.address) }
        unregisterReceiver(bluetoothAdapterStateChangeListener)
        bluetoothBinding.unbind()

        if (isGattConnected && shouldShowDeviceDisconnectedToast()) {
            // Toast.makeText(this, getString(R.string.device_has_disconnected), Toast.LENGTH_SHORT).show()
            CustomToastManager.show(this@BaseDemoActivity, getString(R.string.device_has_disconnected), 5000)
        }
    }

    protected open fun shouldShowDeviceDisconnectedToast(): Boolean = true

    private fun bindBluetoothService() {
        bluetoothBinding =
            object : BluetoothService.Binding(this) {
                override fun onBound(service: BluetoothService?) {
                    this@BaseDemoActivity.service = service
                    connectionAddress?.let {
                        gatt = service?.getActiveConnection(it)?.connection?.gatt
                    }
                    onBluetoothServiceBound()
                }
            }
        bluetoothBinding.bind()
    }

    private fun setupActionBar() {
        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            setDisplayShowHomeEnabled(true)
        }
    }

    @SuppressLint("MissingPermission")
    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        if (item.itemId == android.R.id.home) {
            gatt?.disconnect()
            true
        } else {
            super.onOptionsItemSelected(item)
        }

    protected fun onDeviceDisconnected() {
        if (!isFinishing) {
            showMessage(R.string.device_has_disconnected)
            finish()
        }
    }

    abstract fun onBluetoothServiceBound()

    /**
     * Builds a [DemoGattExitHelper] bound to this demo Activity's GATT / BluetoothService.
     */
    protected fun demoGattExitHelper(
        scope: CoroutineScope,
        isExitingOrFinishing: () -> Boolean,
        onExitToDemos: () -> Unit,
        onPrepareForDisconnect: (BluetoothGatt) -> Unit = {},
    ): DemoGattExitHelper =
        DemoGattExitHelper(
            scope = scope,
            host =
                object : DemoGattExitHelper.Host {
                    override fun isExitingOrFinishing(): Boolean = isExitingOrFinishing()

                    override fun bluetoothService() = service

                    override fun connectionAddress(): String? = connectionAddress

                    override fun gatt(): BluetoothGatt? = gatt

                    override fun clearGatt() {
                        gatt = null
                    }

                    override fun prepareForDisconnect(gatt: BluetoothGatt) {
                        onPrepareForDisconnect(gatt)
                    }

                    override fun exitToDemosAfterDisconnect() {
                        onExitToDemos()
                    }

                    override fun runOnUiThread(action: () -> Unit) {
                        this@BaseDemoActivity.runOnUiThread(action)
                    }
                },
        )
}
