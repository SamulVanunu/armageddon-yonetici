package com.armageddon.yonetici.data

/** User-directed link only. Never uploads a file or queries/scrapes VirusTotal from the app. */
internal object ApkReport {
    fun reportUrl(hash: String): String? = FileChecksum.normalise(hash)?.let {
        "https://www.virustotal.com/gui/file/$it/detection"
    }
}
