package com.siliconlabs.bledemo.features.demo.cbap.ui.views

import android.content.Context
import android.view.LayoutInflater
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import com.siliconlabs.bledemo.R

object BaseAlertDialog {
    /**
     * iOS-style centered confirm alert:
     * title + message, then Cancel | Confirmed (red) separated by dividers.
     */
    fun showConfirm(
        context: Context,
        title: String,
        message: String,
        positiveText: String = context.getString(R.string.cbap_confirmed),
        negativeText: String = context.getString(R.string.button_cancel),
        positiveTextColor: Int? = null,
        negativeTextColor: Int? = null,
        onConfirm: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_cbap_cert_alert, null)
        val tvTitle = view.findViewById<TextView>(R.id.tv_alert_title)
        val tvMessage = view.findViewById<TextView>(R.id.tv_alert_message)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btn_alert_cancel)
        val btnConfirm = view.findViewById<AppCompatButton>(R.id.btn_alert_confirm)

        tvTitle.text = title
        tvMessage.text = message
        btnCancel.text = negativeText
        btnConfirm.text = positiveText
        if (positiveTextColor != null) {
            btnConfirm.setTextColor(positiveTextColor)
        }
        if (negativeTextColor != null) {
            btnCancel.setTextColor(negativeTextColor)
        }

        val dialog =
            AlertDialog
                .Builder(context)
                .setView(view)
                .setCancelable(true)
                .create()

        btnCancel.setOnClickListener {
            onCancel?.invoke()
            dialog.dismiss()
        }
        btnConfirm.setOnClickListener {
            onConfirm?.invoke()
            dialog.dismiss()
        }

        dialog.show()
        dialog.window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(
                (context.resources.displayMetrics.widthPixels * 0.78f).toInt(),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }
}
