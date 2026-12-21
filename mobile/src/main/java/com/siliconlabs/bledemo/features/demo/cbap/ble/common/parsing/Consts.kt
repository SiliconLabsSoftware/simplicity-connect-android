package com.siliconlabs.bledemo.features.demo.cbap.ble.common.parsing

import java.io.File

// Consts - contains only static final members
object Consts {

    const val DIR_XML = "xml"
    val DIR_SERVICE = DIR_XML + File.separator + "services"
    val DIR_CHARACTERISTIC = DIR_XML + File.separator + "characteristics"
    val DIR_DESCRIPTOR = DIR_XML + File.separator + "descriptors"
    const val FILE_EXTENSION = ".xml"

    const val SERVICE_NAME = "service_name"
    const val UUID = "uuid"
    const val DEVICE_ADDRESS = "device_address"

    const val EMPTY_STRING = ""
    const val UNKNOWN_SERVICE = "Unknown Service"
    const val REQUIREMENT_MANDATORY = "Mandatory"
    const val REQUIREMENT_OPTIONAL = "Optional"
    const val REQUIREMENT_EXCLUDED = "Excluded"

    const val ATTRIBUTE_UUID = "uuid"
    const val ATTRIBUTE_NAME = "name"
    const val ATTRIBUTE_INDEX = "index"
    const val ATTRIBUTE_SIZE = "size"
    const val ATTRIBUTE_KEY = "key"
    const val ATTRIBUTE_VALUE = "value"
    const val ATTRIBUTE_TYPE = "type"
    const val ATTRIBUTE_REQUIRES = "requires"

    const val BLUETOOTH_BASE_UUID_PREFIX = "0000"
    const val BLUETOOTH_BASE_UUID_POSTFIX = "-0000-1000-8000-00805F9B34FB"
}

