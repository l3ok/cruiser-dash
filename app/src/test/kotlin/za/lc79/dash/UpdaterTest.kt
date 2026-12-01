package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import za.lc79.dash.update.ReleaseParser

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    private val json = """{"tag_name":"v27","name":"v27","body":"Fixes the top strip\r\n\r\n- icon","assets":[
        {"name":"notes.txt","url":"https://api.github.com/repos/o/r/releases/assets/1","browser_download_url":"https://github.com/o/r/releases/download/v27/notes.txt","size":10},
        {"name":"cruiser-dash-v27.apk","url":"https://api.github.com/repos/o/r/releases/assets/2","browser_download_url":"https://github.com/o/r/releases/download/v27/cruiser-dash-v27.apk","size":1431372}]}"""

    @Test fun picksTheApkAndReadsTheNumberFromTheTag() {
        val r = ReleaseParser.parse(json)!!
        assertEquals(27, r.number)
        assertEquals("cruiser-dash-v27.apk", r.assetName)
        assertTrue(r.assetApiUrl.endsWith("/assets/2"))
        assertEquals(1431372L, r.size)
        assertTrue(r.notes.startsWith("Fixes the top strip"))
    }

    @Test fun releasesWithoutAnApkOrANumberAreIgnored() {
        assertNull(ReleaseParser.parse("""{"tag_name":"v28","assets":[{"name":"a.zip"}]}"""))
        assertNull(ReleaseParser.parse("""{"tag_name":"latest","assets":[{"name":"a.apk"}]}"""))
        assertNotNull(ReleaseParser.parse("""{"tag_name":"1.30","assets":[{"name":"A.APK","url":"u"}]}"""))
    }

    @Test fun repoNamesAreValidated() {
        assertTrue(ReleaseParser.isValidRepo("l3ok/cruiser-dash"))
        assertTrue(ReleaseParser.isValidRepo(" l3ok/cruiser-dash "))
        assertFalse(ReleaseParser.isValidRepo("cruiser-dash"))
        assertFalse(ReleaseParser.isValidRepo("https://github.com/l3ok/cruiser-dash"))
    }
}
