package app.xolo.brain

import android.content.Context

/**
 * The pet's name and the owner's name, chosen in the setup screen (Phase 6).
 * Read everywhere as PetProfile.PET_NAME / PetProfile.OWNER_NAME.
 */
object PetProfile {
    private const val PREFS = "xolo_profile"
    const val DEFAULT_PET = "Xolo"
    const val DEFAULT_OWNER = "friend"

    @Volatile var PET_NAME: String = DEFAULT_PET
        private set
    @Volatile var OWNER_NAME: String = DEFAULT_OWNER
        private set

    fun load(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        PET_NAME = p.getString("pet_name", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_PET
        OWNER_NAME = p.getString("owner_name", null)?.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() } ?: DEFAULT_OWNER
    }

    fun save(context: Context, pet: String, owner: String) {
        PET_NAME = clean(pet) ?: DEFAULT_PET
        OWNER_NAME = clean(owner) ?: DEFAULT_OWNER
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("pet_name", PET_NAME).putString("owner_name", OWNER_NAME).apply()
    }

    /** Names are short, one line, no brackets (they go into the AI's instructions). */
    private fun clean(name: String): String? =
        name.replace(Regex("[\\r\\n\\[\\]{}<>]"), " ").trim().take(30).takeIf { it.isNotBlank() }
            ?.replaceFirstChar { it.uppercase() } // "sanjay" → "Sanjay"
}
