package it.fonoteca.pc.lettore

import it.fonoteca.dati.chiave
import it.fonoteca.pc.suono.RisolutoreAudio
import it.fonoteca.pc.suono.Sorgente
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * I brani del comando SUONA del socket, solo nelle cartelle di prova: una chiave del telefono o un file del PC. Un file
 * diventa un brano con l'id "file:<percorso>", che solo il risolutore di [conFileLocali] sa aprire: così le verifiche
 * ascoltano un tono sull'uscita finta senza chiedere niente alla rete. I brani fatti da un file non sono brani della
 * libreria: non entrano né nella coda salvata né nella cronologia ([daFile]).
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

    /** [altro], che in più apre dal disco i brani di prova fatti da un file e quelli serviti da un file. */
    fun conFileLocali(altro: RisolutoreAudio): RisolutoreDiProva = RisolutoreDiProva(altro)

    /** Il brano è fatto da un file del PC (SUONA di un percorso), non è un brano della libreria. */
    fun daFile(b: Brano) = b.fonte == Fonte.YOUTUBE_MUSIC && b.id.startsWith(PREFISSO_FILE)
}

/**
 * Il risolutore delle cartelle di prova: i brani fatti da un file si aprono dal disco, e un brano della libreria si può
 * far servire da un file locale ([serviDaFile], SUONA <chiave> <file> del socket). Così coda salvata e cronologia si
 * provano con un brano vero della libreria di prova, senza rete. Tutto il resto passa ad [altro].
 */
class RisolutoreDiProva(private val altro: RisolutoreAudio) : RisolutoreAudio {
    private val serviti = ConcurrentHashMap<String, String>()

    /** Da ora il brano con [chiave] suona [file] invece di chiedere il suo indirizzo. */
    fun serviDaFile(chiave: String, file: File) { serviti[chiave] = file.absolutePath }

    override fun risolvi(brano: Brano): Sorgente {
        if (BraniDiProva.daFile(brano)) return Sorgente(brano.id.removePrefix(BraniDiProva.PREFISSO_FILE), null, null)
        serviti[brano.chiave()]?.let { return Sorgente(it, null, null) }
        return altro.risolvi(brano)
    }

    override fun dimentica(brano: Brano) {
        if (!BraniDiProva.daFile(brano) && !serviti.containsKey(brano.chiave())) altro.dimentica(brano)
    }
}
