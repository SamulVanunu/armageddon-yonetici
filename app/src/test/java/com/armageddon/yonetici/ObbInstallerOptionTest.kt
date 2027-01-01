package com.armageddon.yonetici

import com.armageddon.yonetici.ui.showObbInstallerOption
import org.junit.Assert.*
import org.junit.Test

class ObbInstallerOptionTest {
    @Test fun offerForRestrictedObbWithMissingPermission() {
        assertTrue(showObbInstallerOption("Android/obb", 35, false))
        assertTrue(showObbInstallerOption("Android/obb/com.example", 35, false))
    }
    @Test fun doNotOfferForDataOrOtherDirectories() {
        assertFalse(showObbInstallerOption("Android/data", 35, false))
        assertFalse(showObbInstallerOption("Android/data/com.example", 35, false))
        assertFalse(showObbInstallerOption("Android/obble", 35, false))
        assertFalse(showObbInstallerOption("Download", 35, false))
    }
    @Test fun doNotOfferWithPermissionOrOnOldAndroid() {
        assertFalse(showObbInstallerOption("Android/obb", 35, true))
        assertFalse(showObbInstallerOption("Android/obb", 29, false))
    }
}
