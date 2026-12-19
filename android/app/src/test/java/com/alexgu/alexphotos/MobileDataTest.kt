package com.alexgu.alexphotos

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileDataTest {
    @Test
    fun somethingNotAllowedOnMobileDataWaitsForWifi() {
        assertTrue(mustWaitForWifi(onMobileData = true, allowedOnMobileData = false))
    }

    @Test
    fun allowingMobileDataLetsItRunThere() {
        assertFalse(mustWaitForWifi(onMobileData = true, allowedOnMobileData = true))
    }

    @Test
    fun onWifiNothingWaitsWhateverTheSetting() {
        assertFalse(mustWaitForWifi(onMobileData = false, allowedOnMobileData = false))
        assertFalse(mustWaitForWifi(onMobileData = false, allowedOnMobileData = true))
    }
}
