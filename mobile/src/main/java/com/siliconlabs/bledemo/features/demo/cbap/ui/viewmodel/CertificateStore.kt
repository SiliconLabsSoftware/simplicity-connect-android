package com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel

import timber.log.Timber

/** Defaults for the CBAP+ Full role. All five materials are required. */
object CertificateStore {
    @Volatile private var _defaultRoot: CertificateItem? = null

    @Volatile private var _defaultFactory: CertificateItem? = null

    @Volatile private var _defaultBatch: CertificateItem? = null

    @Volatile private var _defaultDevice: CertificateItem? = null

    @Volatile private var _defaultDevicePrivateKey: CertificateItem? = null

    @Volatile private var initialized: Boolean = false

    var defaultRoot: CertificateItem?
        get() = _defaultRoot
        set(value) {
            _defaultRoot = value
            Timber.i("[CertStore] defaultRoot -> %s", value?.name)
        }

    var defaultFactory: CertificateItem?
        get() = _defaultFactory
        set(value) {
            _defaultFactory = value
            Timber.i("[CertStore] defaultFactory -> %s", value?.name)
        }

    var defaultBatch: CertificateItem?
        get() = _defaultBatch
        set(value) {
            _defaultBatch = value
            Timber.i("[CertStore] defaultBatch -> %s", value?.name)
        }

    var defaultDevice: CertificateItem?
        get() = _defaultDevice
        set(value) {
            _defaultDevice = value
            Timber.i("[CertStore] defaultDevice -> %s", value?.name)
        }

    var defaultDevicePrivateKey: CertificateItem?
        get() = _defaultDevicePrivateKey
        set(value) {
            _defaultDevicePrivateKey = value
            Timber.i("[CertStore] defaultDevicePrivateKey -> %s", value?.name)
        }

    /** True only when ROOT, FACTORY, BATCH, DEVICE, and private key are all set as defaults. */
    val hasAllDefaults: Boolean
        get() =
            _defaultRoot != null &&
                _defaultFactory != null &&
                _defaultBatch != null &&
                _defaultDevice != null &&
                _defaultDevicePrivateKey != null

    val missingDefaultsDescription: String
        get() {
            val m = mutableListOf<String>()
            if (_defaultRoot == null) m += "ROOT"
            if (_defaultFactory == null) m += "FACTORY"
            if (_defaultBatch == null) m += "BATCH"
            if (_defaultDevice == null) m += "DEVICE"
            if (_defaultDevicePrivateKey == null) m += "private key"
            return m.joinToString(", ")
        }

    fun initializeIfAvailable(load: (CertType) -> CertificateItem?) {
        if (initialized) return
        _defaultRoot = runCatching { load(CertType.ROOT) }.getOrNull()
        _defaultFactory = runCatching { load(CertType.FACTORY) }.getOrNull()
        _defaultBatch = runCatching { load(CertType.BATCH) }.getOrNull()
        _defaultDevice = runCatching { load(CertType.DEVICE) }.getOrNull()
        _defaultDevicePrivateKey = runCatching { load(CertType.PRIVATE_KEY) }.getOrNull()
        initialized = true
    }
}
