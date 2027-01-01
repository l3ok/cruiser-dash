package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import za.lc79.dash.media.SessionInfo
import za.lc79.dash.media.SpDevice
import za.lc79.dash.media.SpotifyApi
import za.lc79.dash.media.SpotifyAuth
import za.lc79.dash.media.Station
import za.lc79.dash.media.TuneIn
import za.lc79.dash.media.chooseDevice
import za.lc79.dash.media.pickSession

@RunWith(RobolectricTestRunner::class)
class MediaTest {
    private val search = """
 { "head": {"title": "Search Results: jacaranda", "status": "200"}, "body": [
 { "element" : "outline", "type" : "link", "text" : "Artist: A Jacarandá", "URL" : "http://opml.radiotime.com/Browse.ashx?id=m662933", "guide_id" : "m662933" },
 { "element" : "outline", "type" : "audio", "text" : "Jacaranda FM", "URL" : "http://opml.radiotime.com/Tune.ashx?id=s6410", "bitrate" : "128", "guide_id" : "s6410",
   "subtext" : "The Drive with Rob & Roz", "formats" : "aac,mp3", "item" : "station", "image" : "http://cdn-profiles.tunein.com/s6410/images/logoq.png?t=1", "preset_id" : "s6410" },
 { "element" : "outline", "type" : "link", "text" : "News Bulletins", "guide_id" : "p1383483", "item" : "show", "key" : "topics" },
 { "element" : "outline", "type" : "audio", "text" : "Some Podcast", "guide_id" : "t123", "item" : "topic" }
 ] }"""

    @Test fun searchKeepsOnlyStations() {
        val r = TuneIn.parseStations(search)
        assertEquals(1, r.size)
        assertEquals("s6410", r[0].id); assertEquals("Jacaranda FM", r[0].name); assertEquals("The Drive with Rob & Roz", r[0].sub)
        assertTrue("images are fetched over https", r[0].image.startsWith("https://"))
    }

    @Test fun streamsPreferReliableThenBitrateAndDetectPlaylists() {
        val j = """{"body":[
          {"url":"http://a/low.mp3","reliability":90,"bitrate":64,"media_type":"mp3"},
          {"url":"http://b/list.pls","reliability":100,"bitrate":32,"media_type":"pls"},
          {"url":"http://c/high.aac","reliability":100,"bitrate":128,"media_type":"aac"},
          {"url":"http://d/live.m3u8","reliability":50,"bitrate":0,"media_type":"hls"},
          {"url":"rtmp://x","reliability":100}]}"""
        val s = TuneIn.parseStreams(j)
        assertEquals(listOf("http://c/high.aac", "http://b/list.pls", "http://a/low.mp3", "http://d/live.m3u8"), s.map { it.url })
        assertTrue(s[1].isPlaylist); assertFalse(s[3].isPlaylist)
    }

    @Test fun playlistFirstEntry() {
        assertEquals("http://x/stream", TuneIn.firstEntry("[playlist]\nNumberOfEntries=1\nFile1=http://x/stream\nTitle1=X\n"))
        assertEquals("http://y/s.mp3", TuneIn.firstEntry("#EXTM3U\n#EXTINF:-1,Y\nhttp://y/s.mp3\n"))
        assertNull(TuneIn.firstEntry("nothing here"))
    }

    @Test fun stationRoundTripsThroughTheFavouritesFile() {
        val s = Station("s1", "A|B Radio", "now", "https://i/x.png")
        val d = Station.decode(s.encode())!!
        assertEquals("s1", d.id); assertEquals("A/B Radio", d.name)   // the separator is replaced, never corrupts the line
        assertNull(Station.decode("garbage"))
    }

