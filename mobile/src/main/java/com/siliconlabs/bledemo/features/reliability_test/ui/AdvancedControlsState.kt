package com.siliconlabs.bledemo.features.reliability_test.ui

import com.siliconlabs.bledemo.features.reliability_test.data.CONNECT_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.DISCONNECT_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.DISCOVER_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.DiscoveredGattService
import com.siliconlabs.bledemo.features.reliability_test.data.GattOperationChoice
import com.siliconlabs.bledemo.features.reliability_test.data.GattSupportedOperations
import com.siliconlabs.bledemo.features.reliability_test.data.PayloadMode
import com.siliconlabs.bledemo.features.reliability_test.data.SCAN_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.StopCondition
import com.siliconlabs.bledemo.features.reliability_test.data.TestUtils
import com.siliconlabs.bledemo.features.reliability_test.data.WriteMethod

/** Advanced controls (Extras) on the Configuration screen. */
data class AdvancedControlsState(
    val extrasEnabled: Boolean = false,
    val scanTimeoutMs: String = SCAN_TIMEOUT_MS.toString(),
    val discoverTimeoutMs: String = DISCOVER_TIMEOUT_MS.toString(),
    val connectTimeoutMs: String = CONNECT_TIMEOUT_MS.toString(),
    val disconnectTimeoutMs: String = DISCONNECT_TIMEOUT_MS.toString(),
    val stopCondition: StopCondition = StopCondition.CONTINUE_ON_FAIL,
    val consecutiveFailLimit: String = "3",
    val connectRetryCount: String = "0",
    /** Capability set derived from [operationCharUuid]. */
    val operation: GattSupportedOperations = GattSupportedOperations.WRITE,
    /** User-selected radio among capabilities supported by [operationCharUuid]. */
    val selectedOperation: GattOperationChoice = GattOperationChoice.WRITE,
    val writeMethod: WriteMethod = WriteMethod.WITH_RESPONSE,
    val operationCharUuid: String = "",
    /** Service that owns [operationCharUuid]; blank until a characteristic is picked. */
    val operationServiceUuid: String = "",
    val payloadMode: PayloadMode = PayloadMode.RANDOM,
    val fixedHexPayload: String = "",
    val payloadSeed: String = "0",
)

/** One selectable characteristic in Advanced controls, with the service that owns it. */
data class AdvancedCharOption(
    val serviceUuid: String,
    val charUuid: String,
) {
    /** Dropdown label; the service UUID is added only when it disambiguates services. */
    fun label(multiService: Boolean): String = if (multiService) "$charUuid  [service ${serviceUuid.take(8)}]" else charUuid
}

/** Result of resolving the Advanced characteristic + operation selection. */
data class AdvancedCharSelection(
    val charUuid: String,
    val serviceUuid: String,
    val support: GattSupportedOperations?,
    val selectedOperation: GattOperationChoice,
)

/**
 * Every characteristic discovered on the device, across all services (not only the
 * Custom test's selected service), in discovery order.
 */
fun advancedCharOptions(services: List<DiscoveredGattService>): List<AdvancedCharOption> =
    services
        .flatMap { service ->
            service.allCharacteristicUuids().map { AdvancedCharOption(service.serviceUuid, it) }
        }.distinctBy { TestUtils.normalizeUuid(it.serviceUuid) to TestUtils.normalizeUuid(it.charUuid) }

/**
 * True only when the same characteristic UUID appears under more than one service, i.e. when the
 * "[service ...]" suffix is needed to tell dropdown entries apart. Labels are used to map the
 * selection back to its option, so they must stay unique.
 */
fun hasMultipleCharServices(options: List<AdvancedCharOption>): Boolean =
    options
        .groupBy { TestUtils.normalizeUuid(it.charUuid) }
        .values
        .any { sameChar -> sameChar.map { TestUtils.normalizeUuid(it.serviceUuid) }.distinct().size > 1 }

/** Supported operations for [charUuid] on [serviceUuid], or null when unknown. */
fun supportedOperationsForChar(
    services: List<DiscoveredGattService>,
    serviceUuid: String,
    charUuid: String,
): GattSupportedOperations? {
    if (charUuid.isBlank()) return null
    val normalizedService = TestUtils.normalizeUuid(serviceUuid)
    val normalizedChar = TestUtils.normalizeUuid(charUuid)
    val service =
        services.firstOrNull {
            TestUtils.normalizeUuid(it.serviceUuid) == normalizedService
        } ?: return services.firstNotNullOfOrNull { it.operationSupportFor(normalizedChar) }
    return service.operationSupportFor(normalizedChar)
}

/** Keep [current] when still supported by [support]; otherwise pick the first available choice. */
fun resolveSelectedOperation(
    support: GattSupportedOperations?,
    current: GattOperationChoice,
): GattOperationChoice {
    val available = support?.availableChoices().orEmpty()
    if (available.isEmpty()) return current
    return current.takeIf { it in available } ?: available.first()
}

/**
 * Resolves characteristic + owning service + derived capability set + radio selection.
 * Keeps the current pick when it still exists; otherwise prefers a characteristic of
 * [preferredServiceUuid], then the first discovered one.
 */
fun resolveAdvancedCharSelection(
    services: List<DiscoveredGattService>,
    preferredServiceUuid: String?,
    currentUuid: String,
    currentServiceUuid: String,
    currentSelectedOperation: GattOperationChoice,
): AdvancedCharSelection {
    val options = advancedCharOptions(services)
    val normalizedChar = currentUuid.takeIf { it.isNotBlank() }?.let { TestUtils.normalizeUuid(it) }
    val normalizedService =
        currentServiceUuid
            .takeIf { it.isNotBlank() }
            ?.let { TestUtils.normalizeUuid(it) }
    val preferred = preferredServiceUuid?.let { TestUtils.normalizeUuid(it) }

    val chosen =
        options.firstOrNull {
            normalizedChar != null &&
                TestUtils.normalizeUuid(it.charUuid) == normalizedChar &&
                (normalizedService == null || TestUtils.normalizeUuid(it.serviceUuid) == normalizedService)
        } ?: options.firstOrNull {
            normalizedChar != null && TestUtils.normalizeUuid(it.charUuid) == normalizedChar
        } ?: options.firstOrNull {
            preferred != null && TestUtils.normalizeUuid(it.serviceUuid) == preferred
        } ?: options.firstOrNull()

    val charUuid = chosen?.charUuid.orEmpty()
    val serviceUuid = chosen?.serviceUuid.orEmpty()
    val support = supportedOperationsForChar(services, serviceUuid, charUuid)
    return AdvancedCharSelection(
        charUuid = charUuid,
        serviceUuid = serviceUuid,
        support = support,
        selectedOperation = resolveSelectedOperation(support, currentSelectedOperation),
    )
}

/** Re-resolves the characteristic, owning service, capability set and radio for this state. */
fun AdvancedControlsState.withResolvedChar(
    services: List<DiscoveredGattService>,
    preferredServiceUuid: String?,
): AdvancedControlsState {
    val resolved =
        resolveAdvancedCharSelection(
            services = services,
            preferredServiceUuid = preferredServiceUuid,
            currentUuid = operationCharUuid,
            currentServiceUuid = operationServiceUuid,
            currentSelectedOperation = selectedOperation,
        )
    return copy(
        operationCharUuid = resolved.charUuid,
        operationServiceUuid = resolved.serviceUuid,
        operation = resolved.support ?: operation,
        selectedOperation = resolved.selectedOperation,
    )
}
