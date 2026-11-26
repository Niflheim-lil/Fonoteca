package it.fonoteca.sorgenti

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compito 18: firma delle richieste e lettura delle risposte dell'account (senza un account vero). */
class AccountTest {
    private val cookie = "VISITOR_INFO1_LIVE=x; SID=s1; HSID=h; SSID=ss; APISID=a/b; SAPISID=abc123/XYZ; __Secure-3PAPISID=abc123/XYZ"

    @Test fun firmaSapisidHash() {
        // Riferimento calcolato a parte: sha1("1700000000 abc123/XYZ https://music.youtube.com").
        assertEquals("SAPISIDHASH 1700000000_289fd730e8d0d6300b332703c750af560713e6b1", AccountYtm.sapisidHash("abc123/XYZ", 1700000000))
    }

    @Test fun intestazioni() {
        val h = AccountYtm.intestazioni(cookie, 1700000000)
        assertEquals(cookie, h["Cookie"])
        assertTrue(h["Authorization"]!!.startsWith("SAPISIDHASH 1700000000_"))
        assertEquals("0", h["X-Goog-AuthUser"])
        assertEquals("https://music.youtube.com", h["X-Origin"])
        assertTrue(AccountYtm.intestazioni("SID=x", 1).isEmpty())
    }

    @Test fun cookieValidi() {
        assertEquals("abc123/XYZ", AccountYtm.valore(cookie, "SAPISID"))
        assertNull(AccountYtm.valore(cookie, "NONCE"))
        assertTrue(AccountYtm.valido(cookie))
        assertTrue(AccountYtm.valido("__Secure-3PAPISID=q"))
        assertFalse(AccountYtm.valido("SID=x; HSID=y"))
        assertFalse(AccountYtm.valido(null))
    }

    @Test fun accessoRiconosceTutteLePagineDiYouTube() {
        // Bug 0.6.0: dopo l'accesso Google riporta su www o m.youtube.com e l'app aspettava solo music.youtube.com.
        assertTrue(AccountYtm.paginaYouTube("https://music.youtube.com/"))
        assertTrue(AccountYtm.paginaYouTube("https://www.youtube.com/?app=desktop"))
        assertTrue(AccountYtm.paginaYouTube("https://m.youtube.com/"))
        assertTrue(AccountYtm.paginaYouTube("https://youtube.com/signin?action_handle_signin=true"))
        assertFalse(AccountYtm.paginaYouTube("https://accounts.google.com/ServiceLogin"))
        assertFalse(AccountYtm.paginaYouTube("https://youtube.com.esempio.it/"))
        assertFalse(AccountYtm.paginaYouTube("https://finto-youtube.com/"))
        assertFalse(AccountYtm.paginaYouTube("intent://music.youtube.com/#Intent;package=com.google.android.apps.youtube.music;end"))
        assertFalse(AccountYtm.paginaYouTube(null))
    }

    @Test fun accessoRestaNelBrowserInterno() {
        // Gli inviti ad aprire le app di YouTube (intent://, market://, vnd.youtube://) non devono rompere l'accesso.
        assertTrue(AccountYtm.navigazioneConsentita("https://accounts.google.com/ServiceLogin"))
        assertTrue(AccountYtm.navigazioneConsentita("https://m.youtube.com/"))
        assertFalse(AccountYtm.navigazioneConsentita("intent://music.youtube.com/#Intent;scheme=https;end"))
        assertFalse(AccountYtm.navigazioneConsentita("market://details?id=com.google.android.apps.youtube.music"))
        assertFalse(AccountYtm.navigazioneConsentita("vnd.youtube://watch"))
        assertFalse(AccountYtm.navigazioneConsentita("https://play.google.com/store/apps/details?id=com.google.android.apps.youtube.music"))
    }

    @Test fun indirizzoDiAccessoPortaAYouTubeMusic() {
        fun parametro(url: String, nome: String) = java.net.URI(url).rawQuery.split('&')
            .first { it.startsWith("$nome=") }.substringAfter('=').let { java.net.URLDecoder.decode(it, "UTF-8") }
        val u = AccountYtm.INDIRIZZO_ACCESSO
        assertTrue(u.startsWith("https://accounts.google.com/ServiceLogin?"))
        val continua = parametro(u, "continue")
        assertTrue(continua.startsWith("https://www.youtube.com/signin?action_handle_signin=true"))
        // "next" codificato anche dentro "continue" (forma usata dai client che funzionano), poi porta a YouTube Music.
        assertTrue(continua.contains("&next=https%3A%2F%2Fmusic.youtube.com%2F"))
        assertEquals("https://music.youtube.com/", parametro(continua, "next"))
    }

    @Test fun nomeDalMenuDellAccount() {
        // Forma della risposta di account/account_menu (ridotta).
        val r = Json.parseToJsonElement("""{"actions":[{"openPopupAction":{"popup":{"multiPageMenuRenderer":{"header":
            {"activeAccountHeaderRenderer":{"accountName":{"runs":[{"text":"Mario Rossi"}]},"email":{"runs":[{"text":"m@x"}]}}}}}}}]}""").jsonObject
        assertEquals("Mario Rossi", AccountYtm.nome(r))
        assertNull(AccountYtm.nome(Json.parseToJsonElement("""{"actions":[]}""").jsonObject))
    }

    @Test fun grigliaDellaLibreria() {
        // Stessa struttura della pagina FEmusic_liked_playlists: una griglia di elementi a due righe.
        val r = Json.parseToJsonElement("""{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
            {"gridRenderer":{"items":[
              {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Nuova playlist"}]}}},
              {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Brani che ti piacciono","navigationEndpoint":{"browseEndpoint":{"browseId":"VLLM"}}}]},
                "subtitle":{"runs":[{"text":"Playlist automatica"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"VLLM"}}}},
              {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Viaggio","navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLabc"}}}]},
                "subtitle":{"runs":[{"text":"Playlist"},{"text":" • "},{"text":"Claudio"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLabc"}}}}
            ]}}]}}}}]}}}""").jsonObject
        val l = AccountYtm.griglia(r).filterIsInstance<PlaylistTrovata>()
        assertEquals(listOf("Brani che ti piacciono", "Viaggio"), l.map { it.titolo })
        assertEquals("VLPLabc", l[1].id)
        assertEquals("Claudio", l[1].autore)
    }
}
