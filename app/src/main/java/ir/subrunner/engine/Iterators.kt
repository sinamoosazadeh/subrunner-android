package ir.subrunner.engine

import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.Int32Iterator
import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.StringIterator

/** gomobile iterator adapters used by the platform interface implementations. */
class StringArray(private val items: List<String>) : StringIterator {
    private var index = 0

    override fun len(): Int = items.size

    override fun hasNext(): Boolean = index < items.size

    override fun next(): String = items[index++]

    companion object {
        fun of(values: Iterable<String>): StringArray = StringArray(values.toList())
        val EMPTY: StringArray = StringArray(emptyList())
    }
}

class Int32Array(private val items: List<Int>) : Int32Iterator {
    private var index = 0

    override fun len(): Int = items.size

    override fun hasNext(): Boolean = index < items.size

    override fun next(): Int = items[index++]
}

class NetworkInterfaceArray(private val items: List<NetworkInterface>) : NetworkInterfaceIterator {
    private var index = 0

    override fun hasNext(): Boolean = index < items.size

    override fun next(): NetworkInterface = items[index++]

    companion object {
        val EMPTY: NetworkInterfaceArray = NetworkInterfaceArray(emptyList())
    }
}

/** Simple connection owner with package attribution. */
fun connectionOwner(uid: Int, packageName: String?, packages: List<String>): ConnectionOwner =
    ConnectionOwner().also { owner ->
        owner.userId = uid
        owner.userName = packageName ?: ""
        owner.setAndroidPackageNames(StringArray(packages))
    }
