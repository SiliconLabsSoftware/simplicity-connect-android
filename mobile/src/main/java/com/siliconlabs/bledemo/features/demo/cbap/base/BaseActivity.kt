package com.siliconlabs.bledemo.features.demo.cbap.base

import android.Manifest
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.cbap.ui.views.ProgressDialogWithSpinner
import timber.log.Timber

abstract class BaseActivity : AppCompatActivity() {
    companion object {
        protected const val DISMISS_DIALOG_DELAY_MS = 1000
        private const val LOCATION_PERMISSION_REQUEST_CODE = 200
        private const val WRITE_EXTERNAL_STORAGE_REQUEST_CODE = 300
        private const val BLUETOOTH_SCAN_PERMISSION_REQUEST_CODE = 400
        private const val BLUETOOTH_CONNECT_PERMISSION_REQUEST_CODE = 500
        private const val BLUETOOTH_ADVERTISE_PERMISSION_REQUEST_CODE = 600
    }

    enum class ConnectionStatus {
        CONNECTING,
        CONNECTED,
        DISCONNECTING,
        DISCONNECTED,
        READING_DEVICE_STATE,
    }

    private var connectionStatusModalDialog: ProgressDialogWithSpinner? = null

    @JvmOverloads
    fun showModalDialog(
        connStat: ConnectionStatus? = null,
        cancelListener: DialogInterface.OnCancelListener? = null,
    ) {
        dismissModalDialog()
        runOnUiThread {
            // note that the dialog state is never shown when disconnecting from a device
            connectionStatusModalDialog =
                when (connStat) {
                    ConnectionStatus.CONNECTING -> {
                        ProgressDialogWithSpinner(
                            this@BaseActivity,
                            "Connecting...",
                            true,
                            -1,
                        )
                    }

                    ConnectionStatus.CONNECTED -> {
                        ProgressDialogWithSpinner(
                            this@BaseActivity,
                            "Connection Successful!",
                            false,
                            R.drawable.cbap_ic_check,
                        )
                    }

                    ConnectionStatus.DISCONNECTING -> {
                        ProgressDialogWithSpinner(
                            this@BaseActivity,
                            "Disconnecting...",
                            false,
                            R.drawable.cbap_ic_check,
                        )
                    }

                    ConnectionStatus.DISCONNECTED -> {
                        ProgressDialogWithSpinner(
                            this@BaseActivity,
                            "Device Disconnected",
                            false,
                            R.drawable.cbap_ic_check,
                        )
                    }

                    ConnectionStatus.READING_DEVICE_STATE -> {
                        ProgressDialogWithSpinner(
                            this@BaseActivity,
                            "Reading device state...",
                            true,
                            -1,
                        )
                    }

                    null -> {
                        ProgressDialogWithSpinner(
                            this@BaseActivity,
                            "Loading...",
                            true,
                            -1,
                        )
                    }
                }
            if (!this@BaseActivity.isFinishing) {
                if (connStat == ConnectionStatus.CONNECTED || connStat == ConnectionStatus.DISCONNECTED) {
                    connectionStatusModalDialog?.show(DISMISS_DIALOG_DELAY_MS.toLong())
                } else {
                    connectionStatusModalDialog?.show()
                }
                connectionStatusModalDialog?.setOnCancelListener(cancelListener)
            }
        }
    }

    fun dismissModalDialog() {
        runOnUiThread {
            if (connectionStatusModalDialog != null && connectionStatusModalDialog?.isShowing!!) {
                connectionStatusModalDialog?.dismiss()
                connectionStatusModalDialog?.clearAnimation()
                connectionStatusModalDialog = null
            }
        }
    }

    fun showMessage(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun showMessage(stringResId: Int) {
        runOnUiThread {
            Toast.makeText(this, stringResId, Toast.LENGTH_SHORT).show()
        }
    }

    fun hideKeyboard() {
        val imm: InputMethodManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        var view = this.currentFocus
        // If no view currently has focus, create a new one, just so we can grab a window token from it
        if (view == null) view = View(this)
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    fun askForLocationPermission(): Boolean =
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
                LOCATION_PERMISSION_REQUEST_CODE,
            )
            Timber.d("askForLocationPermission")
            false
        } else {
            Timber.i("askForLocationPermission has been authorized")
            true
        }

    fun askForBluetoothConnectPermission(): Boolean =
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                    BLUETOOTH_CONNECT_PERMISSION_REQUEST_CODE,
                )
            }
            Timber.d("askForBluetoothConnectPermission")
            false
        } else {
            Timber.i("askForBluetoothConnectPermission has been authorized")
            true
        }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            BLUETOOTH_SCAN_PERMISSION_REQUEST_CODE -> {
                if (grantResults.isNotEmpty() &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    askForLocationPermission() && askForBluetoothConnectPermission()
                } else {
                    askForLocationPermission() && askForBluetoothConnectPermission()
                }
            }

            LOCATION_PERMISSION_REQUEST_CODE -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    askForBluetoothConnectPermission()
                } else {
                    askForBluetoothConnectPermission()
                }
            }

            BLUETOOTH_CONNECT_PERMISSION_REQUEST_CODE -> {
                if (grantResults.isNotEmpty() &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    showMessage(R.string.cbap_dialog_permissions_granted_successfully)
                } else {
                    showMessage(R.string.cbap_dialog_permissions_not_granted)
                }
            }

            BLUETOOTH_ADVERTISE_PERMISSION_REQUEST_CODE -> {
                if (grantResults.isNotEmpty() &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    showMessage(R.string.cbap_dialog_permissions_granted_successfully)
                } else {
                    showMessage(R.string.cbap_dialog_permissions_not_granted)
                }
            }

            WRITE_EXTERNAL_STORAGE_REQUEST_CODE -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    showMessage(R.string.cbap_dialog_permissions_granted_successfully)
                } else {
                    showMessage(R.string.cbap_dialog_grant_write_file_permission)
                }
            }
        }
    }
}
