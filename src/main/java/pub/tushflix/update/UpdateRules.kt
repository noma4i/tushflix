package pub.tushflix.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import pub.tushflix.media.reserveBytes

/** Pure rules of the in-app update (spec 13). */

private const val MAX_NOTE_LINES = 200
private const val MAX_NOTE_CHARS = 20_000
private const val DIGEST_PREFIX = "sha256:"

private val TAG_PATTERN = Regex("""^(\d{1,4})\.(\d{1,2})\.(\d{1,2})$""")
private val LIST_LINE = Regex("""^\s*(?:[-*+]|\d+\.)\s+(.+)$""")
private val HEADING = Regex("""^\s*#{1,6}\s+(.+)$""")
private val LINK = Regex("""!?\[([^\]]*)]\([^)]*\)""")
private val EMPHASIS = Regex("""\*\*|__|`""")

/** The answer of the "latest release" request, the used fields. */
@Serializable
data class Release(
    @SerialName("tag_name") val tag: String = "",
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<Asset> = emptyList(),
)

@Serializable
data class Asset(
    val name: String = "",
    val size: Long = 0L,
    val digest: String? = null,
    @SerialName("browser_download_url") val url: String = "",
)

/** A newer version this build can install. */
data class UpdateInfo(
    val version: String,
    val versionCode: Int,
    val url: String,
    val size: Long,
    val sha256: String,
    val notes: List<NoteGroup>,
)

/** `X.Y.Z` as major * 10000 + minor * 100 + patch; null = not such a tag. */
fun versionCodeOf(tag: String): Int? {
    val (major, minor, patch) = TAG_PATTERN.matchEntire(tag)?.destructured ?: return null
    return major.toInt() * 10_000 + minor.toInt() * 100 + patch.toInt()
}

/** U2: newer than [installedCode] and with the file of this build type that carries a digest. */
fun offerOf(release: Release, installedCode: Int, debug: Boolean): UpdateInfo? {
    if (release.draft || release.prerelease) return null
    val code = versionCodeOf(release.tag)?.takeIf { it > installedCode } ?: return null
    val name = "tushflix-${release.tag}${if (debug) "-debug" else ""}.apk"
    val asset = release.assets.firstOrNull { it.name == name } ?: return null
    val sha256 = asset.digest?.takeIf { it.startsWith(DIGEST_PREFIX) }?.removePrefix(DIGEST_PREFIX)
    if (sha256.isNullOrBlank() || asset.size <= 0L || asset.url.isBlank()) return null
    return UpdateInfo(release.tag, code, asset.url, asset.size, sha256.lowercase(), notesLines(release.body))
}

/** The known headings of the release notes, in the order the window shows them. */
enum class NoteSection { ADDED, CHANGED, FIXED, REMOVED }

/** List lines of the release notes under one heading; a null [section] = under no known heading. */
data class NoteGroup(val section: NoteSection?, val notes: List<String>)

/**
 * U3a: all list lines of the release notes without markdown, grouped by heading, lines under no known
 * heading first. Only the first [MAX_NOTE_CHARS] characters of the body and [MAX_NOTE_LINES] lines are
 * read, so a broken release cannot hang the window.
 */
fun notesLines(body: String?): List<NoteGroup> {
    var section: NoteSection? = null
    return body.orEmpty().take(MAX_NOTE_CHARS).lineSequence()
        .mapNotNull { line ->
            val heading = HEADING.matchEntire(line.trimEnd())
            if (heading != null) {
                val name = heading.groupValues[1]
                section = NoteSection.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                return@mapNotNull null
            }
            val item = LIST_LINE.matchEntire(line.trimEnd())?.groupValues?.get(1) ?: return@mapNotNull null
            val text = item.replace(LINK, "$1").replace(EMPHASIS, "").trim()
            if (text.isEmpty()) null else section to text
        }
        .take(MAX_NOTE_LINES)
        .groupBy({ it.first }, { it.second })
        .map { (section, notes) -> NoteGroup(section, notes) }
        .sortedBy { it.section?.ordinal ?: -1 }
}

/** Spec 10 M3.10: under low space the downloaded file goes unless a download or an install needs it. */
fun mayDropFile(state: UpdateState): Boolean =
    state !is UpdateState.Downloading && state !is UpdateState.Permission && state !is UpdateState.Installing