    @Test fun playingSessionWinsThenBuffering() {
        val l = listOf(SessionInfo("a", false), SessionInfo("b", true), SessionInfo("c", true))
        assertEquals(1, pickSession(l))
        assertEquals(2, pickSession(l, prefer = "c"))
        assertEquals(1, pickSession(listOf(SessionInfo("a", false), SessionInfo("b", false, buffering = true))))
        assertEquals(1, pickSession(listOf(SessionInfo("a", false), SessionInfo("b", false)), prefer = "b"))
        assertEquals(-1, pickSession(emptyList()))
    }

    @Test fun pkceMatchesTheRfc7636Vector() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", SpotifyAuth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val v = SpotifyAuth.newVerifier()
        assertTrue(v.length in 43..128); assertTrue(v.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test fun authorizeUrlCarriesPkceAndRedirect() {
        val u = SpotifyAuth.authorizeUrl("cid123", "v".repeat(50), "st")
        assertTrue("client_id=cid123" in u); assertTrue("code_challenge_method=S256" in u)
        assertTrue("redirect_uri=cruiserdash%3A%2F%2Fcallback" in u); assertTrue("state=st" in u)
    }

    @Test fun redirectCodeIsReadOnlyWithMatchingState() {
        assertEquals("abc", SpotifyAuth.codeFrom("cruiserdash://callback?code=abc&state=s1", "s1"))
        assertNull("state mismatch is refused", SpotifyAuth.codeFrom("cruiserdash://callback?code=abc&state=other", "s1"))
        assertNull(SpotifyAuth.codeFrom("https://accounts.spotify.com/login", "s1"))
        assertEquals("access_denied", SpotifyAuth.errorFrom("cruiserdash://callback?error=access_denied&state=s1"))
    }

    @Test fun playerChoicePrefersSavedThenHardwareNameThenActive() {
        val phone = SpDevice("1", "Sam's iPhone", "Smartphone", active = true)
        val radio = SpDevice("2", "sprd s9863a1h10", "Automobile")
        assertEquals("2", chooseDevice(listOf(phone, radio), null, listOf("s9863a1h10", "TS18"))!!.id)
        assertEquals("1", chooseDevice(listOf(phone, radio), "Sam's iPhone", listOf("s9863a1h10"))!!.id)
        assertEquals("1", chooseDevice(listOf(phone), null, listOf("zzz"))!!.id)       // falls back to the active one
        assertNull(chooseDevice(listOf(SpDevice("3", "Kitchen", "Speaker")), null, listOf("zzz")))
    }

    @Test fun spotifyJsonParsing() {
        val s = SpotifyApi.parseSearch("""{"tracks":{"items":[{"uri":"spotify:track:1","name":"Song","artists":[{"name":"A"},{"name":"B"}],"album":{"images":[{"url":"u1"}]}}]},
            "playlists":{"items":[{"uri":"spotify:playlist:9","name":"Road trip","owner":{"display_name":"me"},"images":[{"url":"u2"}]}, null]}}""")
        assertEquals(listOf("playlist", "track"), s.map { it.kind })
        assertEquals("A, B", s.first { it.kind == "track" }.sub)
        val p = SpotifyApi.parsePlaylists("""{"items":[{"uri":"spotify:playlist:9","name":"Road trip","tracks":{"total":42},"images":[]}]}""")
        assertEquals("42 tracks", p[0].sub)
        val d = SpotifyApi.parseDevices("""{"devices":[{"id":"x","name":"Car","type":"Automobile","is_active":true}]}""")
        assertTrue(d[0].active)
    }

    @Test fun tunerDetectionPicksTheFmTunerNotInternetRadio() {
        assertTrue(za.lc79.dash.media.RadioProbe.isTunerPackage("com.tw.radio"))
        assertFalse(za.lc79.dash.media.RadioProbe.isTunerPackage("com.tw.airadio"))
        assertFalse(za.lc79.dash.media.RadioProbe.isTunerPackage("tunein.player"))
        assertFalse(za.lc79.dash.media.RadioProbe.isTunerPackage("com.spotify.music"))
    }

    @Test fun tunerMessagesAreDecoded() {
        val kvs = HashMap<String, String>()
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String) = kvs[key]; override fun put(key: String, value: String) { kvs[key] = value } }
        val tw = za.lc79.dash.media.TwRadio(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), kv)
        tw.handle(1025, 1, 0, null)                 // band FM1
        tw.handle(1025, 2, 9470, "KFM 94.5 ")       // frequency + RDS name
        tw.handle(1025, 3, 7, null)
        tw.handle(1025, 0, 128, null)               // searching flag
        tw.handle(1026, 2 or (0 shl 8), 10230, "JACARANDA")
        tw.handle(1026, 3, 0, null)                 // empty slot
        val u = tw.ui.value
        assertEquals(9470, u.freq); assertEquals("KFM 94.5", u.ps); assertEquals(7, u.signal); assertTrue(u.searching)
        assertEquals("94.7 MHz", u.freqText()); assertEquals("FM1", u.bandText)
        assertEquals(listOf(10230), u.presets.map { it.freq }); assertEquals("JACARANDA", u.presets[0].name)
        assertEquals("9470", kvs["twlast"])
        tw.handle(1025, 0, 0, null)
        assertFalse(tw.ui.value.searching)
    }

    @Test fun lateRdsNameFillsAFoundStation() {
        val kvs = hashMapOf("twfound" to "10230||0")
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String) = kvs[key]; override fun put(key: String, value: String) { kvs[key] = value } }
        val tw = za.lc79.dash.media.TwRadio(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), kv)
        assertEquals("", tw.ui.value.found[0].name)
        tw.handle(1025, 2, 10230, "5FM")
        assertEquals("5FM", tw.ui.value.found[0].name)
        assertTrue(kvs["twfound"]!!.contains("5FM"))
    }

    @Test fun namedMessageForAnotherStoredStationMovesTheTunerWhenNotScanning() {
        val kvs = hashMapOf("twfound" to "10230|OLD|0")
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String) = kvs[key]; override fun put(key: String, value: String) { kvs[key] = value } }
        val tw = za.lc79.dash.media.TwRadio(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), kv)
        tw.handle(1025, 2, 9470, "KFM")
        tw.handle(1025, 2, 10230, "NEW")
        assertEquals(10230, tw.ui.value.freq); assertEquals("NEW", tw.ui.value.found[0].name)
    }

    @Test fun playlistTracksSkipRemovedSongs() {
        val j = """{"items":[{"track":null},{"track":{"uri":"spotify:track:1","name":"Song","artists":[{"name":"A"},{"name":"B"}],"album":{"images":[{"url":"https://i/1"}]}}}]}"""
        val r = SpotifyApi.parsePlaylistTracks(j)
        assertEquals(1, r.size); assertEquals("A, B", r[0].sub); assertEquals("https://i/1", r[0].image); assertEquals("track", r[0].kind)
    }

    /** Behaves like the radio in the 22 December probe: reports every step, wraps at the ends, names in message 1028. */
    private fun scanWith(stations: Map<Int, String>, upIsZero: Boolean = true): List<za.lc79.dash.media.TwStation> {
        lateinit var tw: za.lc79.dash.media.TwRadio
        var freq = 8750
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String): String? = null; override fun put(key: String, value: String) {} }
        val scope = kotlinx.coroutines.test.TestScope()
        tw = za.lc79.dash.media.TwRadio(scope, kv) { a, b, c ->
            if (a == 1026) { freq = c; tw.handle(1025, 2, freq, null) }
            if (a == 1025 && b == 1) {
                val dir = if ((c == 0) == upIsZero) 5 else -5
                tw.handle(1025, 0, 64, null)
                do { freq += dir; if (freq > 10800) freq = 8750; if (freq < 8750) freq = 10800; tw.handle(1025, 2, freq, null) } while (freq !in stations)
                tw.handle(1025, 0, 0, null)
                tw.handle(1028, 0, 0, null); for (n in stations.getValue(freq).split("/")) tw.handle(1028, 0, 20, n)
            }
        }
        tw.scan(); scope.testScheduler.advanceUntilIdle()
        assertFalse(tw.ui.value.scanning)
        return tw.ui.value.found
    }
    private val dial = mapOf(8780 to "", 9090 to "Kfm", 10390 to "HeartBT/XeartBT/HeartBT", 10530 to "SAfm", 10660 to "RSG")

    @Test fun scanGoesRoundTheWholeBand() {
        val r = scanWith(dial)
        assertEquals(dial.keys.toList(), r.map { it.freq }); assertEquals(listOf("", "Kfm", "HeartBT", "SAfm", "RSG"), r.map { it.name })
        assertEquals("also when the tuner sweeps downwards", dial.keys.toList(), scanWith(dial, upIsZero = false).map { it.freq })
        assertEquals(listOf(9090), scanWith(mapOf(9090 to "Kfm")).map { it.freq })
    }

    @Test fun nextGoesUpTheDial() {
        val sent = ArrayList<Triple<Int, Int, Int>>()
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String): String? = null; override fun put(key: String, value: String) {} }
        val tw = za.lc79.dash.media.TwRadio(kotlinx.coroutines.test.TestScope(), kv) { a, b, c -> sent += Triple(a, b, c) }
        tw.seek(true); tw.seek(false); tw.step(true); tw.step(false)
        assertEquals(listOf(Triple(1025, 1, 0), Triple(1025, 1, 1), Triple(1025, 2, 0), Triple(1025, 2, 1)), sent.filter { it.first == 1025 })
    }

    /** The radio's audio commands, in the order they were sent. */
    private fun claims(sent: List<Triple<Int, Int, Int>>) = sent.filter { it.first == 40465 }.map { it.third }

    @Test fun radioTakesTheAudioBackAfterAnotherPlayer() {
        val sent = ArrayList<Triple<Int, Int, Int>>()
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String): String? = null; override fun put(key: String, value: String) {} }
        val scope = kotlinx.coroutines.test.TestScope()
        val tw = za.lc79.dash.media.TwRadio(scope, kv) { a, b, c -> sent += Triple(a, b, c) }
        tw.handle(1025, 2, 9470, null)
        tw.resume(); tw.handle(769, 1, 0, null); scope.testScheduler.advanceUntilIdle()
        assertEquals(listOf(1), claims(sent)); assertTrue(tw.ui.value.audioOn)

        tw.handle(769, 3, 0, null)                              // the radio reports that another player has the audio
        assertFalse("shows as not playing", tw.ui.value.audioOn)
        sent.clear(); tw.tune(9470)
        assertEquals("a station tap claims it again", listOf(1), claims(sent))

        sent.clear(); tw.resume()                               // claimed even when it still looks like ours
        assertEquals(listOf(1), claims(sent)); assertTrue(Triple(1026, 255, 9470) in sent)
        tw.handle(769, 3, 0, null); scope.testScheduler.advanceTimeBy(900)
        assertEquals("claimed again when the old player held on to it", listOf(1, 1), claims(sent))
    }

    @Test fun radioStaysQuietOnceAnotherSourceIsChosen() {
        val sent = ArrayList<Triple<Int, Int, Int>>()
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String): String? = null; override fun put(key: String, value: String) {} }
        val scope = kotlinx.coroutines.test.TestScope()
        val tw = za.lc79.dash.media.TwRadio(scope, kv) { a, b, c -> sent += Triple(a, b, c) }
        tw.resume(); tw.yielded(); tw.handle(769, 3, 0, null); scope.testScheduler.advanceUntilIdle()
        assertEquals(listOf(1), claims(sent)); assertFalse(tw.ui.value.audioOn)
        tw.resume(); tw.off(); scope.testScheduler.advanceUntilIdle()
        assertEquals("released as the factory app does", listOf(1, 1, 129), claims(sent)); assertFalse(tw.ui.value.audioOn)
    }
}
