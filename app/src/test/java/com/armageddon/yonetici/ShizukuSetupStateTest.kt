package com.armageddon.yonetici

import com.armageddon.yonetici.shizuku.ShizukuSetupState.*
import com.armageddon.yonetici.shizuku.shizukuSetupState
import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuSetupStateTest {
    @Test fun missingAppIsNotConnectionFailure() = assertEquals(MISSING, shizukuSetupState(false, false, 0, false))
    @Test fun stoppedAppIsNotFolderFailure() = assertEquals(STOPPED, shizukuSetupState(true, false, 13, true))
    @Test fun outdatedServiceNeedsUpdate() = assertEquals(OUTDATED, shizukuSetupState(true, true, 12, true))
    @Test fun explicitPermissionStillNeeded() = assertEquals(NEEDS_PERMISSION, shizukuSetupState(true, true, 13, false))
    @Test fun readyOnlyWithPermission() = assertEquals(READY, shizukuSetupState(true, true, 13, true))
}