/** U3a: the scroll position after one press of UP ([direction] -1) or DOWN (1); it stays at the ends. */
fun notesScroll(current: Int, direction: Int, step: Int, content: Int, viewport: Int): Int =
    (current + direction * step).coerceIn(0, (content - viewport).coerceAtLeast(0))

/** U4: room for the file and the installer copy, above the cache reserve of spec 10. */
fun hasSpace(freeBytes: Long, totalBytes: Long, size: Long): Boolean =
    freeBytes >= 2 * size + reserveBytes(totalBytes)

enum class Failure { NO_SPACE, NETWORK, CORRUPT, INSTALL }

/** What the window over Home shows. */
sealed interface UpdateState {
    data object Hidden : UpdateState

    sealed interface Shown : UpdateState {
        val info: UpdateInfo
    }

    data class Offer(override val info: UpdateInfo) : Shown
    data class Downloading(override val info: UpdateInfo, val bytes: Long = 0L) : Shown
    data class Permission(override val info: UpdateInfo) : Shown
    data class Installing(override val info: UpdateInfo) : Shown
    data class Failed(override val info: UpdateInfo, val failure: Failure) : Shown
}

enum class WindowButton { PRIMARY, CANCEL }

/** "Update", "Open settings" or "Retry"; a damaged file is not asked for again. */
fun hasPrimary(state: UpdateState.Shown): Boolean = when (state) {
    is UpdateState.Offer, is UpdateState.Permission -> true
    is UpdateState.Failed -> state.failure != Failure.CORRUPT
    is UpdateState.Downloading, is UpdateState.Installing -> false
}

/**
 * The button that has the focus after the window goes from [old] to [new]. A new kind of state
 * gives it to the primary button; inside one kind (progress) the [focused] button keeps it.
 */
fun focusAfter(old: UpdateState, new: UpdateState.Shown, focused: WindowButton?): WindowButton = when {
    !hasPrimary(new) -> WindowButton.CANCEL
    old.javaClass != new.javaClass -> WindowButton.PRIMARY
    else -> focused ?: WindowButton.PRIMARY
}

sealed interface UpdateEvent {
    data class Found(val info: UpdateInfo) : UpdateEvent

    /** "Update" or "Retry". */
    data class Start(val hasSpace: Boolean) : UpdateEvent
    data class Progress(val bytes: Long) : UpdateEvent

    /** The file is on disk and passed every check. */
    data class Downloaded(val mayInstall: Boolean) : UpdateEvent
    data class DownloadFailed(val failure: Failure) : UpdateEvent

    /** "Cancel" or BACK. */
    data object Cancel : UpdateEvent
    data object VideoStarted : UpdateEvent
    data class PermissionReturned(val mayInstall: Boolean) : UpdateEvent
    data object InstallRefused : UpdateEvent
    data object InstallFailed : UpdateEvent
}

/** The window state machine; an event that does not belong to the state leaves it as it is. */
fun reduce(state: UpdateState, event: UpdateEvent): UpdateState {
    if (state !is UpdateState.Shown) {
        return if (event is UpdateEvent.Found) UpdateState.Offer(event.info) else state
    }
    val info = state.info
    return when (event) {
        is UpdateEvent.Found -> state
        is UpdateEvent.Start -> when {
            state !is UpdateState.Offer && state !is UpdateState.Failed -> state
            event.hasSpace -> UpdateState.Downloading(info)
            else -> UpdateState.Failed(info, Failure.NO_SPACE)
        }
        is UpdateEvent.Progress ->
            if (state is UpdateState.Downloading) state.copy(bytes = event.bytes) else state
        is UpdateEvent.Downloaded -> when {
            state !is UpdateState.Downloading -> state
            event.mayInstall -> UpdateState.Installing(info)
            else -> UpdateState.Permission(info)
        }
        is UpdateEvent.DownloadFailed ->
            if (state is UpdateState.Downloading) UpdateState.Failed(info, event.failure) else state
        UpdateEvent.Cancel -> UpdateState.Hidden
        // U8: a download stops for a video and starts again only on a new press.
        UpdateEvent.VideoStarted -> if (state is UpdateState.Downloading) UpdateState.Offer(info) else state
        is UpdateEvent.PermissionReturned ->
            if (state is UpdateState.Permission && event.mayInstall) UpdateState.Installing(info) else state
        UpdateEvent.InstallRefused -> if (state is UpdateState.Installing) UpdateState.Offer(info) else state
        UpdateEvent.InstallFailed ->
            if (state is UpdateState.Installing) UpdateState.Failed(info, Failure.INSTALL) else state
    }
}
