package pub.tushflix.update

import android.app.Activity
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
fun mayDropFile(state: UpdateState): Boolean = when (state) {
    is UpdateState.Downloading, is UpdateState.Checking, is UpdateState.Permission,
    is UpdateState.HandingOver, is UpdateState.Confirming,
    -> false
    else -> true
}

private const val MB = 1024L * 1024L

/** U4b: bytes per second as megabytes with one decimal and a comma, "4,1"; the unit comes from resources. */
fun formatMbTenths(bytes: Long): String {
    val tenths = bytes * 10 / MB
    return "${tenths / 10},${tenths % 10}"
}

/** U4b: whole seconds until [remaining] bytes are in at [bytesPerSecond]; null while nothing flows. */
fun secondsLeft(remaining: Long, bytesPerSecond: Long): Long? =
    if (bytesPerSecond <= 0L) null else (remaining.coerceAtLeast(0L) + bytesPerSecond - 1) / bytesPerSecond

/** U4b: host of the download url, "" for a url without one. */
fun hostOf(url: String): String = url.substringAfter("://", "").substringBefore('/').substringBefore('?')

/** U4b: file name of the download url. */
fun fileOf(url: String): String = url.substringBefore('?').substringAfterLast('/')

/** U4b: bytes per second over the last [windowMs] of samples; 0 while one sample or a stall. */
class Throughput(private val windowMs: Long = 2_000L) {
    private val times = ArrayDeque<Long>()
    private val sizes = ArrayDeque<Long>()

    fun add(nowMs: Long, bytes: Long): Long {
        times.addLast(nowMs)
        sizes.addLast(bytes)
        while (times.size > 1 && nowMs - times.first() > windowMs) {
            times.removeFirst()
            sizes.removeFirst()
        }
        val elapsed = nowMs - times.first()
        return if (elapsed <= 0L) 0L else (bytes - sizes.first()) * 1000 / elapsed
    }
}

/** U3a: the scroll position after one press of UP ([direction] -1) or DOWN (1); it stays at the ends. */
fun notesScroll(current: Int, direction: Int, step: Int, content: Int, viewport: Int): Int =
    (current + direction * step).coerceIn(0, (content - viewport).coerceAtLeast(0))

/** U4: room for the file and the installer copy, above the cache reserve of spec 10. */
fun hasSpace(freeBytes: Long, totalBytes: Long, size: Long): Boolean =
    freeBytes >= 2 * size + reserveBytes(totalBytes)

/** CORRUPT = checksum mismatch, IDENTITY = package, signature or version mismatch, HTTP = answer code in `detail`. */
enum class Failure { NO_SPACE, NETWORK, HTTP, CORRUPT, IDENTITY, INSTALL }

/** The 4 steps of U4b, in the order the window lists them. */
enum class UpdateStep { DOWNLOAD, CHECK, HAND_OVER, CONFIRM }

/** What the window over Home shows. */
sealed interface UpdateState {
    data object Hidden : UpdateState

    sealed interface Shown : UpdateState {
        val info: UpdateInfo
    }

    /** [refused]: the system question was answered with "Cancel" (U6a). */
    data class Offer(override val info: UpdateInfo, val refused: Boolean = false) : Shown

    /** Step 1; no byte yet = connecting. [bytesPerSecond] is the speed over the last 2 s. */
    data class Downloading(
        override val info: UpdateInfo,
        val bytes: Long = 0L,
        val bytesPerSecond: Long = 0L,
    ) : Shown

    /** Step 2: the checksum matched, the package identity is being read. */
    data class Checking(override val info: UpdateInfo) : Shown
    data class Permission(override val info: UpdateInfo) : Shown

    /** Step 3: the system installer screen is being opened. */
    data class HandingOver(override val info: UpdateInfo) : Shown

    /** Step 4: the system installer screen is open and asks the user. */
    data class Confirming(override val info: UpdateInfo) : Shown

    /** [step] is the one marked red; [detail] = HTTP code or bytes of space needed. */
    data class Failed(
        override val info: UpdateInfo,
        val failure: Failure,
        val step: UpdateStep,
        val detail: Long = 0L,
    ) : Shown
}

enum class WindowButton { PRIMARY, CANCEL }

/** "Update", "Open settings" or "Retry"; a damaged file is not asked for again. */
fun hasPrimary(state: UpdateState.Shown): Boolean = when (state) {
    is UpdateState.Offer, is UpdateState.Permission -> true
    is UpdateState.Failed -> state.failure != Failure.CORRUPT && state.failure != Failure.IDENTITY
    is UpdateState.Downloading, is UpdateState.Checking,
    is UpdateState.HandingOver, is UpdateState.Confirming,
    -> false
}

