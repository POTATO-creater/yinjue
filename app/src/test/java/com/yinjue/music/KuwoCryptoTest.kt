package com.yinjue.music

import com.yinjue.music.data.remote.KuwoCrypto
import org.junit.Assert.assertEquals
import org.junit.Test

/** 酷我加密移植回归：向量取自 musicdl（Python）同一输入的计算结果 */
class KuwoCryptoTest {

    private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    @Test
    fun encryptBytesMatchesVector() {
        val out = KuwoCrypto.encryptBytes("user=0&corp=kuwo".toByteArray(Charsets.UTF_8))
        assertEquals("dc7c509d65d335d43a45b89c6312cec86a63488853e41dd1", hex(out))
    }

    @Test
    fun encryptQueryMatchesVector() {
        val q = "user=0&corp=kuwo&source=kwplayer_ar_5.1.0.0_B_jiakong_vh.apk&p2p=1" +
            "&type=convert_url2&sig=0&format=flac&rid=228908"
        assertEquals(
            "3HxQnWXTNdQ6RbicYxLOyHAu64fVpKoBz43BshH4RFaGBPBi+8dZdGuvz4Hu9TAfA75CH9prKR/wLP/IiYIvJoWxgCvU/gETNIqiGvqcuuscRcbgESVmpm7oNjCqzuWEy03cbXspfYn4JKO0PWhgLFwgljrDKMsk",
            KuwoCrypto.encryptQuery(q)
        )
    }
}
