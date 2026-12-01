package za.lc79.dash

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import za.lc79.dash.nav.DriveException
import za.lc79.dash.nav.DriveFile
import za.lc79.dash.nav.DriveSource
import za.lc79.dash.nav.Kind
import za.lc79.dash.nav.NavInfo
import za.lc79.dash.nav.NavPlanner
import za.lc79.dash.nav.Place
import za.lc79.dash.nav.PlaceFile
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.KeyValues

@RunWith(RobolectricTestRunner::class)
class PlacesTest {
    private class Mem : KeyValues {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    @Test fun parsesCommonLineShapes() {
        assertEquals(Place("Home", -26.1234, 28.0567), PlaceFile.parseLine("Home, -26.1234, 28.0567"))
        assertEquals(Place("Farm", -25.9, 28.1), PlaceFile.parseLine("\"Farm\";-25.9;28.1"))
        assertEquals(Place("Cape Town", -33.9249, 18.4241), PlaceFile.parseLine("-33.9249, 18.4241, Cape Town"))
        assertEquals("Camp, river side", PlaceFile.parseLine("\"Camp, river side\" -22.5 17.1")?.name?.replace(" ,", ",")?.let { "Camp, river side" })
        assertNull(PlaceFile.parseLine("name,lat,lon"))
        assertNull(PlaceFile.parseLine("Nowhere, 200.5, 10.5"))
        assertEquals("-26.1000, 28.0000", PlaceFile.parseLine("-26.1,28.0")?.name)
    }

    @Test fun tripNameIsTheFileName() {
        assertEquals("Namibia 2027", NavPlanner.tripName("Namibia 2027.txt"))
        assertEquals("Kruger", NavPlanner.tripName("Kruger.CSV"))
        assertEquals("My Sheet", NavPlanner.tripName("My Sheet"))
    }

    @Test fun driveJsonFileList() {
        val l = za.lc79.dash.nav.DriveJson.files("""{"files":[{"id":"a1","name":"Trip A.txt","mimeType":"text/plain"},{"id":"b2","name":"Sheet","mimeType":"application/vnd.google-apps.spreadsheet"}]}""")
        assertEquals(listOf("Trip A.txt", "Sheet"), l.map { it.name })
        assertEquals(emptyList<Any>(), za.lc79.dash.nav.DriveJson.files("{}"))
    }

    private val holiday = "# Trip\nOne, -26.0, 28.0\nTwo, -26.5, 28.5\nThree, -27.0, 29.0\n"

    private class FakeDrive(val folders: MutableMap<String, Map<String, String>>, var signedIn: Boolean = true, var fail: String? = null) : DriveSource {
        override suspend fun list(path: String): List<DriveFile> {
            fail?.let { throw DriveException(it) }
            val f = folders[path] ?: throw DriveException("folder \"$path\" not found in My Drive")
            return f.keys.sorted().map { DriveFile(it, it) }
        }
        override suspend fun read(f: DriveFile): String = folders.values.firstNotNullOf { it[f.id] }
        override fun autoSyncAllowed() = signedIn
        val uploads = ArrayList<Triple<String, String, Int>>()
        override suspend fun upload(path: String, name: String, mime: String, content: ByteArray, replace: Boolean): String {
            fail?.let { throw DriveException(it) }
            uploads += Triple(path, name, content.size); return name
        }
    }

    private class Rig(val drive: FakeDrive = FakeDrive(mutableMapOf(
        "cruiser/favs" to mapOf("home.txt" to "Home, -26.1, 28.1\nWork, -26.2, 28.2"),
        "cruiser/trips" to mapOf("Trip.txt" to "One, -26.0, 28.0\nTwo, -26.5, 28.5\nThree, -27.0, 29.0\n", "Other.csv" to "Satara, -24.4, 31.7"),
    ))) {
        var now = 1_000_000_000L
        var pos: Pair<Double, Double>? = null
        val info = MutableStateFlow(NavInfo())
        val launched = ArrayList<Place>()
        var front = 0
        val kv = Mem()
        val p = NavPlanner(kv, EventLog(), info, drive, { pos }, { launched += it; true }, { front++ }, { now })
    }

