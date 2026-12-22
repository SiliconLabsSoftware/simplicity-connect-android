package com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CertificateImport
import com.siliconlabs.bledemo.features.demo.cbap.data.AppDatabase
import com.siliconlabs.bledemo.features.demo.cbap.data.CertificateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

data class UserNotice(
    val id: Long,
    val text: String,
)

data class CertificateItem(
    val type: CertType,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long?,
    val statusDefault: Boolean,
    val fromAssets: Boolean = false,
)

enum class CertType {
    ROOT,
    FACTORY,
    BATCH,
    DEVICE,
    PRIVATE_KEY,
    ;

    fun dbKey(): String = name
}

class CertificateViewModel : ViewModel() {
    private val _items = MutableLiveData<List<CertificateItem>>(emptyList())
    val items: LiveData<List<CertificateItem>> = _items

    private val _defaultRoot = MutableLiveData<CertificateItem?>(null)
    val defaultRoot: LiveData<CertificateItem?> = _defaultRoot
    private val _defaultFactory = MutableLiveData<CertificateItem?>(null)
    val defaultFactory: LiveData<CertificateItem?> = _defaultFactory
    private val _defaultBatch = MutableLiveData<CertificateItem?>(null)
    val defaultBatch: LiveData<CertificateItem?> = _defaultBatch
    private val _defaultDevice = MutableLiveData<CertificateItem?>(null)
    val defaultDevice: LiveData<CertificateItem?> = _defaultDevice
    private val _defaultDevicePrivateKey = MutableLiveData<CertificateItem?>(null)
    val defaultDevicePrivateKey: LiveData<CertificateItem?> = _defaultDevicePrivateKey

    /** True after the first DB load completes (avoids treating "not loaded yet" as empty). */
    private val _hasLoaded = MutableLiveData(false)
    val hasLoaded: LiveData<Boolean> = _hasLoaded

    private var repo: CertificateRepository? = null
    private var appContext: Context? = null
    private val _userNotice = MutableLiveData<UserNotice>()
    val userNotice: LiveData<UserNotice> = _userNotice

    /** Survives Activity Result recreation while the SAF picker is open. */
    var pendingAddType: CertType? = null

    private val assetSeedMutex = Mutex()

    fun init(appContext: Context) {
        this.appContext = appContext.applicationContext
        if (repo != null) return
        val db = AppDatabase.get(appContext)
        repo = CertificateRepository(db.certificateDao(), appContext.contentResolver)
        viewModelScope.launch(Dispatchers.IO) {
            val loaded =
                repo!!
                    .loadAll()
                    .mapNotNull { e ->
                        val type = parseType(e.type) ?: return@mapNotNull null
                        CertificateItem(
                            type,
                            e.uri.toUri(),
                            e.name,
                            e.sizeBytes,
                            e.isDefault,
                            e.fromAssets,
                        )
                    }
            // After destructive DB migration, allow asset seed to run again
            if (loaded.isEmpty()) {
                appContext
                    ?.getSharedPreferences(CERT_PREFS, Context.MODE_PRIVATE)
                    ?.edit { putBoolean(PREF_ASSETS_DEFAULT_CERTS_SEEDED, false) }
            }
            // Heal rows where defaults were lost (e.g. prior add/setDefault race)
            val list = sort(repairMissingDefaultFlags(loaded))
            withContext(Dispatchers.Main) {
                _items.value = list
                applyDefaultsFrom(list)
                _hasLoaded.value = true
            }
        }
    }

    /**
     * One-time seed: locate bundled `*.pem` under assets/certs, validate the five
     * required materials, then add + setDefault. No-op when already seeded, when
     * defaults already exist, or when any file/validation fails (manual flow unchanged).
     */
    fun seedBundledAssetDefaultsIfNeeded() {
        val ctx = appContext ?: return
        if (_hasLoaded.value != true) return
        viewModelScope.launch {
            assetSeedMutex.withLock {
                seedBundledAssetDefaults(ctx.applicationContext)
            }
        }
    }

