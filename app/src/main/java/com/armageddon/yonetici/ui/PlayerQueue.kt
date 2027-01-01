package com.armageddon.yonetici.ui

/**
 * Prepare the explicitly tapped item first. Every other queue entry is kept in
 * its original position but needs only its URI until it is actually selected.
 * Secure sessions never discover external subtitles.
 */
internal fun <T> preparePlayerQueue(
    paths: List<String>,
    selectedIndex: Int,
    discoverSelected: Boolean,
    build: (String, Boolean) -> T,
): List<T> {
    require(selectedIndex in paths.indices)
    val selected = build(paths[selectedIndex], discoverSelected)
    return paths.mapIndexed { i, path -> if (i == selectedIndex) selected else build(path, false) }
}