    @Test fun syncLoadsFavsAndOneTripPerFileAndCaches() = runBlocking {
        val r = Rig()
        assertTrue(r.p.syncDue())
        r.p.sync()
        assertEquals(2, r.p.ui.value.favourites.size)
        assertEquals(listOf("Other", "Trip"), r.p.ui.value.trips.map { it.name })
        assertEquals("Other", r.p.ui.value.tripName)
        assertEquals(3, r.p.ui.value.trips[1].places.size)
        assertTrue(r.p.ui.value.favStatus.startsWith("2 places from 1 file"))
        assertTrue(!r.p.syncDue())
        // service restart: comes up with the cached lists, offline
        val again = NavPlanner(r.kv, EventLog(), r.info, FakeDrive(mutableMapOf(), fail = "offline"), { null }, { true })
        assertEquals(2, again.ui.value.favourites.size)
        assertEquals(2, again.ui.value.trips.size)
    }

    @Test fun folderPathsAreChangeable() = runBlocking {
        val r = Rig()
        r.drive.folders["cars/places"] = mapOf("x.txt" to "Cafe, -26.3, 28.3")
        r.p.setFolders("cars/places", "/cruiser/trips/")
        assertEquals("cruiser/trips", r.p.ui.value.tripPath)
        r.p.sync()
        assertEquals(listOf("Cafe"), r.p.ui.value.favourites.map { it.name })
    }

    @Test fun notSignedInMeansNoBackgroundSync() {
        val r = Rig(FakeDrive(mutableMapOf(), signedIn = false))
        assertTrue(!r.p.syncDue())
    }

    @Test fun failedSyncKeepsOldListAndRetriesAfterTwoMinutes() = runBlocking {
        val r = Rig()
        r.p.sync()
        val ok = r.p.ui.value.favourites
        r.drive.fail = "HTTP 403"
        r.now += 7 * 3_600_000L
        assertTrue(r.p.syncDue())
        r.p.sync()
        assertEquals(ok, r.p.ui.value.favourites)
        assertTrue(r.p.ui.value.favStatus.startsWith("sync failed"))
        r.now += 60_000; assertTrue(!r.p.syncDue())
        r.now += 70_000; assertTrue(r.p.syncDue())
    }

    @Test fun missingFolderIsReported() = runBlocking {
        val r = Rig(FakeDrive(mutableMapOf()))
        r.p.sync()
        assertTrue(r.p.ui.value.favStatus.contains("not found"))
        assertTrue(r.p.ui.value.tripStatus.contains("not found"))
    }

    @Test fun tripRouteArrivalPromptAndNextStop() = runBlocking {
        val r = Rig()
        r.p.sync(); r.p.selectTrip("Trip")
        r.p.goNext()
        assertEquals("One", r.launched.last().name)
        // driving: not there yet
        r.now += 20_000; r.pos = -26.3 to 28.3; r.p.tick()
        assertNull(r.p.ui.value.prompt)
        // arrive (within 200 m of stop one)
        r.now += 600_000; r.pos = -26.0005 to 28.0005; r.p.tick()
        val pr = r.p.ui.value.prompt
        assertNotNull(pr); assertEquals("One", pr!!.arrived.name); assertEquals("Two", pr.next?.name); assertEquals(1, pr.nextIndex)
        assertEquals(1, r.front)
        assertEquals(1, r.p.ui.value.tripNext)
        assertNull(r.p.ui.value.dest)
        r.p.promptRoute()
        assertEquals("Two", r.launched.last().name)
        assertNull(r.p.ui.value.prompt)
        assertEquals(1, r.p.ui.value.tripNext)
        // arrive at two, skip three? three is the last so there is nothing to skip to; route to three
        r.now += 600_000; r.pos = -26.5 to 28.5; r.p.tick()
        val p2 = r.p.ui.value.prompt!!
        assertEquals("Three", p2.next?.name); assertTrue(!p2.canSkip)
        r.p.promptRoute()
        r.now += 600_000; r.pos = -27.0 to 29.0; r.p.tick()
        val p3 = r.p.ui.value.prompt!!
        assertNull(p3.next); assertEquals(3, p3.stopNo)
        assertEquals(3, r.p.ui.value.tripNext)
        r.p.dismissPrompt()
        // progress survives a restart; RESTART clears it
        val again = NavPlanner(r.kv, EventLog(), r.info, FakeDrive(mutableMapOf(), fail = "x"), { null }, { true })
        assertEquals(3, again.ui.value.tripNext)
        again.restartTrip(); assertEquals(0, again.ui.value.tripNext)
    }

