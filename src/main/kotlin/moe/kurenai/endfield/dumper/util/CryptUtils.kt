package moe.kurenai.endfield.dumper.util

import javax.crypto.Cipher
import javax.crypto.spec.ChaCha20ParameterSpec
import javax.crypto.spec.SecretKeySpec

object CryptUtils {

    fun decryptChaCha20(data: ByteArray, nonce: ByteArray, chachaKey: ByteArray = EndfieldKeys.chachaKey, counter: Int = 1): ByteArray {
        val cipher = Cipher.getInstance("ChaCha20")
        val key = SecretKeySpec(chachaKey, "ChaCha20")
        cipher.init(Cipher.DECRYPT_MODE, key, ChaCha20ParameterSpec(nonce, 1))
        return cipher.doFinal(data)
    }

}