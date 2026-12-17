package me.jagajaga.persist.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** A Mac version, three numbers: 1.0.10 is newer than 1.0.9. */
data class MacVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<MacVersion> {
    override fun compareTo(other: MacVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val SHAPE = Regex("""(\d{1,6})\.(\d{1,6})\.(\d{1,6})""")

        fun of(text: String): MacVersion? = SHAPE.matchEntire(text.trim())?.destructured?.let { (a, b, c) -> MacVersion(a.toInt(), b.toInt(), c.toInt()) }
    }
}

/** A Mac build on offer: its version, its .dmg and how big that is, and the page it is on. */
data class MacRelease(val version: MacVersion, val url: String, val size: Long, val page: String)

/**
 * The newest Mac build in GitHub's list of releases. The phone's releases are
 * in the same list, mostly without a .dmg, so "the latest release" says
 * nothing about the Mac: every release is looked through for one.
 */
object Releases {
    const val URL = "https://api.github.com/repos/jagajaga/claude-persist-android/releases?per_page=100"
    const val PAGE = "https://github.com/jagajaga/claude-persist-android/releases"

    private val DMG = Regex("""Claude-Persist-(\d+\.\d+\.\d+)\.dmg""")

    /** Throws when [json] is not a list of releases; null when none of them has a Mac build. */
    fun newest(json: String): MacRelease? =
        (Json.parseToJsonElement(json) as? JsonArray ?: error("not a list of releases"))
            .filterIsInstance<JsonObject>()
            .filter { it.flag("draft") == false && it.flag("prerelease") == false }
            .flatMap { release ->
                (release["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { asset ->
                    val version = DMG.matchEntire(asset.text("name").orEmpty())?.let { MacVersion.of(it.groupValues[1]) } ?: return@mapNotNull null
                    val url = asset.text("browser_download_url") ?: return@mapNotNull null
                    val size = (asset["size"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
                    // An upload still under way is listed too.
                    if (asset.text("state") != "uploaded") return@mapNotNull null
                    MacRelease(version, url, size, release.text("html_url") ?: PAGE)
                }
            }
            .maxByOrNull { it.version }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
}
