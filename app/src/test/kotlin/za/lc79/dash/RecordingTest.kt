package za.lc79.dash

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.nav.DriveFile
import za.lc79.dash.nav.DriveSource
import za.lc79.dash.nav.NavInfo
import za.lc79.dash.nav.NavPlanner
import za.lc79.dash.nav.RecordingUploader
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.KeyValues

class RecordingTest {
    private class Mem : KeyValues {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    private class RecDrive : DriveSource {
        var signedIn = true
        var fail: String? = null
        class Up(val path: String, val name: String, val size: Int, val replace: Boolean)
        val ups = ArrayList<Up>()
        override suspend fun list(path: String) = emptyList<DriveFile>()
        override suspend fun read(f: DriveFile) = ""
        override fun autoSyncAllowed() = signedIn
        override suspend fun upload(path: String, name: String, mime: String, content: ByteArray, replace: Boolean): String {
            fail?.let { throw za.lc79.dash.nav.DriveException(it) }
            ups += Up(path, name, content.size, replace); return name
        }
    }

    private fun rig(dir: File, now: Long, drive: RecDrive = RecDrive()): Triple<RecordingUploader, NavPlanner, RecDrive> {
        val kv = Mem()
        val planner = NavPlanner(kv, EventLog(), MutableStateFlow(NavInfo()), drive, { null }, { true })
        val up = RecordingUploader(
            listOf(RecordingUploader.Source(File(dir, "rec"), "rec-", "recordings"), RecordingUploader.Source(dir, "trip-", "trips")),
            planner, kv, { now },
        )
        return Triple(up, planner, drive)
    }

    private fun file(dir: File, name: String, text: String, ageMs: Long, now: Long): File =
        File(dir, name).also { it.parentFile!!.mkdirs(); it.writeText(text); it.setLastModified(now - ageMs) }

    @Test fun uploadsFinishedFilesOnceAndWaitsForTheDayInProgress() = runBlocking {
        val dir = createTempDir("recs"); val now = System.currentTimeMillis()
        file(dir, "rec/rec-20261130.csv", "t,rpm\n1,800\n", 3_600_000, now)
        file(dir, "rec/rec-20261201.csv", "t,rpm\n1,900\n", 5_000, now)         // still being written
        file(dir, "trip-20261130-1.csv", "t,id\n1,2\n", 7_200_000, now)
        val (up, _, drive) = rig(dir, now)
        assertEquals("Uploaded 2 recording files to Drive.", up.run(force = false))
        assertEquals(setOf("cruiser/logs/recordings/rec-20261130.csv", "cruiser/logs/trips/trip-20261130-1.csv"), drive.ups.map { it.path + "/" + it.name }.toSet())
        assertTrue(drive.ups.all { it.replace })
        assertEquals("Recordings are up to date.", up.run(force = false))
        assertEquals(2, drive.ups.size)
        // the day in progress is sent when asked for, and again when it has grown
        assertEquals("Uploaded 1 recording file to Drive.", up.run(force = true))
        File(dir, "rec/rec-20261201.csv").appendText("2,950\n")
        assertEquals("Uploaded 1 recording file to Drive.", up.run(force = true))
        assertEquals(4, drive.ups.size)
    }

    @Test fun doesNothingUnlessSignedInAndSwitchedOn() = runBlocking {
        val dir = createTempDir("recs"); val now = System.currentTimeMillis()
        file(dir, "rec/rec-20261130.csv", "t,rpm\n1,800\n", 3_600_000, now)
        val (up, planner, drive) = rig(dir, now)
        drive.signedIn = false
        assertEquals("", up.run(force = false)); assertEquals("", up.run(force = true))
        drive.signedIn = true; planner.setUploadRecordings(false)
        assertEquals("", up.run(force = false))                      // switched off: the automatic run stays quiet
        assertTrue(up.run(force = true).startsWith("Uploaded"))     // but UPLOAD NOW still works
    }

    @Test fun aFailureIsReportedAndRetriedLater() = runBlocking {
        val dir = createTempDir("recs"); val now = System.currentTimeMillis()
        file(dir, "rec/rec-20261130.csv", "t,rpm\n1,800\n", 3_600_000, now)
        val (up, planner, drive) = rig(dir, now)
        drive.fail = "HTTP 403"
        assertTrue(up.run(force = false).startsWith("Drive upload failed"))
        assertTrue(planner.ui.value.recStatus.startsWith("Drive upload failed"))
        drive.fail = null
        assertTrue(up.run(force = false).startsWith("Uploaded"))
    }

    @Test fun bigFilesAreSplitAtLineEndsWithTheHeaderRepeated() {
        val header = "t,rpm"
        val body = (1..2_000).joinToString("\n") { "$it,${800 + it % 50}" }
        val bytes = "$header\n$body\n".toByteArray()
        val parts = RecordingUploader.split(bytes, max = 5_000)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.size <= 5_000 && String(it).startsWith("$header\n") && String(it).endsWith("\n") })
        val rejoined = parts.joinToString("") { String(it).removePrefix("$header\n") }
        assertEquals(body + "\n", rejoined)
        assertEquals("rec-1.part2.csv", RecordingUploader.partName("rec-1.csv", 1, 3))
        assertEquals("rec-1.csv", RecordingUploader.partName("rec-1.csv", 0, 1))
        assertEquals(1, RecordingUploader.split(ByteArray(100), 5_000).size)
    }
}
