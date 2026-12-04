package android.icu.text

import com.ibm.icu.text.IDNA as HostIDNA

// Forward Android's SDK stubs to upstream ICU4J so JVM tests exercise the same UTS #46 operations.
class IDNA private constructor(private val delegate: HostIDNA) {
    class Info {
        internal val delegate = HostIDNA.Info()
        fun hasErrors(): Boolean = delegate.hasErrors()
    }

    fun nameToASCII(name: CharSequence, output: StringBuilder, info: Info): StringBuilder =
        delegate.nameToASCII(name, output, info.delegate)

    companion object {
        @JvmStatic
        fun getUTS46Instance(options: Int): IDNA = IDNA(HostIDNA.getUTS46Instance(options))
    }
}
