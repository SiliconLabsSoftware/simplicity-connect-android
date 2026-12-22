package com.siliconlabs.bledemo.features.demo.cbap.ui.views

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.siliconlabs.bledemo.databinding.DialogCbapLocationInfoBinding
import com.siliconlabs.bledemo.features.demo.cbap.base.BaseDialogFragment

class LocationInfoDialog : BaseDialogFragment() {
    private var _binding: DialogCbapLocationInfoBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = DialogCbapLocationInfoBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnOk.setOnClickListener { dismiss() }
    }
}
