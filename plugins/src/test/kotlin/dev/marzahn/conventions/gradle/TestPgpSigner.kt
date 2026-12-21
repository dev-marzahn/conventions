package dev.marzahn.conventions.gradle

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPairGenerator
import java.util.Date
import org.bouncycastle.bcpg.ArmoredOutputStream
import org.bouncycastle.bcpg.BCPGOutputStream
import org.bouncycastle.bcpg.HashAlgorithmTags
import org.bouncycastle.bcpg.PublicKeyPacket
import org.bouncycastle.openpgp.PGPKeyRingGenerator
import org.bouncycastle.openpgp.PGPPrivateKey
import org.bouncycastle.openpgp.PGPPublicKey
import org.bouncycastle.openpgp.PGPSignature
import org.bouncycastle.openpgp.PGPSignatureGenerator
import org.bouncycastle.openpgp.operator.jcajce.JcaPGPContentSignerBuilder
import org.bouncycastle.openpgp.operator.jcajce.JcaPGPDigestCalculatorProviderBuilder
import org.bouncycastle.openpgp.operator.jcajce.JcaPGPKeyPair

internal class TestPgpSigner private constructor(
    private val publicKey: PGPPublicKey,
    private val privateKey: PGPPrivateKey,
    val fingerprint: String,
    val armoredPublicKey: String,
) {
    fun signFile(file: File) {
        val generator = PGPSignatureGenerator(
            JcaPGPContentSignerBuilder(publicKey.algorithm, HashAlgorithmTags.SHA256),
            publicKey,
        ).apply {
            init(PGPSignature.BINARY_DOCUMENT, privateKey)
            update(file.readBytes())
        }
        val armored = ByteArrayOutputStream().also { out ->
            ArmoredOutputStream(out).use { armor ->
                BCPGOutputStream(armor).use { bcpg ->
                    generator.generate().encode(bcpg)
                }
            }
        }
        file.resolveSibling("${file.name}.asc").writeBytes(armored.toByteArray())
    }

    companion object {
        private const val RSA_KEY_BITS = 2048
        private const val TEST_IDENTITY = "Conventions Test <test@conventions.invalid>"

        fun generate(): TestPgpSigner {
            val keyPair = KeyPairGenerator.getInstance("RSA").apply {
                initialize(RSA_KEY_BITS)
            }.generateKeyPair()
            val pgpKeyPair = JcaPGPKeyPair(PublicKeyPacket.VERSION_4, PGPPublicKey.RSA_GENERAL, keyPair, Date())
            val sha1Calculator = JcaPGPDigestCalculatorProviderBuilder().build().get(HashAlgorithmTags.SHA1)
            val ringGenerator = PGPKeyRingGenerator(
                PGPSignature.POSITIVE_CERTIFICATION,
                pgpKeyPair,
                TEST_IDENTITY,
                sha1Calculator,
                null,
                null,
                JcaPGPContentSignerBuilder(pgpKeyPair.publicKey.algorithm, HashAlgorithmTags.SHA256),
                null,
            )
            val publicRing = ringGenerator.generatePublicKeyRing()
            val armoredPublicKey = ByteArrayOutputStream().also { out ->
                ArmoredOutputStream(out).use { publicRing.encode(it) }
            }.toString(Charsets.US_ASCII)
            val publicKey = publicRing.publicKey
            val fingerprint = publicKey.fingerprint.joinToString("") { "%02X".format(it) }
            val privateKey = ringGenerator.generateSecretKeyRing().secretKey.extractPrivateKey(null)
            return TestPgpSigner(publicKey, privateKey, fingerprint, armoredPublicKey)
        }
    }
}
