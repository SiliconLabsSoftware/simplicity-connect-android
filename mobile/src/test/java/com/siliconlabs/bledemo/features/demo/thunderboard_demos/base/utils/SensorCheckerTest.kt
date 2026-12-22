package com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.utils

import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.utils.SensorChecker.SensorState
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.utils.SensorChecker.ThunderboardSensor
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.model.TemperatureScale
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SensorCheckerTest {
    private val checker = SensorChecker()

    @Test
    fun aSensorIsBrokenOnlyWhenEveryAxisMatchesTheSentinel() {
        checker.checkIfMotionSensorBroken(ThunderboardSensor.Acceleration, 0x7fff, 0x7fff, 1)
        assertEquals(SensorState.WORKING, checker.motionSensors[ThunderboardSensor.Acceleration])

        checker.checkIfMotionSensorBroken(ThunderboardSensor.Acceleration, 0x7fff, 0x7fff, 0x7fff)
        assertEquals(SensorState.BROKEN, checker.motionSensors[ThunderboardSensor.Acceleration])
    }

    @Test
    fun aBrokenMagneticFieldAlsoMarksTheDoorSensor() {
        checker.checkIfEnvSensorBroken(ThunderboardSensor.Humidity, 0xffff)
        checker.checkIfEnvSensorBroken(ThunderboardSensor.MagneticField, 0x7fffffff)

        assertEquals(SensorState.BROKEN, checker.environmentSensors[ThunderboardSensor.Humidity])
        assertEquals(SensorState.BROKEN, checker.environmentSensors[ThunderboardSensor.MagneticField])
        assertEquals(SensorState.BROKEN, checker.environmentSensors[ThunderboardSensor.DoorState])
    }

    @Test
    fun aMissingCharacteristicMarksTheSensorMissing() {
        checker.setupEnvSensorCharacteristic(ThunderboardSensor.CO2, null)
        assertEquals(SensorState.MISSING, checker.environmentSensors[ThunderboardSensor.CO2])
    }

    @Test
    fun unitedStatesUsesFahrenheitAndOtherLocalesStayOnCelsius() {
        assertEquals(TemperatureScale.FAHRENHEIT, TemperatureScale(Locale.US).scale)
        assertEquals(TemperatureScale.CELSIUS, TemperatureScale(Locale.FRANCE).scale)
        assertEquals("temperatureType: celsius", TemperatureScale(Locale.FRANCE).toString())
    }
}
