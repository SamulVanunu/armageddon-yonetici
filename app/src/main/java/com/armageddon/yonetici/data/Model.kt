package com.armageddon.yonetici.data

import android.webkit.MimeTypeMap
import java.io.File
import java.text.Collator
import java.util.Locale

enum class Kind { FOLDER, IMAGE, VIDEO, AUDIO, PDF, DOC, TEXT, ZIP, APK, OTHER }

data class FileItem(
    val path: String,
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
    val childCount: Int = -1,
) {
    val file: File get() = File(path)
    val kind: Kind by lazy { if (isDir) Kind.FOLDER else kindOf(name) }

    companion object {
        fun from(f: File, countChildren: Boolean = true): FileItem {
            val dir = f.isDirectory
            return FileItem(
                f.path, f.name, dir,
                if (dir) 0 else f.length(),
                f.lastModified(),
                if (dir && countChildren) f.list()?.count { !it.startsWith(".") } ?: -1 else -1,
            )
        }
    }
}

private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")
private val videoExt = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v", "ts", "flv", "wmv", "mpg", "mpeg")
private val audioExt = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "amr", "mid", "wma")
val docExt = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "txt", "csv", "md", "epub")
private val textExt = setOf(
    "txt", "md", "csv", "log", "json", "xml", "html", "htm", "css", "js", "kt", "java", "py", "c", "cpp", "h",
    "ini", "conf", "cfg", "yml", "yaml", "properties", "gradle", "sh", "bat", "sql", "srt", "vtt",
)
val zipExt = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")

fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

fun kindOf(name: String): Kind = when (val e = extOf(name)) {
    "pdf" -> Kind.PDF
    "apk", "apks", "xapk", "apkm" -> Kind.APK
    in imageExt -> Kind.IMAGE
    in videoExt -> Kind.VIDEO
    in audioExt -> Kind.AUDIO
    in zipExt -> Kind.ZIP
    in textExt -> Kind.TEXT
    in docExt -> Kind.DOC
    else -> if (e.isEmpty()) Kind.OTHER else Kind.OTHER
}

/** Xiaomi Galeri'nin gizli albümündeki şifreli dosyalar: .lsav video, .lsa ve .sa resim. Yalnız o Galeri açabilir. */
fun hiddenByXiaomi(name: String) = extOf(name) in setOf("lsav", "lsa", "sa")
const val XIAOMI_GALLERY = "com.miui.gallery"
const val ARMAGEDDON_PLAY = "com.armageddon.play"

fun mimeOf(name: String): String = when (extOf(name)) {
    "apk" -> "application/vnd.android.package-archive"
    else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extOf(name)) ?: "application/octet-stream"
}

/** Telefon üreticileri gibi 1000'lik birim kullanır: 128 GB'lık telefon 128 GB görünür. */
fun formatSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
    if (bytes < 1000) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = bytes / 1000.0
    var i = 0
    while (v >= 999.5 && i < units.lastIndex) { v /= 1000; i++ }
    // GB ve üstü ondalıklı kalır; telefonun Ayarlar ekranındaki sayıyla karşılaştırılabilsin.
    return if (v >= 99.95 && i < 2) "%.0f %s".format(locale, v, units[i])
    else "%.1f".format(locale, v).removeSuffix(",0").removeSuffix(".0") + " " + units[i]
}

enum class SortBy { NAME, DATE, SIZE, TYPE }
data class Sort(val by: SortBy = SortBy.NAME, val descending: Boolean = false)

fun sortItems(items: List<FileItem>, sort: Sort, foldersFirst: Boolean = true): List<FileItem> {
    val collator = Collator.getInstance()
    val byName = Comparator<FileItem> { a, b -> naturalCompare(a.name, b.name, collator) }
    val base: Comparator<FileItem> = when (sort.by) {
        SortBy.NAME -> byName
        SortBy.DATE -> compareBy<FileItem> { it.modified }.then(byName)
        SortBy.SIZE -> compareBy<FileItem> { it.size }.then(byName)
        SortBy.TYPE -> compareBy<FileItem> { extOf(it.name) }.then(byName)
    }
    val ordered = if (sort.descending) base.reversed() else base
    return items.sortedWith(if (foldersFirst) compareByDescending<FileItem> { it.isDir }.then(ordered) else ordered)
}

/** "dosya2" adını "dosya10" adından önce sıralar. */
fun naturalCompare(a: String, b: String, collator: Collator): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isDigit() && b[j].isDigit()) {
            val si = i; while (i < a.length && a[i].isDigit()) i++
            val sj = j; while (j < b.length && b[j].isDigit()) j++
            val na = a.substring(si, i).trimStart('0')
            val nb = b.substring(sj, j).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
        } else {
            val si = i; while (i < a.length && !a[i].isDigit()) i++
            val sj = j; while (j < b.length && !b[j].isDigit()) j++
            val c = collator.compare(a.substring(si, i), b.substring(sj, j))
            if (c != 0) return c
        }
    }
    val rest = (a.length - i) - (b.length - j)
    return if (rest != 0) rest else a.compareTo(b)
}

/** Aramada büyük/küçük harf ve Türkçe harf farkını yok sayar: "kasim" yazınca "Kasım" bulunur. */
fun foldText(s: String): String {
    val sb = StringBuilder(s.length)
    for (c in java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)) {
        if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
        sb.append(if (c == 'ı' || c == 'I') 'i' else c.lowercaseChar())
    }
    return sb.toString()
}

fun isValidName(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\u0000' || it in "\\:*?\"<>|" } &&
        name.toByteArray().size <= 255
