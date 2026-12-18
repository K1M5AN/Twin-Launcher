package com.twin.launcher

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * The RetroAchievements hash of a game file: the same number your emulator works out when it asks RetroAchievements
 * which game it is playing (so Twin shows the achievements of exactly that game and ROM version).
 *
 * Written from the rules of rcheevos (github.com/RetroAchievements/rcheevos, MIT licence), Twin's own code:
 *  - most cartridges: an MD5 of the file (at most its first 64 MB), some without a copier header
 *    (NES / FDS 16 bytes, SNES and PC Engine 512, Atari 7800 128, Lynx 64); N64 in its big-endian (.z64) order;
 *  - Nintendo DS: the header, the ARM9 and ARM7 code and the icon;
 *  - arcade and Neo Geo sets: the set's name (sf2.zip → "sf2");
 *  - discs (.cue / .iso / .bin / .img, .m3u = its first disc): PlayStation and PS2 – the boot program named in
 *    SYSTEM.CNF; PSP – PARAM.SFO and EBOOT.BIN (a .pbp: the whole file); Sega CD / Saturn – the disc's first 512 bytes.
 * A game inside a .zip is hashed as the ROM inside it (like RetroArch does).
 *
 * [of] gives null when Twin can't work it out for that kind of file (.chd, .7z, .cso, 3DS, GameCube …): Twin then looks
 * for the game by its name. Reading errors (an SD card taken out) throw an IOException: then nothing is decided.
 */
object RaHash {
    /** rcheevos hashes at most this much of a file. */
    private const val MAX = 64 * 1024 * 1024

    private enum class Cart { WHOLE, NES, SNES, PCE, A7800, LYNX, N64 }

    private val CART_KIND = mapOf(
        "nes" to Cart.NES, "snes" to Cart.SNES, "pce" to Cart.PCE, "atari7800" to Cart.A7800, "lynx" to Cart.LYNX,
        "n64" to Cart.N64,
        "gb" to Cart.WHOLE, "gbc" to Cart.WHOLE, "gba" to Cart.WHOLE, "md" to Cart.WHOLE, "sms" to Cart.WHOLE,
        "gg" to Cart.WHOLE, "32x" to Cart.WHOLE, "atari2600" to Cart.WHOLE, "ngp" to Cart.WHOLE, "ws" to Cart.WHOLE,
        "vb" to Cart.WHOLE,
    )

    /** Twin systems whose games Twin can hash (the others are found by name). */
    fun canHash(system: String): Boolean = system in CART_KIND || system in DISC_SYSTEMS ||
        system == "nds" || system == "arcade" || system == "neogeo"

    private val DISC_SYSTEMS = setOf("psx", "ps2", "psp", "segacd", "saturn")

    /** The hash of [path] (a game of Twin system [system]), or null if Twin can't work it out for this kind of file. */
    fun of(path: String, system: String): String? = of(path, system, 0)

    private fun of(path: String, system: String, depth: Int): String? {
        val f = File(path)
        val ext = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        if (ext == "m3u") {
            // A disc list: its first disc (rcheevos does the same)
            if (depth > 0 || system !in DISC_SYSTEMS) return null
            return firstInList(f)?.let { of(it, system, depth + 1) }
        }
        if (!f.isFile) throw IOException("not there")
        return when (system) {
            "arcade", "neogeo" -> if (ext == "zip" || ext == "7z") arcade(path) else null
            "nds" -> if (ext == "nds" || ext == "dsi") nds(f) else null
            "psp" -> if (ext == "pbp") cartFile(f, Cart.WHOLE) else disc(f) { psp(it) }
            "psx" -> disc(f) { psx(it) }
            "ps2" -> disc(f) { ps2(it) }
            "segacd", "saturn" -> disc(f) { segaCd(it) }
            else -> {
                val kind = CART_KIND[system] ?: return null
                when (ext) {
                    "zip" -> zipped(f, system, kind)
                    "7z" -> null
                    else -> cartFile(f, kind)
                }
            }
        }
    }

    // ================================================================ cartridges

    private fun cartFile(f: File, kind: Cart): String? = f.inputStream().use { cart(it, f.length(), kind) }

