package com.siliconlabs.bledemo.base.dialogs

import android.content.DialogInterface
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.annotation.StringRes
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.DialogFragment
import by.kirich1409.viewbindingdelegate.viewBinding
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.DialogWithProgressSpinnerBinding

class ProgressDialogWithSpinner(
    cancelable: Boolean = true,
    @StringRes private val caption: Int,
    private val onCancelAction: () -> Unit = {},
) : DialogFragment(R.layout.dialog_with_progress_spinner) {
    private val binding by viewBinding(DialogWithProgressSpinnerBinding::bind)
    private var handler: Handler = Handler(Looper.getMainLooper())

    private val autoDismiss =
        Runnable {
            if (isAdded) {
                dismissAllowingStateLoss()
            }
        }

    init {
        isCancelable = cancelable
    }

    fun setCaption(
        @StringRes caption: Int,
    ) {
        if (!isAdded) return
        binding.dialogText.text = getString(caption)
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        dialog?.window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        setCaption(caption)
    }

    override fun dismiss() {
        handler.removeCallbacks(autoDismiss)
        if (isAdded) {
            dismissAllowingStateLoss()
        }
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        onCancelAction()
    }
}
