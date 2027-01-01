package app.mediaauto

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogTest {
    private val json = """
        {"key":"Top","name":"Top folder","media":null,"subcategories":[
          {"key":"Sub","name":"Sub folder","images":{"pnr":{"lg":"https://b.jw-cdn.org/p.png"}},"media":[
            {"naturalKey":"one","type":"video","title":"Blue kite","duration":1.5,
             "images":{"wss":{"sm":"https://b.jw-cdn.org/w.jpg"},"lsr":{"xl":"https://b.jw-cdn.org/l.jpg"}},
             "files":[
               {"progressiveDownloadURL":"https://b.jw-cdn.org/720.mp4","mimetype":"video/mp4","label":"720p"},
               {"progressiveDownloadURL":"https://b.jw-cdn.org/240.mp4","mimetype":"video/mp4","label":"240p"},
               {"progressiveDownloadURL":"https://b.jw-cdn.org/1080.mp4","mimetype":"video/mp4","label":"1080p"},
               {"progressiveDownloadURL":"https://b.jw-cdn.org/144s.mp4","mimetype":"video/mp4","label":"144p","subtitled":true}
             ]},
            {"naturalKey":"two","type":"audio","title":"Green hill","files":[]},
            {"naturalKey":"three","type":"audio","title":"Red boat"}
          ]}
        ]}
    """

    @Test
    fun parsesAndSkipsItemsWithoutFiles() {
        val top = parseCategory(JSONObject(json))
        assertEquals(emptyList<Media>(), top.media)
        val sub = top.subcategories.single()
        assertEquals("https://b.jw-cdn.org/p.png", sub.art)
        val media = sub.media.single()
        assertEquals("Sub", media.category)
        assertEquals(1500L, media.durationMs)
        assertEquals(true, media.video)
        assertEquals("https://b.jw-cdn.org/l.jpg", media.art)
    }

    @Test
    fun picksQuality() {
        val files = parseCategory(JSONObject(json)).subcategories[0].media[0].files
        assertEquals(240, pickFile(files, car = true).height)
        assertEquals(720, pickFile(files, car = false).height)
        val audio = listOf(MediaFile("https://b.jw-cdn.org/a.mp3", "audio/mpeg", 0, false))
        assertEquals(audio[0], pickFile(audio, car = false))
    }

    @Test
    fun artworkHostCheck() {
        assertNotNull(allowedImageUrl("https://jw-cdn.org/a.jpg"))
        assertNotNull(allowedImageUrl("https://cms-imgp.jw-cdn.org/a.jpg"))
        listOf(
            "https://evil.com/?jw-cdn.org",
            "https://jw-cdn.org.evil.com/x",
            "https://eviljw-cdn.org/x",
            "https://jw-cdn.org@evil.com/x",
            "https://evil.com\\@b.jw-cdn.org/x",
            "http://b.jw-cdn.org/a.jpg",
            "file:///etc/hosts",
        ).forEach { assertNull(it, allowedImageUrl(it)) }
    }
}
