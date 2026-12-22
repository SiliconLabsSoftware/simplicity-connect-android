package com.siliconlabs.bledemo.features.demo.cbap.ui.adapters

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import androidx.core.widget.PopupWindowCompat
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.ItemCbapCertificateBinding
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertType
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateItem
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore

/**
 * RecyclerView adapter for certificate cards:
 * [check] | filename + type | [settings gear]
 */
class CertificatesAdapter(
    private val onSelect: (CertificateItem) -> Unit,
    private val onDelete: (CertificateItem) -> Unit,
) : RecyclerView.Adapter<CertificatesAdapter.VH>() {
    private val items = mutableListOf<CertificateItem>()
    private var activePopup: PopupWindow? = null

    fun submitList(list: List<CertificateItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun positionByUri(uri: android.net.Uri?): Int {
        if (uri == null) return -1
        return items.indexOfFirst { it.uri == uri }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): VH {
        val binding =
            ItemCbapCertificateBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false,
            )
        return VH(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(
        holder: VH,
        position: Int,
    ) {
        holder.bind(items[position])
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        activePopup?.dismiss()
        activePopup = null
        super.onDetachedFromRecyclerView(recyclerView)
    }

    inner class VH(
        private val binding: ItemCbapCertificateBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: CertificateItem) {
            val context = binding.root.context

            binding.tvCertificateName.text = item.name
            binding.tvCertificateDetails.text =
                when (item.type) {
                    CertType.ROOT -> context.getString(R.string.cbap_root_certificate)
                    CertType.FACTORY -> context.getString(R.string.cbap_factory_certificate)
                    CertType.BATCH -> context.getString(R.string.cbap_batch_certificate)
                    CertType.DEVICE -> context.getString(R.string.cbap_device_certificate)
                    CertType.PRIVATE_KEY -> context.getString(R.string.cbap_private_key)
                }

            val isDefault =
                item.statusDefault ||
                    when (item.type) {
                        CertType.ROOT -> CertificateStore.defaultRoot?.uri == item.uri
                        CertType.FACTORY -> CertificateStore.defaultFactory?.uri == item.uri
                        CertType.BATCH -> CertificateStore.defaultBatch?.uri == item.uri
                        CertType.DEVICE -> CertificateStore.defaultDevice?.uri == item.uri
                        CertType.PRIVATE_KEY -> CertificateStore.defaultDevicePrivateKey?.uri == item.uri
                    }
            binding.ivCertificateStatus.visibility =
                if (isDefault) View.VISIBLE else View.INVISIBLE

            binding.ivCertificateSettings.setOnClickListener { anchor ->
                showSettingsMenu(anchor, item)
            }
        }

        private fun showSettingsMenu(
            anchor: View,
            item: CertificateItem,
        ) {
            activePopup?.dismiss()

            val content =
                LayoutInflater
                    .from(anchor.context)
                    .inflate(R.layout.popup_cbap_certificate_menu, null, false)

            val screenWidth = anchor.resources.displayMetrics.widthPixels
            // Slightly wider menu so larger touch targets are comfortable
            val popupWidth = (screenWidth * 0.45f).toInt()

            content.measure(
                View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )

            val popup =
                PopupWindow(
                    content,
                    popupWidth,
                    content.measuredHeight,
                    true,
                ).apply {
                    elevation = 8f
                    isOutsideTouchable = true
                    setBackgroundDrawable(null)
                }

            content.findViewById<View>(R.id.tv_menu_set_default).setOnClickListener {
                popup.dismiss()
                onSelect(item)
            }
            val deleteView = content.findViewById<View>(R.id.tv_menu_delete)
            // Asset-seeded certs are never deletable; current default also locked
            if (item.fromAssets) {
                deleteView.isEnabled = false
                deleteView.alpha = 0.4f
                deleteView.setOnClickListener(null)
            } else {
                deleteView.isEnabled = true
                deleteView.alpha = 1f
                deleteView.setOnClickListener {
                    popup.dismiss()
                    onDelete(item)
                }
            }

            popup.setOnDismissListener { activePopup = null }
            activePopup = popup

            PopupWindowCompat.showAsDropDown(
                popup,
                anchor,
                -popupWidth + anchor.width,
                0,
                Gravity.START,
            )
        }
    }
}
