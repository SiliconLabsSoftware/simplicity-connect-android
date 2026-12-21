package com.siliconlabs.bledemo.base.activities

import android.app.Activity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.dialogs.ProgressDialogWithSpinner
import com.siliconlabs.bledemo.utils.CustomToastManager

abstract class BaseActivity : AppCompatActivity() {
    enum class ConnectionStatus {
        CONNECTING,
        READING_DEVICE_STATE,
    }

    private var connectionStatusModalDialog: ProgressDialogWithSpinner? = null
    private var isDialogVisible = false // Custom flag for dialog visibility

    companion object {
        private const val MODAL_DIALOG_TAG = "base_activity_modal_dialog"
    }

    @JvmOverloads
    fun showModalDialog(
        connStat: ConnectionStatus? = null,
        cancelListener: () -> Unit = {},
    ) {
        dismissModalDialog()
        runOnUiThread {
            if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) {
                return@runOnUiThread
            }

            val dialogMessage =
                when (connStat) {
                    ConnectionStatus.CONNECTING -> {
                        R.string.demo_connection_progress_dialog_connecting
                    }

                    ConnectionStatus.READING_DEVICE_STATE -> {
                        R.string.demo_connection_progress_dialog_reading_device_state
                    }

                    else -> {
                        R.string.demo_connection_progress_dialog_loading
                    }
                }

            // note that the dialog state is never shown when disconnecting from a device
            connectionStatusModalDialog =
                ProgressDialogWithSpinner(
                    caption = dialogMessage,
                    onCancelAction = cancelListener,
                )

            connectionStatusModalDialog?.show(supportFragmentManager, MODAL_DIALOG_TAG)
            isDialogVisible = true
        }
    }

    fun setModalDialogMessage(
        @StringRes message: Int,
    ) {
        runOnUiThread {
            if (connectionStatusModalDialog?.isAdded == true) {
                connectionStatusModalDialog?.setCaption(message)
            }
        }
    }

    fun dismissModalDialog() {
        runOnUiThread {
            if (!isDialogVisible) {
                return@runOnUiThread
            }

            val dialog = connectionStatusModalDialog
            connectionStatusModalDialog = null
            isDialogVisible = false

            if (dialog == null || isFinishing || isDestroyed) {
                return@runOnUiThread
            }

            if (dialog.isAdded) {
                dialog.dismissAllowingStateLoss()
            }
        }
    }

    fun showMessage(message: String) {
        runOnUiThread {
            CustomToastManager.show(this@BaseActivity, message, 5000)
        }
    }

    fun showMessage(stringResId: Int) {
        runOnUiThread {
            CustomToastManager.show(this@BaseActivity, getString(stringResId), 5000)
        }
    }

    fun showLongMessage(message: String) {
        runOnUiThread {
            CustomToastManager.show(this@BaseActivity, message, 5000)
        }
    }

    fun hideKeyboard() {
        val imm = getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager
        var view = this.currentFocus
        // If no view currently has focus, create a new one, just so we can grab a window token from it
        if (view == null) view = View(this)
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }
}
