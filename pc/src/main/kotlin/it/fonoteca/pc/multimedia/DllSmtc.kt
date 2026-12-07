package it.fonoteca.pc.multimedia

import it.fonoteca.pc.cartellaCache
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * SMTCAdapter.dll di Brotify: costruita dal sorgente in pc/nativo/smtc (JMTC 0.0.3, MIT) dal workflow dll-smtc.yml e
 * messa nelle risorse del modulo pc con la sua impronta SHA-256 accanto. Prima di caricarla si estrae in
 * %LOCALAPPDATA%\Brotify\nativo\<impronta> e si controlla l'impronta del file su disco: una DLL cambiata da qualcun
 * altro non entra nel processo (in quel caso Brotify va avanti senza controlli multimediali).
 */
internal object DllSmtc {
    const val RISORSA = "win32-x86-64/SMTCAdapter.dll"
    const val NOME = "SMTCAdapter.dll"

    /**
     * Il file della DLL pronto da caricare, in [cartella]/<impronta>/SMTCAdapter.dll. [risorsa] legge le risorse del
     * jar (le prove passano le loro). Un errore se manca la DLL, se l'impronta scritta non è valida o non è quella dei
     * byte, o se il file su disco dopo l'estrazione è diverso.
     */
    fun estrai(
        cartella: File = File(cartellaCache(), "nativo"),
        risorsa: (String) -> ByteArray? = { nome -> DllSmtc::class.java.classLoader.getResourceAsStream(nome)?.use { it.readBytes() } },
    ): File {
        val attesa = risorsa("$RISORSA.sha256")?.toString(Charsets.US_ASCII)?.trim()?.lowercase()
            ?.takeIf { IMPRONTA.matches(it) } ?: error("impronta di $NOME mancante o non valida nelle risorse")
        val byte = risorsa(RISORSA) ?: error("$NOME mancante nelle risorse")
        check(impronta(byte) == attesa) { "$NOME nelle risorse con un'impronta diversa da quella scritta accanto" }
        val file = File(File(cartella, attesa), NOME)
        fun buona() = file.isFile && impronta(file.readBytes()) == attesa
        if (buona()) return file
        file.parentFile.mkdirs()
        // Un file temporaneo per processo: due Brotify che partono insieme (anteprima e prova) non si pestano. Se
        // l'altro ha già messo la DLL (e magari l'ha caricata, quindi non si sostituisce), si usa la sua.
        val parziale = File.createTempFile(NOME, ".parziale", file.parentFile)
        try {
            parziale.writeBytes(byte)
            runCatching { Files.move(parziale.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
                .onFailure { if (!buona()) throw it }
        } finally {
            parziale.delete()
        }
        check(buona()) { "$NOME estratta in ${file.parent} con un'impronta diversa" }
        return file
    }

    fun impronta(byte: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(byte).joinToString("") { "%02x".format(it) }

    private val IMPRONTA = Regex("^[0-9a-f]{64}$")
}
