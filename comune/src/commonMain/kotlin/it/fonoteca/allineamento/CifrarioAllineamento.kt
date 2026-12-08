package it.fonoteca.allineamento

import org.bouncycastle.crypto.agreement.ECDHBasicAgreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import org.bouncycastle.crypto.generators.ECKeyPairGenerator
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECKeyGenerationParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.util.BigIntegers
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Gli attrezzi di crittografia dell'allineamento, decisi con la prova Z0b: da Bouncy Castle (solo l'API leggera,
 * nessun provider registrato) ECDH P-256 e HKDF, che Android 8 e Java 21 non hanno uguali; dalla piattaforma AES-GCM,
 * HMAC, SHA-256 e i numeri a caso, presenti uguali su tutti e due. Il commonMain vede le classi Java perché i due
 * bersagli del comune sono JVM: nessun expect.
 */
internal object CifrarioAllineamento {
    private val P256 = ECDomainParameters(CustomNamedCurves.getByName("P-256"))

    /** Una chiave ECDH usata per una sola connessione e poi buttata (segretezza anche se un giorno esce la chiave dell'abbinamento). */
    class ChiaveEcdh(internal val privata: ECPrivateKeyParameters, val pubblica: ByteArray)

    fun nuovaChiaveEcdh(random: SecureRandom): ChiaveEcdh {
        val coppia = ECKeyPairGenerator().apply { init(ECKeyGenerationParameters(P256, random)) }.generateKeyPair()
        return ChiaveEcdh(coppia.private as ECPrivateKeyParameters, (coppia.public as ECPublicKeyParameters).q.getEncoded(false))
    }

    /**
     * Il segreto comune di 32 byte. Il punto dell'altro deve essere un punto P-256 non compresso (65 byte) e stare
     * sulla curva: Bouncy Castle lo controlla nel costruttore della chiave pubblica.
     */
    fun segretoEcdh(mia: ChiaveEcdh, pubblicaAltro: ByteArray): ByteArray {
        if (pubblicaAltro.size != 65 || pubblicaAltro[0] != 4.toByte()) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
        return try {
            val punto = ECPublicKeyParameters(P256.curve.decodePoint(pubblicaAltro), P256)
            val accordo = ECDHBasicAgreement().apply { init(mia.privata) }
            BigIntegers.asUnsignedByteArray(accordo.fieldSize, accordo.calculateAgreement(punto))
        } catch (e: IllegalArgumentException) {
            throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
        } catch (e: IllegalStateException) {
            throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
        }
    }

    fun hkdf(segreto: ByteArray, sale: ByteArray, info: String, lunghezza: Int): ByteArray {
        val generatore = HKDFBytesGenerator(SHA256Digest()).apply { init(HKDFParameters(segreto, sale, info.encodeToByteArray())) }
        return ByteArray(lunghezza).also { generatore.generateBytes(it, 0, lunghezza) }
    }

    fun hmac(chiave: ByteArray, testo: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(chiave, "HmacSHA256"))
            doFinal(testo.encodeToByteArray())
        }

    /** Confronto a tempo costante: chi prova a indovinare una prova non impara niente dal tempo della risposta. */
    fun uguali(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    /** L'impronta dei messaggi in chiaro, ognuno preceduto dalla sua lunghezza: lega le chiavi a tutto quello che si è detto. */
    fun impronta(vararg messaggi: ByteArray): ByteArray {
        val sha = MessageDigest.getInstance("SHA-256")
        for (m in messaggi) {
            sha.update(byteArrayOf((m.size ushr 24).toByte(), (m.size ushr 16).toByte(), (m.size ushr 8).toByte(), m.size.toByte()))
            sha.update(m)
        }
        return sha.digest()
    }

    fun casuali(random: SecureRandom, quanti: Int) = ByteArray(quanti).also { random.nextBytes(it) }

    /** Nonce di 12 byte dal numero del messaggio: con una chiave per verso e per sessione non si ripete mai. */
    private fun nonce(numero: Long) = ByteArray(12).also { for (i in 0 until 8) it[11 - i] = (numero ushr (8 * i)).toByte() }

    /** AES-256-GCM della piattaforma, un init con nonce nuovo per ogni messaggio. */
    fun cifra(cifrario: Cipher, chiave: SecretKeySpec, numero: Long, dati: ByteArray): ByteArray {
        cifrario.init(Cipher.ENCRYPT_MODE, chiave, GCMParameterSpec(128, nonce(numero)))
        return cifrario.doFinal(dati)
    }

    /** Un byte cambiato, un messaggio ripetuto o fuori ordine (numero diverso) fanno fallire la verifica: [MotivoAllineamento.ALTERATO]. */
    fun decifra(cifrario: Cipher, chiave: SecretKeySpec, numero: Long, cifrato: ByteArray): ByteArray = try {
        cifrario.init(Cipher.DECRYPT_MODE, chiave, GCMParameterSpec(128, nonce(numero)))
        cifrario.doFinal(cifrato)
    } catch (e: AEADBadTagException) {
        throw ErroreAllineamento(MotivoAllineamento.ALTERATO, causa = e)
    } catch (e: GeneralSecurityException) {
        throw ErroreAllineamento(MotivoAllineamento.ALTERATO, causa = e)
    }

    fun nuovoAesGcm(): Cipher = Cipher.getInstance("AES/GCM/NoPadding")

    fun comprimi(dati: ByteArray): ByteArray {
        val compressore = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            compressore.setInput(dati)
            compressore.finish()
            val uscita = ByteArrayOutputStream(dati.size / 4 + 64)
            val pezzo = ByteArray(64 * 1024)
            while (!compressore.finished()) uscita.write(pezzo, 0, compressore.deflate(pezzo))
            return uscita.toByteArray()
        } finally {
            compressore.end()
        }
    }

    /** Decomprime senza mai superare [limite] byte: un messaggio piccolo che si gonfia a dismisura si ferma lì. */
    fun decomprimi(dati: ByteArray, limite: Int): ByteArray {
        val decompressore = Inflater(true)
        try {
            decompressore.setInput(dati)
            val uscita = ByteArrayOutputStream(minOf(limite, dati.size * 4 + 64))
            val pezzo = ByteArray(64 * 1024)
            while (!decompressore.finished()) {
                val n = decompressore.inflate(pezzo)
                if (uscita.size() + n > limite) throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
                uscita.write(pezzo, 0, n)
                // Con tutto l'ingresso già dato, zero byte senza la fine vuol dire flusso tronco o con dizionario.
                if (n == 0 && !decompressore.finished()) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
            }
            if (decompressore.remaining > 0) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
            return uscita.toByteArray()
        } catch (e: DataFormatException) {
            throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
        } finally {
            decompressore.end()
        }
    }
}
