package it.fonoteca.player

import org.junit.Assert.*
import org.junit.Test

/** La chiave della cache dei flussi (P4c): stabile fra due risoluzioni dello stesso file, diversa fra file diversi. */
class ChiaveCacheTest {
    private fun url(itag: String, clen: String, firma: String) =
        "https://rr3---sn-x.googlevideo.com/videoplayback?expire=1796150000&ei=$firma&itag=$itag&source=youtube&clen=$clen&c=VISIONOS&sig=$firma"

    @Test fun stessoFileStessaChiave() {
        val a = Risolutore.chiaveCache("yt:abc", url("251", "3456789", "AAA"), progressivo = true)
        val b = Risolutore.chiaveCache("yt:abc", url("251", "3456789", "BBB"), progressivo = true)
        assertEquals("yt:abc:251:3456789", a)
        assertEquals(a, b)
    }

    @Test fun formatoOLunghezzaDiversiChiaveDiversa() {
        val a = Risolutore.chiaveCache("yt:abc", url("251", "3456789", "AAA"), progressivo = true)
        assertNotEquals(a, Risolutore.chiaveCache("yt:abc", url("140", "3456789", "AAA"), progressivo = true))
        assertNotEquals(a, Risolutore.chiaveCache("yt:abc", url("251", "3456790", "AAA"), progressivo = true))
    }

    @Test fun senzaChiaveStabileSiUsaLUrl() {
        // SoundCloud (HLS a pezzi), flussi non progressivi, URL senza formato o lunghezza: la chiave resta l'URL.
        assertNull(Risolutore.chiaveCache("sc:https%3A%2F%2Fsoundcloud.com%2Fa%2Fb", "https://cf-hls-media.sndcdn.com/playlist/x.128.mp3/playlist.m3u8?Policy=p", progressivo = false))
        assertNull(Risolutore.chiaveCache("yt:abc", url("251", "3456789", "AAA"), progressivo = false))
        assertNull(Risolutore.chiaveCache("yt:abc", "https://rr3---sn-x.googlevideo.com/videoplayback?itag=251&sig=x", progressivo = true))
        // "aitag" o "xclen" non sono itag e clen.
        assertNull(Risolutore.chiaveCache("yt:abc", "https://x/videoplayback?aitag=251&xclen=10", progressivo = true))
    }
}
