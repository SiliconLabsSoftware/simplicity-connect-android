package com.siliconlabs.bledemo.features.demo.cbap.ui.fragments

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentCbapCertificateBinding
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CertificateImport
import com.siliconlabs.bledemo.features.demo.cbap.ui.activities.CbapDemoActivity
import com.siliconlabs.bledemo.features.demo.cbap.ui.adapters.CertificatesAdapter
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertType
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateItem
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateViewModel
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.MainViewModel
import com.siliconlabs.bledemo.features.demo.cbap.ui.views.BaseAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

// Fragment for managing and displaying certificates
class CertificateFragment : Fragment() {
    private var _binding: FragmentCbapCertificateBinding? = null
    private val binding get() = _binding!!

    private val mainViewModel: MainViewModel by activityViewModels()

    // Shared with HomeFragment so empty-state updates when certificates change
    private val certificateViewModel: CertificateViewModel by activityViewModels()

    private lateinit var adapter: CertificatesAdapter

    private val openCert =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val type = certificateViewModel.pendingAddType
            certificateViewModel.pendingAddType = null
            if (uri == null) {
                Timber.i("Certificate picker cancelled")
                return@registerForActivityResult
            }
            if (type == null) {
                Timber.w("Certificate picker returned but pending type was lost")
                return@registerForActivityResult
            }
            handleSelectedCert(uri, type)
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentCbapCertificateBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        (activity as CbapDemoActivity).hideAddCertificateIcon()
        (activity as CbapDemoActivity).updateCertificateTile()
        certificateViewModel.init(requireContext().applicationContext)

        adapter =
            CertificatesAdapter(
                onSelect = { item ->
                    BaseAlertDialog.showConfirm(
                        context = requireContext(),
                        title = getString(R.string.cbap_set_default_certificate_title),
                        message =
                            getString(
                                R.string.cbap_set_default_certificate_message,
                                labelFor(item.type),
                                item.name,
                            ),
                        positiveText = getString(R.string.cbap_confirmed),
                        negativeText = getString(R.string.cancel),
                        onConfirm = { certificateViewModel.setDefault(item) },
                    )
                },
                onDelete = { item ->
                    BaseAlertDialog.showConfirm(
                        context = requireContext(),
                        title = getString(R.string.cbap_delete_certificate_title),
                        message =
                            getString(
                                R.string.cbap_delete_certificate_message,
                                item.name,
                            ),
                        positiveText = getString(R.string.cbap_delete),
                        negativeText = getString(R.string.cancel),
                        positiveTextColor =
                            ContextCompat.getColor(
                                requireContext(),
                                R.color.silabs_primary_color,
                            ),
                        negativeTextColor =
                            ContextCompat.getColor(
                                requireContext(),
                                R.color.silabs_grey,
                            ),
                        onConfirm = { certificateViewModel.removeByUri(item.uri) },
                    )
                },
            )
        binding.rvCertificates.layoutManager = LinearLayoutManager(requireContext())
        binding.rvCertificates.adapter = adapter
        binding.btnAddCertificate.setOnClickListener { showTypeChooser() }

        certificateViewModel.items.observe(viewLifecycleOwner) { list ->
            adapter.submitList(list)
            binding.tvCertificateCount.text =
                getString(R.string.cbap_certificate_count, list.size)
        }
        certificateViewModel.defaultRoot.observe(viewLifecycleOwner) { adapter.notifyDataSetChanged() }
        certificateViewModel.defaultFactory.observe(viewLifecycleOwner) { adapter.notifyDataSetChanged() }
        certificateViewModel.defaultBatch.observe(viewLifecycleOwner) { adapter.notifyDataSetChanged() }
        certificateViewModel.defaultDevice.observe(viewLifecycleOwner) { adapter.notifyDataSetChanged() }
        certificateViewModel.defaultDevicePrivateKey.observe(viewLifecycleOwner) {
            adapter.notifyDataSetChanged()
        }
        certificateViewModel.userNotice.observe(viewLifecycleOwner) { notice ->
            if (notice != null) showImportError(notice.text)
        }

