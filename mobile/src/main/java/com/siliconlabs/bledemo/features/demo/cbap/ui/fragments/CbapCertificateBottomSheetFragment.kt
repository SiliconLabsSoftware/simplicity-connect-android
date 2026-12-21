package com.siliconlabs.bledemo.features.demo.cbap.ui.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.R as MaterialR
import com.siliconlabs.bledemo.R

/**
 * Action sheet for choosing CBAP certificate type:
 * Factory / Batch / Device / Private key + Cancel.
 */
class CbapCertificateBottomSheetFragment : BottomSheetDialogFragment() {

    var listener: Listener? = null

    interface Listener {
        fun onFactoryCertificate()
        fun onBatchCertificate()
        fun onDeviceCertificate()
        fun onPrivateKey()
        fun onCancel()
        fun onRootCertificate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.ThemeOverlay_App_BottomSheetDialog)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_cbap_certificate_binding, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<View>(R.id.btn_cbap_cert_factory).setOnClickListener {
            listener?.onFactoryCertificate()
            dismiss()
        }
        view.findViewById<View>(R.id.btn_cbap_cert_batch).setOnClickListener {
            listener?.onBatchCertificate()
            dismiss()
        }
        view.findViewById<View>(R.id.btn_cbap_cert_device).setOnClickListener {
            listener?.onDeviceCertificate()
            dismiss()
        }
        view.findViewById<View>(R.id.btn_cbap_cert_private_key).setOnClickListener {
            listener?.onPrivateKey()
            dismiss()
        }
        view.findViewById<View>(R.id.btn_cbap_cert_cancel).setOnClickListener {
            listener?.onCancel()
            dismiss()
        }
        view.findViewById<View>(R.id.btn_cbap_cert_root).setOnClickListener {
            listener?.onRootCertificate()
            dismiss()
        }

        dialog?.setOnShowListener {
            val bottomSheet = dialog?.findViewById<FrameLayout>(MaterialR.id.design_bottom_sheet)
            bottomSheet?.let { sheet ->
                sheet.setBackgroundResource(android.R.color.transparent)
                val params = sheet.layoutParams
                if (params is ViewGroup.MarginLayoutParams) {
                    val margin = resources.getDimensionPixelSize(R.dimen.matter_16dp)
                    params.leftMargin = margin
                    params.rightMargin = margin
                    params.bottomMargin = margin
                    sheet.layoutParams = params
                }
            }
        }
    }

    companion object {
        fun newInstance(): CbapCertificateBottomSheetFragment {
            return CbapCertificateBottomSheetFragment()
        }
    }
}
