package com.siliconlabs.bledemo.features.demo.esl_demo.dialogs

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import coil.load
import coil.size.Scale
import coil.transform.RoundedCornersTransformation
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.esl_demo.activities.EslDemoActivity
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslImageOptimizer

class EslUploadImageDialog(
    imageArray: Array<Uri?>,
    callback: Callback,
) : EslLoadedImagesDialog(imageArray, callback) {
    private var imageLoaderRequest =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { result ->
            result?.let { updateSelectedImage(it) }
        }

    /** Slot index → image chosen in this dialog (not yet uploaded). */
    private val pendingBySlot = linkedMapOf<Int, Uri>()

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        binding.cbDisplayAfterUpload.isChecked = true
        binding.cbDisplayAfterUpload.visibility = View.VISIBLE
        binding.eslSelectedImageMessage.setText(R.string.dialog_image_to_upload_message)
    }

    private fun updateSelectedImage(uri: Uri) {
        val slot = slotIndex ?: return
        pendingBySlot[slot] = uri
        loadedImagesAdapter.setImageAt(slot, uri)

        binding.eslImageSelected.load(uri) {
            scale(Scale.FILL)
            transformations(RoundedCornersTransformation())
        }
        binding.eslSelectedImageMessage.visibility = View.VISIBLE
        binding.eslImageSelected.visibility = View.VISIBLE
        binding.btnPositiveAction.isEnabled = pendingBySlot.isNotEmpty()
    }

    override fun getDialogTitle(): String = getString(R.string.dialog_upload_image_title)

    override fun getDialogMessage(): String = getString(R.string.dialog_upload_image_message)

    override fun getDialogNote(): String = getString(R.string.dialog_upload_image_note)

    override fun getPositiveButtonText(): String = getString(R.string.dialog_btn_upload)

    override fun onPositiveButtonClicked() {
        val uploads =
            pendingBySlot.entries
                .sortedBy { it.key }
                .map { PendingImageUpload(it.key, it.value) }
        if (uploads.isEmpty()) return

        val displayAfterUpload = binding.cbDisplayAfterUpload.isChecked
        if (uploads.size == 1) {
            val only = uploads.first()
            val info = EslImageOptimizer.info(requireContext(), only.uri)
            if (info?.needsOptimization == true) {
                showOptimizationChoices(only, info, displayAfterUpload)
            } else {
                dismiss()
                callback.onUploadButtonClicked(uploads, displayAfterUpload)
            }
            return
        }

        val anyNeedsOpt =
            uploads.any {
                EslImageOptimizer.info(requireContext(), it.uri)?.needsOptimization == true
            }
        if (anyNeedsOpt) {
            showMultiOptimizationChoices(uploads, displayAfterUpload)
        } else {
            dismiss()
            callback.onUploadButtonClicked(uploads, displayAfterUpload)
        }
    }

    private fun showOptimizationChoices(
        upload: PendingImageUpload,
        info: EslImageOptimizer.OptimizationInfo,
        displayAfterUpload: Boolean,
    ) {
        val message =
            getString(
                R.string.esl_optimize_image_message,
                info.originalWidth,
                info.originalHeight,
                info.optimizedWidth,
                info.optimizedHeight,
                info.approximateOptimizedSizeKb.toInt(),
            )
        AlertDialog
            .Builder(requireContext())
            .setTitle(R.string.esl_optimize_image_title)
            .setMessage(message)
            .setPositiveButton(R.string.esl_optimize_and_upload) { dialog, _ ->
                dialog.dismiss()
                (activity as? EslDemoActivity)?.logImageOptimized(
                    originalWidth = info.originalWidth,
                    originalHeight = info.originalHeight,
                    optimizedWidth = info.optimizedWidth,
                    optimizedHeight = info.optimizedHeight,
                    approximateSizeKb = info.approximateOptimizedSizeKb.toInt(),
                )
                val optimizedUri =
                    EslImageOptimizer.writeOptimizedVariant(requireContext(), upload.uri)
                dismiss()
                callback.onUploadButtonClicked(
                    listOf(PendingImageUpload(upload.slotIndex, optimizedUri ?: upload.uri)),
                    displayAfterUpload,
                )
            }.setNeutralButton(R.string.esl_upload_original) { dialog, _ ->
                dialog.dismiss()
                showUploadOriginalWarning(listOf(upload), displayAfterUpload)
            }.setNegativeButton(R.string.button_cancel) { dialog, _ ->
                dialog.dismiss()
                dismiss()
                (activity as? EslDemoActivity)?.logImageUploadCancelled()
                callback.onShowingUploadDialogAgain()
            }.setCancelable(false)
            .show()
    }

    private fun showMultiOptimizationChoices(
        uploads: List<PendingImageUpload>,
        displayAfterUpload: Boolean,
    ) {
        AlertDialog
            .Builder(requireContext())
            .setTitle(R.string.esl_optimize_image_title)
            .setMessage(R.string.esl_optimize_multiple_images_message)
            .setPositiveButton(R.string.esl_optimize_and_upload) { dialog, _ ->
                dialog.dismiss()
                val prepared =
                    uploads.map { upload ->
                        val info = EslImageOptimizer.info(requireContext(), upload.uri)
                        if (info?.needsOptimization == true) {
                            (activity as? EslDemoActivity)?.logImageOptimized(
                                originalWidth = info.originalWidth,
                                originalHeight = info.originalHeight,
                                optimizedWidth = info.optimizedWidth,
                                optimizedHeight = info.optimizedHeight,
                                approximateSizeKb = info.approximateOptimizedSizeKb.toInt(),
                            )
                            val optimized =
                                EslImageOptimizer.writeOptimizedVariant(requireContext(), upload.uri)
                            PendingImageUpload(upload.slotIndex, optimized ?: upload.uri)
                        } else {
                            upload
                        }
                    }
                dismiss()
                callback.onUploadButtonClicked(prepared, displayAfterUpload)
            }.setNeutralButton(R.string.esl_upload_original) { dialog, _ ->
                dialog.dismiss()
                showUploadOriginalWarning(uploads, displayAfterUpload)
            }.setNegativeButton(R.string.button_cancel) { dialog, _ ->
                dialog.dismiss()
                dismiss()
                (activity as? EslDemoActivity)?.logImageUploadCancelled()
                callback.onShowingUploadDialogAgain()
            }.setCancelable(false)
            .show()
    }

    private fun showUploadOriginalWarning(
        uploads: List<PendingImageUpload>,
        displayAfterUpload: Boolean,
    ) {
        AlertDialog
            .Builder(requireContext())
            .setTitle(R.string.esl_upload_original_title)
            .setMessage(R.string.esl_upload_original_warning)
            .setPositiveButton(R.string.esl_upload_original) { dialog, _ ->
                dialog.dismiss()
                dismiss()
                (activity as? EslDemoActivity)?.logImageUploadOriginal()
                callback.onUploadButtonClicked(uploads, displayAfterUpload)
            }.setNegativeButton(R.string.button_cancel) { dialog, _ ->
                dialog.dismiss()
                dismiss()
                (activity as? EslDemoActivity)?.logImageUploadCancelled()
                callback.onShowingUploadDialogAgain()
            }.setCancelable(false)
            .show()
    }

    override fun onSlotClicked(index: Int) {
        super.onSlotClicked(index)
        // Show last-picked preview for this slot if already chosen.
        pendingBySlot[index]?.let { uri ->
            binding.eslImageSelected.load(uri) {
                scale(Scale.FILL)
                transformations(RoundedCornersTransformation())
            }
            binding.eslSelectedImageMessage.visibility = View.VISIBLE
            binding.eslImageSelected.visibility = View.VISIBLE
        }
        imageLoaderRequest.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }
}