        // First open: auto-import + setDefault for bundled assets/certs/*.pem (no UI change)
        certificateViewModel.hasLoaded.observe(viewLifecycleOwner) { loaded ->
            if (loaded == true) {
                certificateViewModel.seedBundledAssetDefaultsIfNeeded()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                mainViewModel.connectedDevice.collect { }
            }
        }
    }

    private fun labelFor(type: CertType): String =
        when (type) {
            CertType.ROOT -> getString(R.string.cbap_root_certificate)
            CertType.FACTORY -> getString(R.string.cbap_factory_certificate)
            CertType.BATCH -> getString(R.string.cbap_batch_certificate)
            CertType.DEVICE -> getString(R.string.cbap_device_certificate)
            CertType.PRIVATE_KEY -> getString(R.string.cbap_private_key)
        }

    private fun handleSelectedCert(
        uri: Uri,
        type: CertType,
    ) {
        val name = queryDisplayName(uri) ?: uri.lastPathSegment ?: "certificate"
        if (!name.endsWith(".pem", ignoreCase = true)) {
            showImportError(getString(R.string.cbap_pem_files_only))
            return
        }
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            // Store only — no chain validation here (validated on back to Home)
            val outcome =
                withContext(Dispatchers.IO) {
                    CertificateImport.import(appContext, uri, type, name)
                }
            outcome
                .onSuccess { stored ->
                    certificateViewModel.add(
                        CertificateItem(type, stored.uri, stored.name, stored.sizeBytes, false),
                    )
                }.onFailure { error ->
                    showImportError(error.message ?: getString(R.string.cbap_certificate_import_failed))
                }
        }
    }

    private fun showImportError(message: String) {
        AlertDialog
            .Builder(requireContext())
            .setTitle(getString(R.string.cbap_certificate_import_failed))
            .setMessage(message)
            .setPositiveButton(getString(R.string.cbap_confirmed), null)
            .show()
    }

    private fun queryDisplayName(uri: Uri): String? =
        try {
            requireContext().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            }
        } catch (e: Exception) {
            Timber.w(e, "queryDisplayName failed")
            null
        }

    private fun showTypeChooser() {
        val sheet = CbapCertificateBottomSheetFragment.newInstance()
        sheet.listener =
            object : CbapCertificateBottomSheetFragment.Listener {
                override fun onFactoryCertificate() = launchCertPicker(CertType.FACTORY)

                override fun onBatchCertificate() = launchCertPicker(CertType.BATCH)

                override fun onDeviceCertificate() = launchCertPicker(CertType.DEVICE)

                override fun onPrivateKey() = launchCertPicker(CertType.PRIVATE_KEY)

                override fun onCancel() {
                    Timber.i("Certificate type chooser cancelled")
                }

                override fun onRootCertificate() {
                    launchCertPicker(CertType.ROOT)
                }
            }
        sheet.show(
            parentFragmentManager,
            CbapCertificateBottomSheetFragment::class.java.simpleName,
        )
    }

    private fun launchCertPicker(type: CertType) {
        certificateViewModel.pendingAddType = type
        val prefs = requireContext().getSharedPreferences("cert_prefs", android.content.Context.MODE_PRIVATE)
        val typeIdx =
            when (type) {
                CertType.FACTORY -> 0
                CertType.BATCH -> 1
                CertType.DEVICE -> 2
                CertType.PRIVATE_KEY -> 3
                CertType.ROOT -> -1 // Not offered in the chooser
            }
        prefs.edit { putInt("last_add_type_idx", typeIdx) }
        openCert.launch(CERT_MIME_TYPES)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onResume() {
        super.onResume()
        certificateViewModel.seedBundledAssetDefaultsIfNeeded()
    }

    companion object {
        private val CERT_MIME_TYPES =
            arrayOf(
                "application/pkix-cert",
                "application/x-x509-ca-cert",
                "application/x-pem-file",
                "application/octet-stream",
                "text/plain",
                "*/*",
            )
    }
}
