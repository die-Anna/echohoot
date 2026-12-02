package at.fledermaus.detektor

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Einfache Radix-2-FFT, in place. */
class Fft(val n: Int) {
    private val bits = Integer.numberOfTrailingZeros(n)
    private val umkehr = IntArray(n)
    private val cosT = FloatArray(n / 2)
    private val sinT = FloatArray(n / 2)

    init {
        require(n >= 2 && n and (n - 1) == 0) { "n muss eine Zweierpotenz sein" }
        for (i in 0 until n) umkehr[i] = Integer.reverse(i) ushr (32 - bits)
        for (i in 0 until n / 2) {
            cosT[i] = cos(2 * PI * i / n).toFloat()
            sinT[i] = -sin(2 * PI * i / n).toFloat()
        }
    }

    fun transformieren(re: FloatArray, im: FloatArray) {
        for (i in 0 until n) {
            val j = umkehr[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var groesse = 2
        while (groesse <= n) {
            val halb = groesse / 2
            val schritt = n / groesse
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + halb) {
                    val wr = cosT[k]; val wi = sinT[k]
                    val l = j + halb
                    val tr = re[l] * wr - im[l] * wi
                    val ti = re[l] * wi + im[l] * wr
                    re[l] = re[j] - tr; im[l] = im[j] - ti
                    re[j] += tr; im[j] += ti
                    k += schritt
                }
                start += groesse
            }
            groesse *= 2
        }
    }
}
