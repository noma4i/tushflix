package pub.tushflix.update

import android.app.Activity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {

    private val info = UpdateInfo("1.10.0", 11000, "https://host/a.apk", 100L, "ab", emptyList())

    @Test
    fun versionTags() {
        assertTrue(versionCodeOf("1.9.0")!! < versionCodeOf("1.10.0")!!)
        assertEquals(10101, versionCodeOf("1.1.1"))
        listOf("v1.2.0", "1.2", "1.2.3.4", "1.100.0", "1.2.x", "").forEach { assertNull(it, versionCodeOf(it)) }
    }

    @Test
    fun offerTakesTheFileOfTheBuildType() {
        val release = Release(
            tag = "1.2.0",
            assets = listOf(
                Asset("SHA256SUMS", 10, "sha256:aa", "sums"),
                Asset("tushflix-1.2.0.apk", 20, "sha256:BB", "release"),
                Asset("tushflix-1.2.0-debug.apk", 30, "sha256:cc", "debug"),
            ),
        )
        assertEquals("release" to "bb", offerOf(release, 10101, debug = false)!!.let { it.url to it.sha256 })
        assertEquals("debug", offerOf(release, 10101, debug = true)!!.url)
        // Equal and older versions, a draft, a pre-release.
        assertNull(offerOf(release, 10200, debug = false))
        assertNull(offerOf(release, 10300, debug = false))
        assertNull(offerOf(release.copy(draft = true), 10101, debug = false))
        assertNull(offerOf(release.copy(prerelease = true), 10101, debug = false))
    }

    @Test
    fun noOfferWithoutFileOrDigest() {
        val name = "tushflix-1.2.0.apk"
        listOf(
            emptyList(),
            listOf(Asset(name, 20, null, "u")),
            listOf(Asset(name, 20, "md5:aa", "u")),
            listOf(Asset(name, 20, "sha256:", "u")),
        ).forEach { assertNull(offerOf(Release(tag = "1.2.0", assets = it), 1, debug = false)) }
    }

    @Test
    fun notesBecomePlainLines() {
        val body = "### Changes\r\n\r\n- **Bold** and `code`\r\n* [link](https://x) here\r\nplain text\r\n" +
            "  + nested\r\n1. numbered\r\n- five\r\n- six\r\n"
        val expected = listOf("Bold and code", "link here", "nested", "numbered", "five", "six")
        assertEquals(listOf(NoteGroup(null, expected)), notesLines(body))
        assertEquals(emptyList<NoteGroup>(), notesLines(null))
    }

    @Test
    fun notesAreGroupedByHeading() {
        val body = "- no heading\r\n### Removed\r\n- gone\r\n### Fixed\r\n- fixed\r\n### Changed\r\n\r\n" +
            "### Added\r\n- added\r\n### removed \r\n- also gone\r\n### Other\r\n- unknown\r\n"
        val expected = listOf(
            NoteGroup(null, listOf("no heading", "unknown")),
            NoteGroup(NoteSection.ADDED, listOf("added")),
            NoteGroup(NoteSection.FIXED, listOf("fixed")),
            NoteGroup(NoteSection.REMOVED, listOf("gone", "also gone")),
        )
        assertEquals(expected, notesLines(body))
    }

    @Test
    fun notesOfRealReleasesKeepEveryLine() {
        val changelog = File("CHANGELOG.md").readText()
        listOf("1.3.0", "1.2.0").forEach { version ->
            // The body of a release is its CHANGELOG section (scripts/release.sh).
            val body = changelog.substringAfter("## $version - ").substringAfter('\n').substringBefore("\n## ")
            val items = body.lines().count { it.startsWith("- ") }
            assertTrue(version, items > 0)
            assertEquals(version, items, notesLines(body).sumOf { it.notes.size })
        }
    }

    @Test
    fun notesOfABrokenReleaseAreCapped() {
        assertEquals(200, notesLines("- a\n".repeat(1_000)).single().notes.size)
        val long = notesLines("- " + "a".repeat(100_000) + "\n- b").single().notes
        assertEquals(listOf(19_998), long.map { it.length })
    }

    @Test
    fun notesScrollStepsAndStopsAtTheEnds() {
        // current, direction, content height -> position; step 60, viewport 200.
        listOf(
            listOf(0, 1, 500, 60),
            listOf(60, -1, 500, 0),
            listOf(0, -1, 500, 0),
            listOf(280, 1, 500, 300),
            listOf(300, 1, 500, 300),
            // Short notes do not scroll.
            listOf(0, 1, 150, 0),
        ).forEach { (current, direction, content, expected) ->
            assertEquals("$current $direction $content", expected, notesScroll(current, direction, 60, content, 200))
        }
    }

    @Test
    fun focusGoesToThePrimaryButtonOfANewState() {
        val offer = UpdateState.Offer(info)
        val loading = UpdateState.Downloading(info)
        val permission = UpdateState.Permission(info)
        val network = UpdateState.Failed(info, Failure.NETWORK, UpdateStep.DOWNLOAD)
        val corrupt = UpdateState.Failed(info, Failure.CORRUPT, UpdateStep.CHECK)
        val identity = UpdateState.Failed(info, Failure.IDENTITY, UpdateStep.CHECK)
        val primary = WindowButton.PRIMARY
        val cancel = WindowButton.CANCEL
        val cases = listOf(
            listOf(UpdateState.Hidden, offer, null, primary),
            listOf(offer, loading, primary, cancel),
            listOf(loading, loading.copy(bytes = 7), cancel, cancel),
            listOf(loading, permission, cancel, primary),
            listOf(loading, network, cancel, primary),
            listOf(loading, corrupt, cancel, cancel),
            listOf(UpdateState.Checking(info), identity, cancel, cancel),
            // Offer again after a refused install.
            listOf(UpdateState.Confirming(info), offer.copy(refused = true), cancel, primary),
            // The same state again keeps the choice of the user.
            listOf(offer, offer, cancel, cancel),
            listOf(permission, permission, cancel, cancel),
        )
        cases.forEach { case ->
            val (old, new, focused, expected) = case
            val result = focusAfter(old as UpdateState, new as UpdateState.Shown, focused as WindowButton?)
            assertEquals("$case", expected, result)
        }
    }

    @Test
    fun spaceNeedsTwiceTheFileAboveTheReserve() {
        val gb = 1024L * 1024 * 1024
        val reserve = 500L * 1024 * 1024
        assertTrue(hasSpace(reserve + 200, 4 * gb, 100))
        assertTrue(!hasSpace(reserve + 199, 4 * gb, 100))
        // A large device keeps 10 % of its storage.
        assertTrue(!hasSpace(reserve + 200, 100 * gb, 100))
    }

    @Test
    fun theFileStaysWhileADownloadOrAnInstallNeedsIt() {
        val kept = listOf(
            UpdateState.Downloading(info),
            UpdateState.Checking(info),
            UpdateState.Permission(info),
            UpdateState.HandingOver(info),
            UpdateState.Confirming(info),
        )
        val dropped = listOf(
            UpdateState.Hidden,
            UpdateState.Offer(info),
            UpdateState.Failed(info, Failure.INSTALL, UpdateStep.CONFIRM),
        )
        kept.forEach { assertTrue("$it", !mayDropFile(it)) }
        dropped.forEach { assertTrue("$it", mayDropFile(it)) }
    }

    @Test
    fun windowTransitions() {
        val offer = UpdateState.Offer(info)
        val loading = UpdateState.Downloading(info)
        val permission = UpdateState.Permission(info)
        val checking = UpdateState.Checking(info)
        val handing = UpdateState.HandingOver(info)
        val confirming = UpdateState.Confirming(info)
        fun failed(failure: Failure, step: UpdateStep, detail: Long = 0L) = UpdateState.Failed(info, failure, step, detail)
        val cases = listOf(
            Triple(UpdateState.Hidden, UpdateEvent.Found(info), offer),
            Triple(offer, UpdateEvent.Start(true), loading),
            Triple(offer, UpdateEvent.Start(false, 700L), failed(Failure.NO_SPACE, UpdateStep.DOWNLOAD, 700L)),
            Triple(offer, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(loading, UpdateEvent.Progress(7, 3), loading.copy(bytes = 7, bytesPerSecond = 3)),
            Triple(loading, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(loading, UpdateEvent.VideoStarted, offer),
            Triple(loading, UpdateEvent.DownloadFailed(Failure.NETWORK), failed(Failure.NETWORK, UpdateStep.DOWNLOAD)),
            Triple(loading, UpdateEvent.DownloadFailed(Failure.HTTP, 404), failed(Failure.HTTP, UpdateStep.DOWNLOAD, 404)),
            Triple(loading, UpdateEvent.DownloadFailed(Failure.CORRUPT), failed(Failure.CORRUPT, UpdateStep.CHECK)),
            Triple(loading, UpdateEvent.Downloaded, checking),
            Triple(checking, UpdateEvent.Verified(true), handing),
            Triple(checking, UpdateEvent.Verified(false), permission),
            Triple(checking, UpdateEvent.DownloadFailed(Failure.IDENTITY), failed(Failure.IDENTITY, UpdateStep.CHECK)),
            Triple(checking, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(failed(Failure.NETWORK, UpdateStep.DOWNLOAD), UpdateEvent.Start(true), loading),
            Triple(permission, UpdateEvent.PermissionReturned(true), handing),
            Triple(permission, UpdateEvent.PermissionReturned(false), permission),
            Triple(permission, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(handing, UpdateEvent.ConfirmOpened, confirming),
            Triple(handing, UpdateEvent.InstallFailed(), failed(Failure.INSTALL, UpdateStep.HAND_OVER)),
            Triple(handing, UpdateEvent.InstallRefused, offer.copy(refused = true)),
            Triple(handing, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(confirming, UpdateEvent.InstallRefused, offer.copy(refused = true)),
            Triple(confirming, UpdateEvent.InstallFailed(-4), failed(Failure.INSTALL, UpdateStep.CONFIRM, -4)),
            Triple(confirming, UpdateEvent.Cancel, UpdateState.Hidden),
        )
        cases.forEach { (from, event, to) -> assertEquals("$from + $event", to, reduce(from, event)) }
    }

    @Test
    fun lateEventsChangeNothing() {
        val cases = listOf(
            UpdateState.Hidden to UpdateEvent.Downloaded,
            UpdateState.Hidden to UpdateEvent.Progress(1),
            UpdateState.Hidden to UpdateEvent.DownloadFailed(Failure.NETWORK),
            UpdateState.Offer(info) to UpdateEvent.Downloaded,
            UpdateState.Offer(info) to UpdateEvent.PermissionReturned(true),
            UpdateState.Downloading(info) to UpdateEvent.Start(true),
            UpdateState.Downloading(info) to UpdateEvent.Found(info),
            UpdateState.Downloading(info) to UpdateEvent.Verified(true),
            UpdateState.Checking(info) to UpdateEvent.Progress(5),
            UpdateState.Checking(info) to UpdateEvent.VideoStarted,
            UpdateState.HandingOver(info) to UpdateEvent.VideoStarted,
            UpdateState.Confirming(info) to UpdateEvent.ConfirmOpened,
            // A late answer of the session after the window failed or closed.
            UpdateState.Hidden to UpdateEvent.InstallRefused,
            UpdateState.Failed(info, Failure.NETWORK, UpdateStep.DOWNLOAD) to UpdateEvent.ConfirmOpened,
        )
        cases.forEach { (state, event) -> assertSame("$state + $event", state, reduce(state, event)) }
    }

    @Test
    fun stepsOfEveryState() {
        val host = "host"
        val file = "a.apk"
        fun lines(vararg parts: Pair<StepStatus, StepFact?>) =
            UpdateStep.entries.zip(parts.toList()).map { (step, part) -> StepLine(step, part.first, part.second) }
        val wait = StepStatus.WAITING to null
        val done1 = StepStatus.DONE to StepFact.Received(100)
        val done2 = StepStatus.DONE to StepFact.ChecksPassed
        val done3 = StepStatus.DONE to StepFact.InstallerOpened
        val cases = listOf(
            UpdateState.Offer(info) to emptyList<StepLine>(),
            UpdateState.Downloading(info) to lines(StepStatus.NOW to StepFact.Connecting(host), wait, wait, wait),
            UpdateState.Downloading(info, 40, 10) to lines(
                StepStatus.NOW to StepFact.Receiving(host, file, 40, 100, 10, 6),
                wait, wait, wait,
            ),
            UpdateState.Checking(info) to lines(done1, StepStatus.NOW to StepFact.ShaMatches, wait, wait),
            UpdateState.Permission(info) to lines(done1, done2, wait, wait),
            UpdateState.HandingOver(info) to lines(done1, done2, StepStatus.NOW to null, wait),
            UpdateState.Confirming(info) to lines(done1, done2, done3, StepStatus.NOW to StepFact.ConfirmQuestion),
            UpdateState.Failed(info, Failure.HTTP, UpdateStep.DOWNLOAD, 404) to
                lines(StepStatus.FAILED to StepFact.Http(404), wait, wait, wait),
            UpdateState.Failed(info, Failure.NO_SPACE, UpdateStep.DOWNLOAD, 700) to
                lines(StepStatus.FAILED to StepFact.NoSpace(700), wait, wait, wait),
            UpdateState.Failed(info, Failure.NETWORK, UpdateStep.DOWNLOAD) to
                lines(StepStatus.FAILED to StepFact.NoNetwork, wait, wait, wait),
            UpdateState.Failed(info, Failure.CORRUPT, UpdateStep.CHECK) to
                lines(done1, StepStatus.FAILED to StepFact.ChecksumMismatch, wait, wait),
            UpdateState.Failed(info, Failure.INSTALL, UpdateStep.CONFIRM, -4) to
                lines(done1, done2, done3, StepStatus.FAILED to StepFact.InstallFailed(-4)),
        )
        cases.forEach { (state, expected) -> assertEquals("$state", expected, stepLines(state)) }
    }

    @Test
    fun logGetsTheStartAndTheEndOfEachStep() {
        val loading = UpdateState.Downloading(info, 5, 1)
        // Progress inside one step is no log line; a step that ends and the next that starts are.
        assertEquals(emptyList<StepLine>(), stepChanges(loading, loading.copy(bytes = 6)))
        assertEquals(
            listOf(
                StepLine(UpdateStep.DOWNLOAD, StepStatus.DONE, StepFact.Received(100)),
                StepLine(UpdateStep.CHECK, StepStatus.NOW, StepFact.ShaMatches),
            ),
            stepChanges(loading, UpdateState.Checking(info)),
        )
        assertEquals(1, stepChanges(UpdateState.Offer(info), UpdateState.Downloading(info)).size)
    }

    @Test
    fun speedOverTheLastTwoSeconds() {
        val meter = Throughput()
        // time ms, bytes, expected bytes per second; one sample has no speed.
        listOf(
            Triple(0L, 0L, 0L),
            Triple(1000L, 2000L, 2000L),
            Triple(2000L, 6000L, 3000L),
            // The first sample leaves the 2 s window: 1000..3000 ms, 10000 - 2000 bytes.
            Triple(3000L, 10000L, 4000L),
            // A stall: the old samples are out of the window.
            Triple(9000L, 10000L, 0L),
        ).forEach { (time, bytes, expected) -> assertEquals("$time", expected, meter.add(time, bytes)) }
    }

    @Test
    fun timeLeftAndSpeedText() {
        listOf(
            Triple(100L, 10L, 10L),
            Triple(101L, 10L, 11L),
            Triple(0L, 10L, 0L),
        ).forEach { (remaining, speed, expected) -> assertEquals(expected, secondsLeft(remaining, speed)) }
        assertNull(secondsLeft(100, 0))
        val mb = 1024L * 1024L
        assertEquals("4,1", formatMbTenths(mb * 41 / 10 + 1))
        assertEquals("0,3", formatMbTenths(mb * 3 / 10 + 1))
        assertEquals("host" to "a.apk", hostOf("https://host/a.apk?x=1") to fileOf("https://host/a.apk?x=1"))
    }

    @Test
    fun installerAnswerMapsToTheWindow() {
        listOf(
            // OK = installed, CANCELED = "Cancel" of the system screen, FIRST_USER and others = failed.
            Activity.RESULT_OK to InstallerResult.DONE,
            Activity.RESULT_CANCELED to InstallerResult.REFUSED,
            Activity.RESULT_FIRST_USER to InstallerResult.FAILED,
            2 to InstallerResult.FAILED,
        ).forEach { (code, expected) -> assertEquals("$code", expected, installerResult(code)) }
    }

    @Test
    fun apkMustBeTheSameAppAndNewer() {
        val own = ApkIdentity("pub.tushflix", 10101, setOf("c"))
        assertTrue(acceptsApk(own, own.copy(versionCode = 10102)))
        listOf(
            null,
            own,
            own.copy(versionCode = 10100),
            own.copy(versionCode = 10102, packageName = "pub.tushflix.debug"),
            own.copy(versionCode = 10102, certificates = setOf("d")),
            own.copy(versionCode = 10102, certificates = emptySet()),
        ).forEach { assertTrue("$it", !acceptsApk(own, it)) }
    }
}
