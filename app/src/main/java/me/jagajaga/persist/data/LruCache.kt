package me.jagajaga.persist.data

/**
 * Least recently used first out, once the entries' sizes add up past
 * [maxSize]: what android.util.LruCache does, on every platform.
 */
class LruCache<K : Any, V : Any>(private val maxSize: Int, private val sizeOf: (K, V) -> Int = { _, _ -> 1 }) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var size = 0

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun put(key: K, value: V): V? {
        val previous = map.put(key, value)
        size += sizeOf(key, value)
        if (previous != null) size -= sizeOf(key, previous)
        trim()
        return previous
    }

    @Synchronized
    fun size(): Int = size

    private fun trim() {
        val it = map.entries.iterator()
        while (size > maxSize && it.hasNext()) {
            val e = it.next()
            size -= sizeOf(e.key, e.value)
            it.remove()
        }
    }
}