    /** The ROM inside a .zip: the first file of the system's kind (else the first file). */
    private fun zipped(f: File, system: String, kind: Cart): String? {
        val exts = Systems.byId[system]?.exts.orEmpty() - setOf("zip", "7z")
        java.util.zip.ZipFile(f).use { zip ->
            val files = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            val e = files.firstOrNull { it.name.substringAfterLast('.', "").lowercase() in exts } ?: files.firstOrNull() ?: return null
            val size = e.size
            if (size < 0) return null           // (its size isn't written in the zip: can't apply the header rules)
            return zip.getInputStream(e).use { cart(it, size, kind) }
        }
    }

    /**
     * MD5 of a cartridge of [size] bytes read from [input], the way rcheevos does it for [kind]:
     * at most the first 64 MB, a copier header left out, an N64 ROM turned to big-endian first.
     */
    private fun cart(input: InputStream, size: Long, kind: Cart): String? {
        val limit = minOf(size, MAX.toLong()).toInt()
        if (limit <= 0) return null
        val head = ByteArray(minOf(limit, 512))
        val got = readUpTo(input, head, 0, head.size)
        if (got < head.size) throw EOFException("short file")
        var skip = 0
        var swap = 0              // 16: swap each byte pair (.v64), 32: reverse each 4 bytes (.n64)
        when (kind) {
            Cart.WHOLE -> {}
            Cart.NES -> if (limit > 16 && (startsWith(head, "NES\u001A") || startsWith(head, "FDS\u001A"))) skip = 16
            Cart.SNES -> if (limit - (limit / 0x2000) * 0x2000 == 512) skip = 512
            Cart.PCE -> if (limit and 512 != 0) skip = 512
            Cart.A7800 -> if (limit > 128 && head.size >= 10 && String(head, 1, 9, Charsets.ISO_8859_1) == "ATARI7800") skip = 128
            Cart.LYNX -> if (limit > 64 && head.size >= 5 && startsWith(head, "LYNX\u0000")) skip = 64
            Cart.N64 -> swap = when (head[0].toInt() and 0xFF) {
                0x80, 0xE8, 0x22 -> 0          // .z64 (big-endian) and 64DD disks: as they are
                0x37 -> 16                     // .v64: byte pairs swapped
                0x40 -> 32                     // .n64: little-endian
                else -> return null            // not an N64 ROM
            }
        }
        val md5 = MessageDigest.getInstance("MD5")
        swapBytes(head, head.size, swap)
        md5.update(head, skip, head.size - skip)
        var left = limit - head.size
        val buf = ByteArray(64 * 1024)
        while (left > 0) {
            val n = readUpTo(input, buf, 0, minOf(left, buf.size))
            if (n <= 0) break
            swapBytes(buf, n, swap)
            md5.update(buf, 0, n)
            left -= n
        }
        return hex(md5.digest())
    }

    /**
     * N64 byte orders, on [n] bytes of [b] (every piece but a file's last one is a multiple of 4). A .v64's last pair is
     * swapped too when the size isn't a multiple of 4, as rcheevos does (real ROMs always are).
     */
    private fun swapBytes(b: ByteArray, n: Int, swap: Int) {
        if (swap == 0) return
        var i = 0
        while (i + 3 < n) {
            if (swap == 16) {
                var t = b[i]; b[i] = b[i + 1]; b[i + 1] = t
                t = b[i + 2]; b[i + 2] = b[i + 3]; b[i + 3] = t
            } else {
                var t = b[i]; b[i] = b[i + 3]; b[i + 3] = t
                t = b[i + 1]; b[i + 1] = b[i + 2]; b[i + 2] = t
            }
            i += 4
        }
        if (swap == 16 && i + 1 < n) { val t = b[i]; b[i] = b[i + 1]; b[i + 1] = t }
    }

    // ================================================================ Nintendo DS

    private fun nds(f: File): String? {
        RandomAccessFile(f, "r").use { raf -> return ndsHash(raf) }
    }

