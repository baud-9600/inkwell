package com.kongeskog.inkwell

/**
 * Pragmatic Android / GitHub release version comparator.
 * Handles v-prefixes, release- prefixes, build metadata (+123), 2/3/4-part numeric versions,
 * calendar versions (2026.12.01), and prerelease qualifiers (-alpha, -beta.2, -rc1).
 */
object VersionCompare {

    private val PREFIX_RE = Regex("^(?:release[-_]?|ver(?:sion)?[-_.]?|[vVr])(?=\\d)", RegexOption.IGNORE_CASE)
    private val SPLIT_CORE_PRE_RE = Regex("^([0-9]+(?:\\.[0-9]+)*)(?:[-_.]?([a-zA-Z].*))?$")
    private val TOKEN_RE = Regex("[0-9]+|[a-zA-Z]+")

    data class ParsedVersion(
        val numeric: List<Long>,
        val prerelease: List<String>,
        val raw: String,
    )

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.replace(PREFIX_RE, "")
    }

    fun parse(raw: String): ParsedVersion {
        val withoutBuild = normalize(raw).substringBefore('+').trim()
        if (withoutBuild.isEmpty()) return ParsedVersion(emptyList(), emptyList(), raw)

        val match = SPLIT_CORE_PRE_RE.find(withoutBuild)
        if (match != null) {
            val coreStr = match.groupValues[1]
            val preStr = match.groupValues[2].trimStart('-', '_', '.')
            val nums = coreStr.split('.').mapNotNull { it.toLongOrNull() }
            val preTokens = if (preStr.isBlank()) {
                emptyList()
            } else {
                TOKEN_RE.findAll(preStr).map { it.value.lowercase() }.toList()
            }
            return ParsedVersion(nums, preTokens, raw)
        }

        // Fallback: extract any numeric groups from arbitrary tag names like "build-2026-03"
        val fallbackNums = Regex("[0-9]+").findAll(withoutBuild).mapNotNull { it.value.toLongOrNull() }.toList()
        return ParsedVersion(fallbackNums, emptyList(), raw)
    }

    /**
     * Returns > 0 if [a] is newer than [b], < 0 if [a] is older than [b], 0 if equivalent.
     */
    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)

        // If neither contains parseable numbers, fall back to case-insensitive string equality.
        if (pa.numeric.isEmpty() && pb.numeric.isEmpty()) {
            return normalize(a).compareTo(normalize(b), ignoreCase = true)
        }
        if (pa.numeric.isEmpty()) return -1
        if (pb.numeric.isEmpty()) return 1

        val n = maxOf(pa.numeric.size, pb.numeric.size)
        for (i in 0 until n) {
            val va = pa.numeric.getOrElse(i) { 0L }
            val vb = pb.numeric.getOrElse(i) { 0L }
            if (va != vb) return va.compareTo(vb)
        }

        // Same numeric core: stable release (no prerelease) > any prerelease.
        val aPre = pa.prerelease
        val bPre = pb.prerelease
        if (aPre.isEmpty() && bPre.isEmpty()) return 0
        if (aPre.isEmpty()) return 1
        if (bPre.isEmpty()) return -1

        val m = maxOf(aPre.size, bPre.size)
        for (i in 0 until m) {
            val ta = aPre.getOrNull(i) ?: return -1
            val tb = bPre.getOrNull(i) ?: return 1
            if (ta == tb) continue
            val na = ta.toLongOrNull()
            val nb = tb.toLongOrNull()
            if (na != null && nb != null) return na.compareTo(nb)
            val ra = preRank(ta)
            val rb = preRank(tb)
            if (ra != rb) return ra.compareTo(rb)
            return ta.compareTo(tb)
        }
        return 0
    }

    fun isNewer(candidate: String, installed: String): Boolean {
        if (candidate.isBlank() || installed.isBlank()) return false
        return compare(candidate, installed) > 0
    }

    private fun preRank(token: String): Int = when (token) {
        "dev", "snapshot", "nightly" -> 0
        "alpha", "a" -> 1
        "beta", "b" -> 2
        "pre", "preview" -> 3
        "rc" -> 4
        else -> 5
    }
}
