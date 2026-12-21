package com.siliconlabs.bledemo.features.demo.matter_demo.utils

import android.content.Context
import chip.devicecontroller.ChipDeviceController
import chip.devicecontroller.ControllerParams
import chip.devicecontroller.GetConnectedDeviceCallbackJni.GetConnectedDeviceCallback
import chip.devicecontroller.ICDCheckInDelegate
import chip.devicecontroller.ICDClientInfo
import chip.devicecontroller.ReportCallback
import chip.devicecontroller.model.ChipAttributePath
import chip.devicecontroller.model.ChipEventPath
import chip.devicecontroller.model.NodeState
import chip.platform.AndroidBleManager
import chip.platform.AndroidChipPlatform
import chip.platform.AndroidNfcCommissioningManager
import chip.platform.ChipMdnsCallbackImpl
import chip.platform.DiagnosticDataProviderImpl
import chip.platform.NsdManagerServiceBrowser
import chip.platform.NsdManagerServiceResolver
import chip.platform.PreferencesConfigurationManager
import chip.platform.PreferencesKeyValueStoreManager
import com.siliconlabs.bledemo.features.demo.matter_demo.attestation.ExampleAttestationTrustStoreDelegate
import com.siliconlabs.bledemo.utils.CustomToastManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object ChipClient {
    private val TAG = ChipClient::class.java.classes.toString()
    private lateinit var chipDeviceController: ChipDeviceController
    private lateinit var androidPlatform: AndroidChipPlatform
    private const val VENDOR_ID = 0xFFF4

    // Basic Information / ClusterRevision on the root endpoint: mandatory on every Matter device.
    private const val PROBE_ENDPOINT_ID = 0
    private const val BASIC_INFORMATION_CLUSTER_ID = 0x0028L
    private const val CLUSTER_REVISION_ATTRIBUTE_ID = 0xFFFDL
    private const val PROBE_CONNECT_TIMEOUT_MS = 8_000L
    private const val PROBE_READ_TIMEOUT_MS = 5_000L
    private const val PROBE_READ_GRACE_MS = 2_000L

    private var icdCheckInCallback: ICDCheckInCallback? = null
    private var androidNfcCommissioningManager: AndroidNfcCommissioningManager =
        AndroidNfcCommissioningManager()

    /**
     * Serializes Matter session setup. Concurrent getConnectedDevicePointer calls for the same or
     * different nodes can crash libCHIPController during address resolution callbacks.
     */
    private val connectionMutex = Mutex()

    fun getDeviceController(context: Context): ChipDeviceController {
        getAndroidChipPlatform(context)

        if (!this::chipDeviceController.isInitialized) {
            chipDeviceController =
                ChipDeviceController(
                    ControllerParams
                        .newBuilder()
                        .setControllerVendorId(VENDOR_ID)
                        .setEnableServerInteractions(true)
                        .build(),
                )
            chipDeviceController.setAttestationTrustStoreDelegate(
                ExampleAttestationTrustStoreDelegate(chipDeviceController),
            )
            chipDeviceController.setICDCheckInDelegate(
                object : ICDCheckInDelegate {
                    override fun onCheckInComplete(info: ICDClientInfo) {
                        Timber.tag(TAG).d("onCheckInComplete : $info")
                        icdCheckInCallback?.notifyCheckInMessage(info)
                    }

                    override fun onKeyRefreshNeeded(info: ICDClientInfo): ByteArray? {
                        Timber.tag(TAG).d("onKeyRefreshNeeded : $info")
                        return null
                    }

                    override fun onKeyRefreshDone(errorCode: Long) {
                        Timber.tag(TAG).d("onKeyRefreshDone : $errorCode")
                    }
                },
            )
        }
        return chipDeviceController
    }

    fun setICDCheckInCallback(callback: ICDCheckInCallback) {
        icdCheckInCallback = callback
    }

    fun startDnssd(context: Context) {
        if (!this::chipDeviceController.isInitialized) {
            getDeviceController(context)
        } else {
            chipDeviceController.startDnssd()
        }
    }

    fun stopDnssd(context: Context) {
        if (!this::chipDeviceController.isInitialized) {
            getDeviceController(context)
        }
        chipDeviceController.stopDnssd()
    }

    fun getAndroidChipPlatform(context: Context?): AndroidChipPlatform {
        if (!this::androidPlatform.isInitialized && context != null) {
            ChipDeviceController.loadJni()
            androidPlatform =
                AndroidChipPlatform(
                    AndroidBleManager(context),
                    androidNfcCommissioningManager,
                    PreferencesKeyValueStoreManager(context),
                    PreferencesConfigurationManager(context),
                    NsdManagerServiceResolver(
                        context,
                        NsdManagerServiceResolver.NsdManagerResolverAvailState(),
                    ),
                    NsdManagerServiceBrowser(context),
                    ChipMdnsCallbackImpl(),
                    DiagnosticDataProviderImpl(context),
                )
        }
        return androidPlatform
    }

    private fun showMessage(
        msg: String,
        context: Context,
    ) {
        //  Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        CustomToastManager.show(
            context,
            msg,
            5000,
        )
    }

    /* suspend fun getConnectedDevicePointer(context: Context, nodeId: Long): Long {
         // TODO (#21539) This is a memory leak because we currently never call releaseConnectedDevicePointer
         // once we are done with the returned device pointer. Memory leak was introduced since the refactor
         // that introduced it was very large in order to fix a use after free, which was considered to be
         // worse than the memory leak that was introduced.

         return suspendCancellableCoroutine { continuation ->
             getDeviceController(context).getConnectedDevicePointer(
                 nodeId,
                 object : GetConnectedDeviceCallbackJni.GetConnectedDeviceCallback {
                     override fun onDeviceConnected(devicePointer: Long) {
                         Timber.tag(TAG).d("Got connected device pointer")
                         continuation.resume(devicePointer)
                     }

                     override fun onConnectionFailure(nodeId: Long, error: Exception) {
                         val errorMessage = "Unable to get connected device with nodeId $nodeId"
                         Timber.tag(TAG).e(error, errorMessage)
                         continuation.resumeWithException(IllegalStateException(errorMessage))
                     }
                 }
             )

         }
     }*/

    suspend fun getConnectedDevicePointer(
        context: Context,
        nodeId: Long,
    ): Long =
        connectionMutex.withLock {
            awaitConnectedDevicePointer(context, nodeId)
        }

    /**
     * Reports whether [nodeId] currently answers on the network.
     *
     * A device pointer alone is not proof of reachability: the controller hands back its cached
     * CASE session without any traffic, and a device that was unplugged never tells the controller
     * that the session died. Reachability therefore has to be confirmed with a real interaction, so
     * this reads a mandatory attribute and treats a missing response as offline. The failed read
     * also makes the stack mark the stale session defunct, so the next probe re-resolves the node.
     */
    suspend fun probeDeviceConnection(
        context: Context,
        nodeId: Long,
    ): Boolean {
        val devicePointer =
            try {
                // The timeout is applied inside the lock so queueing behind another probe cannot be
                // mistaken for an unreachable device.
                connectionMutex.withLock {
                    withTimeoutOrNull(PROBE_CONNECT_TIMEOUT_MS) {
                        awaitConnectedDevicePointer(context, nodeId)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Device probe could not reach nodeId $nodeId")
                null
            }
        if (devicePointer == null) {
            return false
        }

        var readCompleted = false
        try {
            val reachable =
                withTimeoutOrNull(PROBE_READ_TIMEOUT_MS + PROBE_READ_GRACE_MS) {
                    awaitProbeRead(context, devicePointer, nodeId)
                }
            readCompleted = reachable != null
            return reachable == true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Device probe read failed for nodeId $nodeId")
            return false
        } finally {
            // Only safe once the read is done; the stack still owns the pointer while it is in flight.
            if (readCompleted) {
                releaseDevicePointer(context, devicePointer)
            }
        }
    }

    private suspend fun awaitProbeRead(
        context: Context,
        devicePointer: Long,
        nodeId: Long,
    ): Boolean =
        suspendCancellableCoroutine { continuation ->
            val resumed = AtomicBoolean(false)
            val finish = { reachable: Boolean ->
                if (resumed.compareAndSet(false, true) && continuation.isActive) {
                    continuation.resume(reachable)
                }
            }
            val callback =
                object : ReportCallback {
                    override fun onError(
                        attributePath: ChipAttributePath?,
                        eventPath: ChipEventPath?,
                        e: java.lang.Exception,
                    ) {
                        Timber.tag(TAG).w(e, "Probe read reported an error for nodeId $nodeId")
                        finish(false)
                    }

                    override fun onReport(nodeState: NodeState?) {
                        finish(true)
                    }

                    override fun onDone() {
                        finish(false)
                    }
                }
            try {
                getDeviceController(context).readAttributePath(
                    callback,
                    devicePointer,
                    listOf(
                        ChipAttributePath.newInstance(
                            PROBE_ENDPOINT_ID,
                            BASIC_INFORMATION_CLUSTER_ID,
                            CLUSTER_REVISION_ATTRIBUTE_ID,
                        ),
                    ),
                    PROBE_READ_TIMEOUT_MS.toInt(),
                )
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Could not start probe read for nodeId $nodeId")
                finish(false)
            }
        }

    private fun releaseDevicePointer(
        context: Context,
        devicePointer: Long,
    ) {
        try {
            getDeviceController(context).releaseConnectedDevicePointer(devicePointer)
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Failed to release device pointer")
        }
    }

    private suspend fun awaitConnectedDevicePointer(
        context: Context,
        nodeId: Long,
    ): Long =
        suspendCancellableCoroutine { continuation ->
            try {
                getDeviceController(context).getConnectedDevicePointer(
                    nodeId,
                    object : GetConnectedDeviceCallback {
                        override fun onDeviceConnected(devicePointer: Long) {
                            Timber.tag(TAG).d("Got connected device pointer for nodeId $nodeId")
                            if (continuation.isActive) {
                                continuation.resume(devicePointer)
                            }
                        }

                        override fun onConnectionFailure(
                            nodeId: Long,
                            error: Exception?,
                        ) {
                            val errorMessage = "Unable to get connected device with nodeId $nodeId"
                            Timber.tag(TAG).e(error, errorMessage)
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    IllegalStateException(errorMessage, error),
                                )
                            }
                        }
                    },
                )
            } catch (e: Exception) {
                val errorMessage = "Failed to initiate connection for nodeId $nodeId"
                Timber.tag(TAG).e(e, errorMessage)
                if (continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }
        }
}
