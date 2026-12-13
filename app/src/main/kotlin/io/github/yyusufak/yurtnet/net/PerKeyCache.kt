package io.github.yyusufak.yurtnet.net

/**
 * One value per key, created on first use. [get] also evicts every entry whose key is not in `alive`
 * (e.g. networks that disappeared), so stale clients and their connection pools do not pile up.
 */
internal class PerKeyCache<K, V>(private val create: (K) -> V) {
    private val map = HashMap<K, V>()

    @Synchronized
    fun get(key: K, alive: Collection<K>): V {
        map.keys.retainAll(alive.toSet() + key)
        return map.getOrPut(key) { create(key) }
    }

    @Synchronized
    fun size(): Int = map.size
}