private fun fetching(state: UpdateState) = state is UpdateState.Downloading || state is UpdateState.Checking

private fun installing(state: UpdateState) = state is UpdateState.HandingOver || state is UpdateState.Confirming

/** The download job runs while the window shows step 1 or 2. */
fun needsDownloadJob(state: UpdateState): Boolean = fetching(state)

/** The system installer runs, or waits to be opened, while the window shows step 3 or 4. */
fun installerRuns(state: UpdateState): Boolean = installing(state)

/** The step of a failure; an install failure belongs to the step the window showed. */
private fun stepOf(failure: Failure, state: UpdateState): UpdateStep = when (failure) {
    Failure.NO_SPACE, Failure.NETWORK, Failure.HTTP -> UpdateStep.DOWNLOAD
    Failure.CORRUPT, Failure.IDENTITY -> UpdateStep.CHECK
    Failure.INSTALL -> if (state is UpdateState.Confirming) UpdateStep.CONFIRM else UpdateStep.HAND_OVER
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

    /** "Update" or "Retry"; [needed] = bytes of free space the download asks for. */
    data class Start(val hasSpace: Boolean, val needed: Long = 0L) : UpdateEvent
    data class Progress(val bytes: Long, val bytesPerSecond: Long = 0L) : UpdateEvent

    /** Every byte is on disk and the SHA-256 matched. */
    data object Downloaded : UpdateEvent

    /** The package identity matched; [mayInstall] = the permission of unknown sources is given. */
    data class Verified(val mayInstall: Boolean) : UpdateEvent
    data class DownloadFailed(val failure: Failure, val detail: Long = 0L) : UpdateEvent

    /** The system installer screen is open. */
    data object ConfirmOpened : UpdateEvent

    /** "Cancel" or BACK. */
    data object Cancel : UpdateEvent
    data object VideoStarted : UpdateEvent
    data class PermissionReturned(val mayInstall: Boolean) : UpdateEvent
    data object InstallRefused : UpdateEvent

    /** [code] = `EXTRA_INSTALL_RESULT` of the installer, 0 when it gave none. */
    data class InstallFailed(val code: Long = 0L) : UpdateEvent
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
            else -> UpdateState.Failed(info, Failure.NO_SPACE, UpdateStep.DOWNLOAD, event.needed)
        }
        is UpdateEvent.Progress ->
            if (state is UpdateState.Downloading) state.copy(bytes = event.bytes, bytesPerSecond = event.bytesPerSecond) else state
        UpdateEvent.Downloaded -> if (state is UpdateState.Downloading) UpdateState.Checking(info) else state
        is UpdateEvent.Verified -> when {
            state !is UpdateState.Checking -> state
            event.mayInstall -> UpdateState.HandingOver(info)
            else -> UpdateState.Permission(info)
        }
        is UpdateEvent.DownloadFailed ->
            if (fetching(state)) UpdateState.Failed(info, event.failure, stepOf(event.failure, state), event.detail) else state
        UpdateEvent.ConfirmOpened -> if (state is UpdateState.HandingOver) UpdateState.Confirming(info) else state
        UpdateEvent.Cancel -> UpdateState.Hidden
        // U8: a download stops for a video and starts again only on a new press.
        UpdateEvent.VideoStarted -> if (state is UpdateState.Downloading) UpdateState.Offer(info) else state
        is UpdateEvent.PermissionReturned ->
            if (state is UpdateState.Permission && event.mayInstall) UpdateState.HandingOver(info) else state
        // U6a: "Cancel" of the system question gives the offer back with its line.
        UpdateEvent.InstallRefused -> if (installing(state)) UpdateState.Offer(info, refused = true) else state
        is UpdateEvent.InstallFailed ->
            if (installing(state)) UpdateState.Failed(info, Failure.INSTALL, stepOf(Failure.INSTALL, state), event.code) else state
    }
}

/**
 * U6a: the answer of the system installer screen. [DONE] needs nothing: the install replaces the
 * process, so no answer arrives.
 */
enum class InstallerResult { DONE, REFUSED, FAILED }

/** [resultCode] of `ACTION_INSTALL_PACKAGE`: CANCELED = "Cancel" or a failure the system showed; OK is not expected. */
fun installerResult(resultCode: Int): InstallerResult = when (resultCode) {
    Activity.RESULT_OK -> InstallerResult.DONE
    Activity.RESULT_CANCELED -> InstallerResult.REFUSED
    else -> InstallerResult.FAILED
}
