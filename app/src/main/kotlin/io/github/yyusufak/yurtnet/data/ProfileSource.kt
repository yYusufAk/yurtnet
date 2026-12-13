package io.github.yyusufak.yurtnet.data

import kotlinx.coroutines.flow.StateFlow

/** What the UI needs from the profile store; lets view models run on the JVM without Keystore. */
interface ProfileSource {
    val profiles: StateFlow<List<Profile>>
    val selectedId: StateFlow<String?>

    /** True when an existing profile file could not be read. */
    val loadFailed: StateFlow<Boolean>

    /** True when [id] is (now) the selected profile; false when it is unknown or the change could not be saved. */
    suspend fun select(id: String): Boolean
}

/** Why [ProfileStore.add] failed; the UI maps each case to its own text. */
sealed class ProfileException(message: String) : Exception(message) {
    class InvalidTc : ProfileException("TC number must have 11 digits")
    class BlankPassword : ProfileException("Password is blank")
    class SaveFailed : ProfileException("Profile could not be saved")
}

/** [ProfileSource] plus the edits the profiles screen makes. */
interface ProfileStore : ProfileSource {
    suspend fun add(alias: String, tc: String, password: String): Result<Profile>

    /**
     * Removing the selected profile leaves nothing selected (the user chooses, so nothing logs in as an account they did not pick).
     * True when the profile is gone (also if it never existed); false when the change could not be saved.
     */
    suspend fun remove(id: String): Boolean

    /**
     * Changes the alias and password of an existing profile; the TC never changes (delete and re-add instead).
     * The password must not be blank (same rule as [add]). True when the change is saved; false for an unknown
     * id, a blank password or a failed save, in which case nothing changed.
     */
    suspend fun update(id: String, alias: String, password: String): Boolean
}
