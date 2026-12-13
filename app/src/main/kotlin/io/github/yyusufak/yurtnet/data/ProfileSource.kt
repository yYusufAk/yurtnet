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