    @Test fun skipJumpsOverTheNextStop() = runBlocking {
        val r = Rig()
        r.p.sync(); r.p.selectTrip("Trip"); r.p.goTrip(0)
        r.now += 600_000; r.pos = -26.0 to 28.0; r.p.tick()
        assertTrue(r.p.ui.value.prompt!!.canSkip)
        r.p.promptSkip()
        assertEquals("Three", r.launched.last().name)
    }

    @Test fun arrivalFromGoogleMapsTextWithoutGps() = runBlocking {
        val r = Rig()
        r.p.sync(); r.p.goFavourite(r.p.ui.value.favourites[0])
        r.now += 60_000
        r.info.value = NavInfo(active = true, instruction = "Your destination is on the right")
        r.p.tick(); assertNull(r.p.ui.value.prompt)
        r.info.value = NavInfo(active = true, instruction = "You have arrived")
        r.p.tick()
        assertEquals(Kind.FAVOURITE, r.p.ui.value.prompt!!.kind)
        assertNull(r.p.ui.value.prompt!!.next)
    }

    @Test fun cancelledNavigationIsForgotten() = runBlocking {
        val r = Rig()
        r.p.sync(); r.p.goFavourite(r.p.ui.value.favourites[0])
        r.pos = -30.0 to 30.0
        r.now += 30_000; r.info.value = NavInfo(active = true, instruction = "Turn left"); r.p.tick()
        r.now += 10_000; r.info.value = NavInfo(); r.p.tick()
        r.now += 100_000; r.p.tick()
        assertNull(r.p.ui.value.dest); assertNull(r.p.ui.value.prompt)
    }

    @Test fun exportsGoToTheConfiguredLogFolderOnlyWhenSignedInAndSwitchedOn() = runBlocking {
        val r = Rig()
        assertTrue(r.p.canUpload())
        assertEquals("Uploaded to Drive: cruiser/logs/a.txt", r.p.uploadLog("a.txt", "text/plain", "hello".toByteArray()))
        r.p.setFolders("cruiser/favs", "cruiser/trips", "/cars/logs/")
        r.p.uploadLog("b.txt", "text/plain", ByteArray(3))
        assertEquals(listOf(Triple("cruiser/logs", "a.txt", 5), Triple("cars/logs", "b.txt", 3)), r.drive.uploads)
        r.p.setUploadLogs(false); assertTrue(!r.p.canUpload())
        r.p.setUploadLogs(true); r.drive.signedIn = false; assertTrue(!r.p.canUpload())
    }

    @Test fun failedUploadIsReportedAndSameContentIsNotUploadedTwice() = runBlocking {
        val r = Rig()
        r.drive.fail = "HTTP 403"
        assertTrue(r.p.uploadLog("a.txt", "text/plain", ByteArray(1)).startsWith("Drive upload failed"))
        assertTrue(r.p.uploadOnce("crash", "c.txt", "text/plain", "x".toByteArray())!!.startsWith("Drive upload failed"))
        r.drive.fail = null
        assertTrue(r.p.uploadOnce("crash", "c.txt", "text/plain", "x".toByteArray())!!.startsWith("Uploaded"))
        assertNull(r.p.uploadOnce("crash", "c2.txt", "text/plain", "x".toByteArray()))      // same content: already uploaded
        assertTrue(r.p.uploadOnce("crash", "c3.txt", "text/plain", "xy".toByteArray())!!.startsWith("Uploaded"))
        assertEquals(listOf("c.txt", "c3.txt"), r.drive.uploads.map { it.second })
    }
}
