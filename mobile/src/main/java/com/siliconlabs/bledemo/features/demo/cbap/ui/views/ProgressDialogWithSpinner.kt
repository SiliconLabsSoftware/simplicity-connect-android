package com.siliconlabs.bledemo.features.demo.cbap.ui.views

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.DialogCbapProgressSpinnerBinding

/**
 * Centered connecting/loading dialog with an optional rotating spinner.
 * Uses [Dialog] (not deprecated ProgressDialog) so the custom layout is the real content.
 */
class ProgressDialogWithSpinner(
    context: Context,
    private var caption: String,
    private val animate: Boolean,
    private val imageViewResourceId: Int,
    private val cancelable: Boolean = true,
) : Dialog(context) {
    private lateinit var binding: DialogCbapProgressSpinnerBinding
    private val handler = Handler(Looper.getMainLooper())
    private var rotateIconAnimation: Animation? = null

    private val autoDismiss =
        Runnable {
            if (isShowing) dismiss()
        }

    init {
        setCancelable(cancelable)
        setCanceledOnTouchOutside(cancelable)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = DialogCbapProgressSpinnerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
            )
            setGravity(Gravity.CENTER)
            // Dim the background slightly so the card reads as centered modal content
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes =
                attributes.apply {
                    dimAmount = 0.4f
                    gravity = Gravity.CENTER
                }
        }

        binding.dialogText.text = caption
        if (animate) {
            rotateIconAnimation =
                AnimationUtils.loadAnimation(context, R.anim.cbap_rotate_progress_dialog_spinner)
            binding.progressSpinner.setImageResource(R.drawable.cbap_sp_progress_ring)
        } else if (imageViewResourceId != -1) {
            binding.progressSpinner.setImageResource(imageViewResourceId)
            binding.progressSpinner.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }
    }

    override fun show() {
        super.show()
        // Re-assert centering after the window is attached
        window?.setGravity(Gravity.CENTER)
        if (animate) {
            binding.progressSpinner.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            rotateIconAnimation?.let { binding.progressSpinner.startAnimation(it) }
        }
    }

    fun setText(text: String) {
        caption = text
        if (::binding.isInitialized) {
            binding.dialogText.text = text
        }
    }

    fun show(timer: Long) {
        show()
        handler.postDelayed(autoDismiss, timer)
    }

    override fun dismiss() {
        handler.removeCallbacks(autoDismiss)
        clearAnimation()
        if (isShowing) {
            super.dismiss()
        }
    }

    fun clearAnimation() {
        if (::binding.isInitialized) {
            binding.progressSpinner.clearAnimation()
        }
    }
}
