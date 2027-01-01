package com.armageddon.yonetici.data

import com.armageddon.yonetici.R

/** Bundled notes are available offline and do not depend on GitHub or the update check. */
internal data class ReleaseNote(val code: Int, val version: String, val changes: List<Int>)

internal object ReleaseHistory {
    private val test = listOf(
        ReleaseNote(13, "1.3.3-test.4", listOf(
            R.string.history_test4_category_video, R.string.history_test4_apk_report
        )),
        ReleaseNote(12, "1.3.3-test.3", listOf(
            R.string.history_test3_player, R.string.history_test3_pdf, R.string.history_test3_trash,
            R.string.history_test3_apk, R.string.history_test3_order, R.string.history_test3_search, R.string.history_test3_quality, R.string.history_test3_notes
        )),
        ReleaseNote(11, "1.3.3-test.2", listOf(
            R.string.history_test2_ui, R.string.history_test2_tools, R.string.history_test2_updater
        ))
    )

    private val stable = listOf(
        ReleaseNote(10, "1.3.3", listOf(
            R.string.history_stable133_files, R.string.history_stable133_delete, R.string.history_test3_trash,
            R.string.history_stable133_pdf, R.string.history_test3_order, R.string.history_test3_search,
            R.string.history_test3_quality, R.string.history_stable133_player, R.string.history_test4_category_video,
            R.string.history_test3_apk, R.string.history_stable133_history
        )),
        ReleaseNote(9, "1.3.2", listOf(R.string.history_stable132)),
        ReleaseNote(7, "1.3.1", listOf(R.string.history_stable131)),
        ReleaseNote(6, "1.3.0", listOf(R.string.history_stable130)),
        ReleaseNote(5, "1.2.0", listOf(R.string.history_stable120)),
    )

    fun entries(testChannel: Boolean, installedCode: Int): List<ReleaseNote> =
        (if (testChannel) test else stable).filter { it.code <= installedCode }

    /** Only versions with bundled notes show a first-run dialog, and never after a downgrade. */
    fun shouldShow(testChannel: Boolean, installedCode: Int, lastSeenCode: Int): Boolean =
        installedCode > lastSeenCode && entries(testChannel, installedCode).any { it.code == installedCode }
}
