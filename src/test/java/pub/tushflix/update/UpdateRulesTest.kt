package pub.tushflix.update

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
        val network = UpdateState.Failed(info, Failure.NETWORK)
        val corrupt = UpdateState.Failed(info, Failure.CORRUPT)
        val primary = WindowButton.PRIMARY
        val cancel = WindowButton.CANCEL
        val cases = listOf(
            listOf(UpdateState.Hidden, offer, null, primary),
            listOf(offer, loading, primary, cancel),
            listOf(loading, loading.copy(bytes = 7), cancel, cancel),
            listOf(loading, permission, cancel, primary),
            listOf(loading, network, cancel, primary),
            listOf(loading, corrupt, cancel, cancel),
            // Offer again after a refused install.
            listOf(UpdateState.Installing(info), offer, cancel, primary),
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
        val kept = listOf(UpdateState.Downloading(info), UpdateState.Permission(info), UpdateState.Installing(info))
        val dropped = listOf(UpdateState.Hidden, UpdateState.Offer(info), UpdateState.Failed(info, Failure.INSTALL))
        kept.forEach { assertTrue("$it", !mayDropFile(it)) }
        dropped.forEach { assertTrue("$it", mayDropFile(it)) }
    }

    @Test
    fun windowTransitions() {
        val offer = UpdateState.Offer(info)
        val loading = UpdateState.Downloading(info)
        val permission = UpdateState.Permission(info)
        val installing = UpdateState.Installing(info)
        fun failed(failure: Failure) = UpdateState.Failed(info, failure)
        val cases = listOf(
            Triple(UpdateState.Hidden, UpdateEvent.Found(info), offer),
            Triple(offer, UpdateEvent.Start(true), loading),
            Triple(offer, UpdateEvent.Start(false), failed(Failure.NO_SPACE)),
            Triple(offer, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(loading, UpdateEvent.Progress(7), loading.copy(bytes = 7)),
            Triple(loading, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(loading, UpdateEvent.VideoStarted, offer),
            Triple(loading, UpdateEvent.DownloadFailed(Failure.NETWORK), failed(Failure.NETWORK)),
            Triple(loading, UpdateEvent.DownloadFailed(Failure.CORRUPT), failed(Failure.CORRUPT)),
            Triple(loading, UpdateEvent.Downloaded(true), installing),
            Triple(loading, UpdateEvent.Downloaded(false), permission),
            Triple(failed(Failure.NETWORK), UpdateEvent.Start(true), loading),
            Triple(permission, UpdateEvent.PermissionReturned(true), installing),
            Triple(permission, UpdateEvent.PermissionReturned(false), permission),
            Triple(permission, UpdateEvent.Cancel, UpdateState.Hidden),
            Triple(installing, UpdateEvent.InstallRefused, offer),
            Triple(installing, UpdateEvent.InstallFailed, failed(Failure.INSTALL)),
            Triple(installing, UpdateEvent.Cancel, UpdateState.Hidden),
        )
        cases.forEach { (from, event, to) -> assertEquals("$from + $event", to, reduce(from, event)) }
    }

    @Test
    fun lateEventsChangeNothing() {
        val cases = listOf(
            UpdateState.Hidden to UpdateEvent.Downloaded(true),
            UpdateState.Hidden to UpdateEvent.Progress(1),
            UpdateState.Hidden to UpdateEvent.DownloadFailed(Failure.NETWORK),
            UpdateState.Offer(info) to UpdateEvent.Downloaded(true),
            UpdateState.Offer(info) to UpdateEvent.PermissionReturned(true),
            UpdateState.Downloading(info) to UpdateEvent.Start(true),
            UpdateState.Downloading(info) to UpdateEvent.Found(info),
            UpdateState.Installing(info) to UpdateEvent.VideoStarted,
        )
        cases.forEach { (state, event) -> assertSame("$state + $event", state, reduce(state, event)) }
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
