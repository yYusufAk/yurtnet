package io.github.yyusufak.yurtnet.data

import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Profiles live in one file: a JSON document, encrypted as a whole with [crypto].
 * A corrupt file or an unusable key (e.g. after reinstall) yields an empty store instead of a crash.
 * The (small) file is read once at construction; construct off the main thread if cold-start matters.
 */
class ProfileRepository(private val file: File, private val crypto: Crypto) : ProfileStore {
    private val mutex = Mutex()
    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    private val _selectedId = MutableStateFlow<String?>(null)
    private val _loadFailed = MutableStateFlow(false)
    private var asidePending = false

    override val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()
    override val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    /** True when an existing profile file could not be read (it is kept aside as `<name>.unreadable`). */
    override val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    init {
        val (list, sel) = readFile()
        asidePending = _loadFailed.value
        _profiles.value = list
        _selectedId.value = sel
    }

    override suspend fun add(alias: String, tc: String, password: String): Result<Profile> {
        if (tc.length != 11 || !tc.all { it in '0'..'9' }) {
            return Result.failure(ProfileException.InvalidTc())
        }
        if (password.isBlank()) return Result.failure(ProfileException.BlankPassword())
        return mutex.withLock {
            val profile = Profile(UUID.randomUUID().toString(), alias.trim(), tc, password)
            val list = _profiles.value + profile
            val sel = _selectedId.value ?: profile.id
            runCatching { write(list, sel) }
                .map { publish(list, sel); profile }
                .recoverCatching { throw ProfileException.SaveFailed() }
        }
    }

    override suspend fun remove(id: String): Boolean = mutex.withLock {
        val list = _profiles.value.filterNot { it.id == id }
        if (list.size == _profiles.value.size) return@withLock true
        // Removing the selected profile leaves nothing selected: the service must never go on logging in as another
        // account the user did not choose. The user picks one.
        val sel = if (_selectedId.value == id) null else _selectedId.value
        runCatching { write(list, sel) }.onSuccess { publish(list, sel) }.isSuccess
    }

    override suspend fun update(id: String, alias: String, password: String): Boolean {
        if (password.isBlank()) return false
        return mutex.withLock {
            val current = _profiles.value.firstOrNull { it.id == id } ?: return@withLock false
            val list = _profiles.value.map {
                if (it === current) current.copy(alias = alias.trim(), password = password) else it
            }
            runCatching { write(list, _selectedId.value) }.onSuccess { publish(list, _selectedId.value) }.isSuccess
        }
    }

    override suspend fun select(id: String): Boolean = mutex.withLock {
        if (_profiles.value.none { it.id == id }) return@withLock false
        if (_selectedId.value == id) return@withLock true
        runCatching { write(_profiles.value, id) }.onSuccess { publish(_profiles.value, id) }.isSuccess
    }

    private fun publish(list: List<Profile>, sel: String?) {
        _profiles.value = list
        _selectedId.value = sel
    }

    private suspend fun write(list: List<Profile>, sel: String?) = withContext(Dispatchers.IO) {
        val json = JSONObject()
            .put("v", 1)
            .put("selected", sel ?: JSONObject.NULL)
            .put(
                "profiles",
                JSONArray().also { arr ->
                    list.forEach {
                        arr.put(
                            JSONObject().put("id", it.id).put("alias", it.alias)
                                .put("tc", it.tc).put("password", it.password),
                        )
                    }
                },
            )
        val blob = crypto.encrypt(json.toString().toByteArray(Charsets.UTF_8))
        file.absoluteFile.parentFile?.mkdirs()
        if (asidePending) {
            // Never destroy a file we could not read (the failure may be transient): keep the first one aside.
            val aside = File(file.absolutePath + ".unreadable")
            if (file.exists() && !aside.exists()) check(file.renameTo(aside)) { "aside failed" }
            asidePending = false
        }
        val tmp = File(file.absolutePath + ".tmp")
        tmp.writeBytes(blob)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "rename failed" }
        }
    }

    private fun readFile(): Pair<List<Profile>, String?> = try {
        if (!file.exists()) {
            emptyList<Profile>() to null
        } else {
            val json = JSONObject(String(crypto.decrypt(file.readBytes()), Charsets.UTF_8))
            val arr = json.getJSONArray("profiles")
            val list = (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Profile(o.getString("id"), o.getString("alias"), o.getString("tc"), o.getString("password"))
            }
            // An explicit null means "nothing selected" (the selected profile was removed); an unusable id falls back to the first.
            val sel = json.optString("selected", "").takeIf { s -> list.any { it.id == s } }
            list to (if (json.isNull("selected")) null else sel ?: list.firstOrNull()?.id)
        }
    } catch (e: Exception) {
        _loadFailed.value = true
        emptyList<Profile>() to null
    }
}
