package io.github.yyusufak.yurtnet.data

import kotlinx.coroutines.flow.StateFlow

/** What the UI needs from the profile store; lets view models run on the JVM without Keystore. */
interface ProfileSource {
    val profiles: StateFlow<List<Profile>>
    val selectedId: StateFlow<String?>

    /** True when an existing profile file could not be read. */
    val loadFailed: StateFlow<Boolean>

    suspend fun select(id: String)
}

/** [ProfileSource] plus the edits the profiles screen makes. */
interface ProfileStore : ProfileSource {
    suspend fun add(alias: String, tc: String, password: String): Result<Profile>

    /** Removing the selected profile selects the first remaining one, or none. */
    suspend fun remove(id: String)
}
