package com.armageddon.yonetici.shizuku

internal enum class ShizukuSetupState { MISSING, STOPPED, OUTDATED, NEEDS_PERMISSION, READY }

/** A missing binder is a setup state, not a failed file listing. */
internal fun shizukuSetupState(installed: Boolean, binderAlive: Boolean, version: Int, granted: Boolean): ShizukuSetupState =
    when {
        !binderAlive -> if (installed) ShizukuSetupState.STOPPED else ShizukuSetupState.MISSING
        version < 13 -> ShizukuSetupState.OUTDATED
        granted -> ShizukuSetupState.READY
        else -> ShizukuSetupState.NEEDS_PERMISSION
    }
