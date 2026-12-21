package pub.tushflix.update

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
        val expected = listOf("Bold and code", "link here", "nested", "numbered", "five").map { Note(it) }
        assertEquals(expected, notesLines(body))
        assertEquals(emptyList<Note>(), notesLines(null))
    }

    @Test
    fun notesUnderRemovedAreMarked() {
        val body = "- no heading\r\n### Added\r\n- added\r\n### Removed\r\n\r\n- gone\r\n### Fixed\r\n- fixed\r\n" +
            "### removed \r\n- also gone\r\n### Other\r\n- sixth\r\n"
        val expected = listOf(
            Note("no heading"),
            Note("added"),
            Note("gone", removed = true),
            Note("fixed"),
            Note("also gone", removed = true),
        )
        assertEquals(expected, notesLines(body))
        // An unknown heading ends the "Removed" part.
        assertEquals(
            listOf(Note("gone", removed = true), Note("other")),
            notesLines("### Removed\n- gone\n### Other\n- other"),
        )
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