    private suspend fun seedBundledAssetDefaults(ctx: Context) {
        val prefs = ctx.getSharedPreferences(CERT_PREFS, Context.MODE_PRIVATE)
        // One-time only: after first seed, never re-import assets (user may replace/delete them).
        // Back-nav / Home routing must depend on current defaults, not asset presence.
        if (prefs.getBoolean(PREF_ASSETS_DEFAULT_CERTS_SEEDED, false)) {
            Timber.i("[VM] Bundled asset certs already seeded — skip")
            return
        }
        if (CertificateStore.hasAllDefaults) {
            // Defaults already restored from DB (e.g. user-replaced root) — do not overwrite
            prefs.edit { putBoolean(PREF_ASSETS_DEFAULT_CERTS_SEEDED, true) }
            Timber.i("[VM] Defaults already present — mark asset seed complete (no overwrite)")
            return
        }

        val assets = ctx.assets
        val pemFiles =
            withContext(Dispatchers.IO) {
                runCatching { assets.list(ASSETS_CERTS_DIR)?.filter { it.endsWith(".pem", true) } }
                    .getOrNull()
                    .orEmpty()
            }
        if (pemFiles.isEmpty()) {
            Timber.w("[VM] No .pem files under assets/%s — skip seed", ASSETS_CERTS_DIR)
            return
        }
        Timber.i("[VM] Found asset PEMs: %s", pemFiles.joinToString())

        data class Bundled(
            val type: CertType,
            val logicalName: String,
            val assetFile: String,
            val bytes: ByteArray,
        )

        val bundled = ArrayList<Bundled>(BUNDLED_DEFAULT_CERTS.size)
        for ((type, logicalName) in BUNDLED_DEFAULT_CERTS) {
            val assetFile = pemFiles.firstOrNull { it.endsWith(logicalName, ignoreCase = true) }
            if (assetFile == null) {
                Timber.w("[VM] Missing bundled cert asset for %s (%s)", type, logicalName)
                return
            }
            val bytes =
                withContext(Dispatchers.IO) {
                    runCatching { assets.open("$ASSETS_CERTS_DIR/$assetFile").use { it.readBytes() } }
                        .getOrNull()
                }
            if (bytes == null || bytes.isEmpty()) {
                Timber.w("[VM] Could not read assets/%s/%s", ASSETS_CERTS_DIR, assetFile)
                return
            }
            bundled += Bundled(type, logicalName, assetFile, bytes)
        }

        // Import + persist default sequentially (await DB) so isDefault survives CBAP re-entry
        for (entry in bundled) {
            if (defaultItemFor(entry.type) != null) continue
            val stored =
                withContext(Dispatchers.IO) {
                    CertificateImport.importBytes(ctx, entry.bytes, entry.type, entry.logicalName)
                }.getOrElse { error ->
                    Timber.e(
                        error,
                        "[VM] Bundled cert validation failed for %s (%s)",
                        entry.type,
                        entry.assetFile,
                    )
                    return
                }
            val item =
                CertificateItem(
                    type = entry.type,
                    uri = stored.uri,
                    name = stored.name,
                    sizeBytes = stored.sizeBytes,
                    statusDefault = true,
                    fromAssets = true,
                )
            val r = repo
            if (r == null) {
                Timber.w("[VM] Certificate repo missing during asset seed")
                return
            }
            withContext(Dispatchers.IO) {
                // Insert already marked default — avoids race with fire-and-forget add+setDefault
                r.add(
                    item.type.dbKey(),
                    item.uri,
                    item.name,
                    item.sizeBytes,
                    isDefault = true,
                    fromAssets = true,
                )
            }
            withContext(Dispatchers.Main) {
                addToItems(item)
                applyDefaultInMemory(item)
            }
        }

        if (!CertificateStore.hasAllDefaults) {
            Timber.w("[VM] Bundled asset seed incomplete — will retry on next open")
            return
        }
        prefs.edit { putBoolean(PREF_ASSETS_DEFAULT_CERTS_SEEDED, true) }
        Timber.i("[VM] Bundled asset certificates imported and set as defaults")
    }

    private fun defaultItemFor(type: CertType): CertificateItem? =
        when (type) {
            CertType.ROOT -> CertificateStore.defaultRoot
            CertType.FACTORY -> CertificateStore.defaultFactory
            CertType.BATCH -> CertificateStore.defaultBatch
            CertType.DEVICE -> CertificateStore.defaultDevice
            CertType.PRIVATE_KEY -> CertificateStore.defaultDevicePrivateKey
        }