    private fun ndsHash(raf: RandomAccessFile): String? {
        val header = ByteArray(512)
        if (readAt(raf, 0L, header, 512) < 512) return null
        var offset = 0L
        // A SuperCard header in front of the ROM: skipped
        if ((header[0].toInt() and 0xFF) == 0x2E && header[1].toInt() == 0 && header[2].toInt() == 0 &&
            (header[3].toInt() and 0xFF) == 0xEA && (header[0xB0].toInt() and 0xFF) == 0x44 &&
            (header[0xB1].toInt() and 0xFF) == 0x46 && (header[0xB2].toInt() and 0xFF) == 0x96 && header[0xB3].toInt() == 0) {
            offset = 512
            if (readAt(raf, 512L, header, 512) < 512) return null
        }
        val arm9Addr = le32(header, 0x20)
        val arm9Size = le32(header, 0x2C)
        val arm7Addr = le32(header, 0x30)
        val arm7Size = le32(header, 0x3C)
        val iconAddr = le32(header, 0x68)
        if (arm9Size + arm7Size > 16L * 1024 * 1024) return null
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(header, 0, 0x160)
        for ((addr, size) in listOf(arm9Addr to arm9Size, arm7Addr to arm7Size)) {
            val b = ByteArray(size.toInt())
            readAt(raf, addr + offset, b, b.size)
            md5.update(b)
        }
        val icon = ByteArray(0xA00)          // (zeros where the file ends early)
        readAt(raf, iconAddr + offset, icon, icon.size)
        md5.update(icon)
        return hex(md5.digest())
    }

    // ================================================================ arcade

    /** FBNeo folders for its console sets: a set in one of them is hashed as "<folder>_<name>". */
    private val ARCADE_FOLDERS = setOf(
        "nes", "fds", "sms", "msx", "ngp", "pce", "chf", "sgx", "tg16", "msx1", "neocd", "coleco", "sg1000", "genesis",
        "gamegear", "megadriv", "pcengine", "channelf", "spectrum", "megadrive", "supergrafx", "zxspectrum",
        "mastersystem", "colecovision",
    )

