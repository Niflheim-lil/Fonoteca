package it.fonoteca.pc.lettore

import it.fonoteca.pc.suono.RisolutoreAudio
import it.fonoteca.pc.suono.Sorgente
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import java.io.File

/**
 * I brani del comando SUONA del socket, solo nelle cartelle di prova: una chiave del telefono o un file del PC. Un file
 * diventa un brano con l'id "file:<percorso>", che solo il risolutore di [conFileLocali] sa aprire: così le verifiche
 * ascoltano un tono sull'uscita finta senza chiedere niente alla rete.
 */
object BraniDiProva {
    const val PREFISSO_FILE = "file:"
    private val CHIAVE = Regex("^(yt|sc):(.+)$")

    /**
     * [cosa] come brano: una chiave si cerca con [trova] (nel database), altrimenti un brano con il solo id; un percorso
     * vale se il file esiste. Null se non è né l'una né l'altro.
     */
    suspend fun brano(cosa: String, trova: suspend (String) -> Brano?): Brano? {
        CHIAVE.matchEntire(cosa)?.let { m ->
            val (prefisso, id) = m.destructured
            return trova(cosa) ?: Brano(if (prefisso == "sc") Fonte.SOUNDCLOUD else Fonte.YOUTUBE_MUSIC, id, id, emptyList(), null, null, null)
        }
        val file = File(cosa).takeIf { it.isFile } ?: return null
        return Brano(Fonte.YOUTUBE_MUSIC, PREFISSO_FILE + file.absolutePath, file.nameWithoutExtension, listOf("File locale"), null, null, null)
    }

    /** [altro], che in più apre dal disco i brani di prova fatti da un file. */
    fun conFileLocali(altro: RisolutoreAudio): RisolutoreAudio = object : RisolutoreAudio {
        override fun risolvi(brano: Brano): Sorgente =
            if (eFile(brano)) Sorgente(brano.id.removePrefix(PREFISSO_FILE), null, null) else altro.risolvi(brano)

        override fun dimentica(brano: Brano) { if (!eFile(brano)) altro.dimentica(brano) }
    }

    private fun eFile(b: Brano) = b.fonte == Fonte.YOUTUBE_MUSIC && b.id.startsWith(PREFISSO_FILE)
}