    fun add(item: CertificateItem) {
        addToItems(item)
        repo?.let { r ->
            viewModelScope.launch(Dispatchers.IO) {
                r.add(
                    item.type.dbKey(),
                    item.uri,
                    item.name,
                    item.sizeBytes,
                    isDefault = false,
                    fromAssets = item.fromAssets,
                )
            }
        }
    }

    private fun addToItems(item: CertificateItem) {
        val current = _items.value.orEmpty().toMutableList()
        if (current.any { it.uri == item.uri }) {
            Timber.d("[VM] add skipped: duplicate uri=%s", item.uri)
            return
        }
        current.add(item)
        _items.value = sort(current)
    }

    fun removeByUri(uri: Uri) {
        deleteStoredFile(uri)
        // Do not re-seed assets here — user may be replacing an asset-loaded default.
        clearDefaultIfMatches(uri)
        _items.value = sort(_items.value.orEmpty().filterNot { it.uri == uri })
        refreshDefaultFlags()
        repo?.let { r -> viewModelScope.launch(Dispatchers.IO) { r.removeByUri(uri) } }
    }

    fun clearAll() {
        _items.value.orEmpty().forEach { deleteStoredFile(it.uri) }
        _items.value = emptyList()
        clearAllDefaults()
        repo?.let { r -> viewModelScope.launch(Dispatchers.IO) { r.clearAll() } }
    }

    fun setDefault(item: CertificateItem) {
        Timber.d("[VM] setDefault: type=%s uri=%s", item.type, item.uri)
        // Apply in memory first so UI / CertificateStore track the new default immediately,
        // then persist; chain validation runs only when leaving Certificate → Home.
        applyDefaultInMemory(item)
        viewModelScope.launch(Dispatchers.IO) {
            repo?.setDefault(item.type.dbKey(), item.uri)
        }
    }

    private fun applyDefaultInMemory(item: CertificateItem) {
        when (item.type) {
            CertType.ROOT -> {
                _defaultRoot.value = item
                CertificateStore.defaultRoot = item
            }

            CertType.FACTORY -> {
                _defaultFactory.value = item
                CertificateStore.defaultFactory = item
            }

            CertType.BATCH -> {
                _defaultBatch.value = item
                CertificateStore.defaultBatch = item
            }

            CertType.DEVICE -> {
                _defaultDevice.value = item
                CertificateStore.defaultDevice = item
            }

            CertType.PRIVATE_KEY -> {
                _defaultDevicePrivateKey.value = item
                CertificateStore.defaultDevicePrivateKey = item
            }
        }
        refreshDefaultFlags()
    }

    /**
     * If a type has exactly one cert and no isDefault row, promote it.
     * Repairs DB state left by a prior add/setDefault race without changing multi-cert choices.
     */
    private suspend fun repairMissingDefaultFlags(list: List<CertificateItem>): List<CertificateItem> {
        val r = repo ?: return list
        val result = list.toMutableList()
        for (type in CertType.values()) {
            val indices = result.withIndex().filter { it.value.type == type }
            if (indices.isEmpty()) continue
            if (indices.any { it.value.statusDefault }) continue
            if (indices.size != 1) continue
            val index = indices[0].index
            val item = result[index]
            runCatching {
                r.setDefault(type.dbKey(), item.uri)
                result[index] = item.copy(statusDefault = true)
                Timber.i("[VM] Restored missing default flag for %s (%s)", type, item.name)
            }.onFailure {
                Timber.w(it, "[VM] Failed to restore default flag for %s", type)
            }
        }
        return result
    }

    private fun deleteStoredFile(uri: Uri) {
        if (uri.scheme == "file") {
            runCatching { uri.path?.let { File(it).delete() } }
        }
    }