    private fun arcade(path: String): String {
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        val base = if (dot >= 0) name.substring(0, dot) else name
        val parent = path.substringBeforeLast('/', "").substringAfterLast('/').lowercase()
        val text = if (parent.length < 16 && parent in ARCADE_FOLDERS) parent + "_" + base else base
        return hex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))
    }

    // ================================================================ discs

    /**
     * A disc's data track: sector [lba] (ISO 9660 numbering) starts at [start] + lba × [sectorSize]; its 2048 bytes of
     * data come after [header] bytes (raw 2352-byte sectors: 16 in mode 1, 24 in mode 2).
     */
    private class Disc(val raf: RandomAccessFile, val start: Long, val sectorSize: Int, val header: Int) {
        /** Reads up to [len] (≤ 2048) bytes of sector [lba]'s data into [out]; how many it read. */
        fun read(lba: Long, out: ByteArray, len: Int = 2048): Int = readAt(raf, start + lba * sectorSize + header, out, len)
    }

    private fun <T> disc(f: File, use: (Disc) -> T?): T? {
        val ext = f.name.substringAfterLast('.', "").lowercase()
        var file = f
        var mode: String? = null
        var index = 0L                          // where track 1's data starts (its INDEX 01), in sectors
        if (ext == "cue") {
            val cue = parseCue(f) ?: return null
            file = cue.file
            mode = cue.mode
            index = cue.index
        } else if (ext !in setOf("iso", "bin", "img")) {
            return null                         // (.chd, .cso, .pbp of a PS1 game, .ecm …: not readable here)
        }
        if (!file.isFile) return null           // (the .cue names a file that isn't there: found by name instead)
        RandomAccessFile(file, "r").use { raf ->
            val (size, header) = when (mode?.uppercase()) {
                "MODE1/2048", "MODE2/2048" -> 2048 to 0
                "MODE1/2352" -> 2352 to 16
                "MODE2/2352" -> 2352 to 24
                "MODE2/2336" -> 2336 to 8
                "AUDIO" -> return null
                else -> {
                    // No .cue: raw sectors start with the sync pattern (00 FF×10 00), then the mode in byte 15
                    val s = ByteArray(16)
                    if (readAt(raf, 0L, s, 16) < 16) return null
                    val sync = (s[0].toInt() == 0 && s[11].toInt() == 0 && (1..10).all { (s[it].toInt() and 0xFF) == 0xFF })
                    if (sync) 2352 to (if (s[15].toInt() == 2) 24 else 16) else 2048 to 0
                }
            }
            return use(Disc(raf, index * size, size, header))
        }
    }

    private class Cue(val file: File, val mode: String, val index: Long)

    /** A .cue's first track: its file, its kind (MODE2/2352 …) and where its INDEX 01 is (in sectors). */
    private fun parseCue(cue: File): Cue? {
        if (cue.length() > 256 * 1024) return null
        val dir = cue.parentFile
        var file: String? = null
        var mode: String? = null
        for (raw in cue.readLines()) {
            val line = raw.removePrefix("\uFEFF").trim()          // (a byte order mark at the start of the file)
            val word = line.substringBefore(' ').uppercase()
            when {
                word == "FILE" -> {
                    if (mode != null) break                    // (the next file belongs to another track)
                    file = if (line.contains('"')) line.substringAfter('"').substringBefore('"')
                           else line.substringAfter(' ').trim().substringBeforeLast(' ').trim()
                }
                word == "TRACK" && file != null -> {
                    if (mode != null) break                    // only the first track
                    mode = line.split(Regex("\\s+")).getOrNull(2) ?: return null
                }
                word == "INDEX" && mode != null -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.getOrNull(1)?.toIntOrNull() != 1) continue
                    val t = parts.getOrNull(2)?.split(':')?.mapNotNull { it.toLongOrNull() } ?: return null
                    if (t.size != 3) return null
                    val name = file ?: return null
                    return Cue(File(dir, name.replace('\\', '/')), mode, (t[0] * 60 + t[1]) * 75 + t[2])
                }
            }
        }
        val name = file ?: return null
        return Cue(File(dir, name.replace('\\', '/')), mode ?: return null, 0L)
    }

    /** Sector and size of [path] ("SLUS_123.45", "PSP_GAME\SYSDIR\EBOOT.BIN") on an ISO 9660 disc, or null. */
    private fun findFile(d: Disc, path: String): Pair<Long, Long>? {
        val p = path.trimStart('\\')
        val cut = p.lastIndexOf('\\')
        val (dirSector, dirSize) = if (cut >= 0) {
            findFile(d, p.substring(0, cut)) ?: return null
        } else {
            val pvd = ByteArray(2048)
            if (d.read(16, pvd) < 190) return null
            if (String(pvd, 1, 5, Charsets.ISO_8859_1) != "CD001") return null
            le32(pvd, 156 + 2) to le32(pvd, 156 + 10)
        }
        val name = p.substring(cut + 1).toByteArray(Charsets.ISO_8859_1)
        val n = name.size
        val buf = ByteArray(2048)
        val sectors = ((dirSize + 2047) / 2048).coerceIn(1L, 512L)
        for (s in 0 until sectors) {
            if (d.read(dirSector + s, buf) < 2048) return null
            var i = 0
            while (i + 33 < 2048) {
                val len = buf[i].toInt() and 0xFF
                if (len == 0) break                            // the rest of this sector is empty
                if (i + 33 + n <= 2048) {
                    val nameLen = buf[i + 32].toInt() and 0xFF
                    val versionMark = i + 33 + n < 2048 && buf[i + 33 + n] == ';'.code.toByte()
                    if ((nameLen == n || versionMark) && sameIgnoreCase(buf, i + 33, name)) {
                        return le32(buf, i + 2) to le32(buf, i + 10)
                    }
                }
                i += len
            }
        }
        return null
    }

    /** Adds [size] bytes of the file at [sector] (at most 64 MB), 2048 bytes a sector. */
    private fun hashFile(d: Disc, md5: MessageDigest, sector: Long, size: Long): Boolean {
        var left = minOf(size, MAX.toLong())
        var s = sector
        val buf = ByteArray(2048)
        while (left > 0) {
            val n = d.read(s, buf)
            if (n <= 0) return false
            val take = minOf(left, n.toLong()).toInt()
            md5.update(buf, 0, take)
            left -= take
            s++
        }
        return true
    }

    /** The boot program named after [key] (BOOT / BOOT2) in SYSTEM.CNF, without [prefix] (cdrom: / cdrom0:) and ";1". */
    private fun bootName(d: Disc, key: String, prefix: String): String? {
        val (sector, _) = findFile(d, "SYSTEM.CNF") ?: return null
        val buf = ByteArray(2047)
        val n = d.read(sector, buf, 2047)
        if (n <= 0) return null
        val text = String(buf, 0, n, Charsets.ISO_8859_1).substringBefore('\u0000')
        var i = 0
        fun space(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000B' || c == '\u000C'
        while (i < text.length) {
            if (text.startsWith(key, i)) {
                var p = i + key.length
                while (p < text.length && space(text[p])) p++
                if (p < text.length && text[p] == '=') {
                    p++
                    while (p < text.length && space(text[p])) p++
                    if (text.startsWith(prefix, p)) p += prefix.length
                    while (p < text.length && text[p] == '\\') p++
                    val start = p
                    while (p < text.length && !space(text[p]) && text[p] != ';') p++
                    return text.substring(start, p).takeIf { it.isNotEmpty() }
                }
                i = p + 1                      // (rcheevos goes on one past where it stopped)
                continue
            }
            i++
        }
        return null
    }

    /** PlayStation: the boot program's name, then the program (its size from its PS-X EXE header). */
    private fun psx(d: Disc): String? {
        var name = bootName(d, "BOOT", "cdrom:")
        var where = name?.let { findFile(d, it) }
        if (where == null) {
            name = "PSX.EXE"
            where = findFile(d, "PSX.EXE") ?: return null
        }
        val (sector, dirSize) = where
        val head = ByteArray(32)
        if (d.read(sector, head, 32) < 32) return null
        val size = if (String(head, 0, 7, Charsets.ISO_8859_1) == "PS-X EX") le32(head, 28) + 2048 else dirSize
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(name!!.toByteArray(Charsets.ISO_8859_1))
        if (!hashFile(d, md5, sector, size)) return null
        return hex(md5.digest())
    }

    /** PlayStation 2: the boot program's name, then the program. */
    private fun ps2(d: Disc): String? {
        val name = bootName(d, "BOOT2", "cdrom0:") ?: return null
        val (sector, size) = findFile(d, name) ?: return null
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(name.toByteArray(Charsets.ISO_8859_1))
        if (!hashFile(d, md5, sector, size)) return null
        return hex(md5.digest())
    }

    /** PSP disc: PARAM.SFO, then EBOOT.BIN. */
    private fun psp(d: Disc): String? {
        val sfo = findFile(d, "PSP_GAME\\PARAM.SFO") ?: return null
        val boot = findFile(d, "PSP_GAME\\SYSDIR\\EBOOT.BIN") ?: return null
        val md5 = MessageDigest.getInstance("MD5")
        if (!hashFile(d, md5, sfo.first, sfo.second)) return null
        if (!hashFile(d, md5, boot.first, boot.second)) return null
        return hex(md5.digest())
    }

    /** Sega CD and Saturn: the first 512 bytes of the disc. */
    private fun segaCd(d: Disc): String? {
        val b = ByteArray(512)
        if (d.read(0, b, 512) < 512) return null
        val id = String(b, 0, 16, Charsets.ISO_8859_1)
        if (id != "SEGADISCSYSTEM  " && id != "SEGA SEGASATURN ") return null
        return hex(MessageDigest.getInstance("MD5").digest(b))
    }

    // ================================================================ helpers

    /** The first file a .m3u lists (next to it unless the path is absolute). */
    private fun firstInList(m3u: File): String? {
        if (m3u.length() > 64 * 1024) return null
        val line = m3u.readLines().map { it.removePrefix("\uFEFF").trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
        val p = line.replace('\\', '/')
        return if (p.startsWith("/")) p else File(m3u.parentFile, p).path
    }

    private fun startsWith(b: ByteArray, s: String): Boolean {
        if (b.size < s.length) return false
        for (i in s.indices) if (b[i] != s[i].code.toByte()) return false
        return true
    }

    private fun sameIgnoreCase(b: ByteArray, at: Int, name: ByteArray): Boolean {
        for (k in name.indices) {
            val x = (b[at + k].toInt() and 0xFF).toChar().lowercaseChar()
            val y = (name[k].toInt() and 0xFF).toChar().lowercaseChar()
            if (x != y) return false
        }
        return true
    }

    /** Little-endian unsigned 32 bits. */
    private fun le32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or
            ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)

    /** Reads up to [len] bytes at [pos]; how many there were (0 past the end). */
    private fun readAt(raf: RandomAccessFile, pos: Long, out: ByteArray, len: Int): Int {
        if (pos < 0 || pos >= raf.length()) return 0
        raf.seek(pos)
        var got = 0
        while (got < len) {
            val n = raf.read(out, got, len - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    private fun readUpTo(input: InputStream, out: ByteArray, off: Int, len: Int): Int {
        var got = 0
        while (got < len) {
            val n = input.read(out, off + got, len - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    private fun hex(d: ByteArray): String {
        val sb = StringBuilder(d.size * 2)
        for (b in d) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v shr 4]).append("0123456789abcdef"[v and 15])
        }
        return sb.toString()
    }
}