    private fun applyDefaultsFrom(list: List<CertificateItem>) {
        fun resolve(type: CertType): CertificateItem? = list.find { it.type == type && it.statusDefault }

        val root = resolve(CertType.ROOT)
        val factory = resolve(CertType.FACTORY)
        val batch = resolve(CertType.BATCH)
        val device = resolve(CertType.DEVICE)
        val key = resolve(CertType.PRIVATE_KEY)

        _defaultRoot.value = root
        _defaultFactory.value = factory
        _defaultBatch.value = batch
        _defaultDevice.value = device
        _defaultDevicePrivateKey.value = key

        CertificateStore.defaultRoot = root
        CertificateStore.defaultFactory = factory
        CertificateStore.defaultBatch = batch
        CertificateStore.defaultDevice = device
        CertificateStore.defaultDevicePrivateKey = key
    }

    private fun clearDefaultIfMatches(uri: Uri) {
        if (_defaultRoot.value?.uri == uri) {
            _defaultRoot.value = null
            CertificateStore.defaultRoot = null
        }
        if (_defaultFactory.value?.uri == uri) {
            _defaultFactory.value = null
            CertificateStore.defaultFactory = null
        }
        if (_defaultBatch.value?.uri == uri) {
            _defaultBatch.value = null
            CertificateStore.defaultBatch = null
        }
        if (_defaultDevice.value?.uri == uri) {
            _defaultDevice.value = null
            CertificateStore.defaultDevice = null
        }
        if (_defaultDevicePrivateKey.value?.uri == uri) {
            _defaultDevicePrivateKey.value = null
            CertificateStore.defaultDevicePrivateKey = null
        }
    }

    private fun clearAllDefaults() {
        _defaultRoot.value = null
        _defaultFactory.value = null
        _defaultBatch.value = null
        _defaultDevice.value = null
        _defaultDevicePrivateKey.value = null
        CertificateStore.defaultRoot = null
        CertificateStore.defaultFactory = null
        CertificateStore.defaultBatch = null
        CertificateStore.defaultDevice = null
        CertificateStore.defaultDevicePrivateKey = null
    }

    private fun refreshDefaultFlags() {
        val rootUri = _defaultRoot.value?.uri
        val factoryUri = _defaultFactory.value?.uri
        val batchUri = _defaultBatch.value?.uri
        val deviceUri = _defaultDevice.value?.uri
        val keyUri = _defaultDevicePrivateKey.value?.uri
        _items.value =
            sort(
                _items.value.orEmpty().map { c ->
                    val isDefault =
                        when (c.type) {
                            CertType.ROOT -> c.uri == rootUri
                            CertType.FACTORY -> c.uri == factoryUri
                            CertType.BATCH -> c.uri == batchUri
                            CertType.DEVICE -> c.uri == deviceUri
                            CertType.PRIVATE_KEY -> c.uri == keyUri
                        }
                    if (c.statusDefault == isDefault) c else c.copy(statusDefault = isDefault)
                },
            )
    }

    private fun sort(list: List<CertificateItem>) =
        list.sortedWith(
            compareBy<CertificateItem> { typeOrder(it.type) }
                .thenByDescending { it.statusDefault }
                .thenBy { it.name.lowercase() },
        )

    private fun typeOrder(t: CertType) =
        when (t) {
            CertType.ROOT -> 0
            CertType.FACTORY -> 1
            CertType.BATCH -> 2
            CertType.DEVICE -> 3
            CertType.PRIVATE_KEY -> 4
        }

    private fun parseType(raw: String): CertType? =
        when (raw.uppercase()) {
            "ROOT" -> CertType.ROOT

            "FACTORY" -> CertType.FACTORY

            "BATCH" -> CertType.BATCH

            "DEVICE" -> CertType.DEVICE

            "PRIVATE_KEY" -> CertType.PRIVATE_KEY

            // Drop legacy CBAP+ APP entries
            "APP" -> null

            else -> null
        }

    companion object {
        private const val CERT_PREFS = "cert_prefs"
        private const val PREF_ASSETS_DEFAULT_CERTS_SEEDED = "assets_default_certs_seeded"
        private const val ASSETS_CERTS_DIR = "certs"

        // Logical names (matched via endsWith against assets/certs/*.pem).
        private val BUNDLED_DEFAULT_CERTS =
            listOf(
                CertType.ROOT to "root_certificate.pem",
                CertType.FACTORY to "factory_certificate.pem",
                CertType.BATCH to "batch_certificate.pem",
                CertType.DEVICE to "device_certificate.pem",
                CertType.PRIVATE_KEY to "device_private_key.pem",
            )
    }
}
