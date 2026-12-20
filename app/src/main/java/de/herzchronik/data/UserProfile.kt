package de.herzchronik.data

import android.content.Context
import androidx.annotation.StringRes
import de.herzchronik.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.Period
import kotlin.math.roundToInt

/** Rundet ein Gewicht exakt auf Zehntel-Kilogramm (vermeidet Float-Ungenauigkeiten). */
fun roundWeightTenths(value: Float): Float = (value * 10f).roundToInt() / 10f

/** Ändert ein Gewicht in exakten 0,1-kg-Schritten ([deltaTenths] = +1 oder -1) im Bereich 20,0–350,0 kg. */
fun stepWeightTenths(current: Float?, deltaTenths: Int, fallback: Float? = null): Float {
    val base = current ?: fallback ?: 70.0f
    val tenths = (base * 10f).roundToInt() + deltaTenths
    return tenths.coerceIn(200, 3500) / 10f
}

enum class Gender(val key: String, val label: String, @StringRes val labelRes: Int) {
    UNSPECIFIED("unspecified", "Keine Angabe", R.string.gender_unspecified),
    FEMALE("female", "Weiblich", R.string.gender_female),
    MALE("male", "Männlich", R.string.gender_male),
    DIVERSE("diverse", "Divers", R.string.gender_diverse);

    companion object {
        fun fromKey(key: String?): Gender = entries.firstOrNull { it.key == key } ?: UNSPECIFIED
    }
}

/** Persönliche Profildaten zur Einordnung der Blutdruckwerte (gespeichert in SharedPreferences). */
data class UserProfile(
    val name: String = "",
    val birthDate: LocalDate? = null,
    val gender: Gender = Gender.UNSPECIFIED,
    val weightKg: Float? = null,
    val medication: String = "",
    val medicationTakenDefault: Boolean = false,
) {
    fun ageYears(today: LocalDate = LocalDate.now()): Int? {
        val bd = birthDate ?: return null
        if (bd.isAfter(today)) return null
        return Period.between(bd, today).years
    }
}

class UserProfileStore(context: Context) {

    private val prefs = context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)

    private val _profile = MutableStateFlow(read())
    val profile: StateFlow<UserProfile> = _profile.asStateFlow()

    fun setName(name: String) {
        prefs.edit().putString(KEY_NAME, name).apply()
        _profile.value = _profile.value.copy(name = name)
    }

    fun setBirthDate(date: LocalDate?) {
        prefs.edit().apply {
            if (date == null) remove(KEY_BIRTH_DATE) else putString(KEY_BIRTH_DATE, date.toString())
        }.apply()
        _profile.value = _profile.value.copy(birthDate = date)
    }

    fun setGender(gender: Gender) {
        prefs.edit().putString(KEY_GENDER, gender.key).apply()
        _profile.value = _profile.value.copy(gender = gender)
    }

    fun setWeightKg(weightKg: Float?) {
        val rounded = weightKg?.let(::roundWeightTenths)
        prefs.edit().apply {
            if (rounded == null) remove(KEY_WEIGHT_KG) else putFloat(KEY_WEIGHT_KG, rounded)
        }.apply()
        _profile.value = _profile.value.copy(weightKg = rounded)
    }

    fun setMedication(medication: String) {
        prefs.edit().putString(KEY_MEDICATION, medication).apply()
        _profile.value = _profile.value.copy(medication = medication)
    }

    fun setMedicationTakenDefault(taken: Boolean) {
        prefs.edit().putBoolean(KEY_MEDICATION_TAKEN_DEFAULT, taken).apply()
        _profile.value = _profile.value.copy(medicationTakenDefault = taken)
    }

    private fun read(): UserProfile {
        val name = prefs.getString(KEY_NAME, "").orEmpty()
        val bd = prefs.getString(KEY_BIRTH_DATE, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val gender = Gender.fromKey(prefs.getString(KEY_GENDER, null))
        val weight = if (prefs.contains(KEY_WEIGHT_KG)) prefs.getFloat(KEY_WEIGHT_KG, -1f).takeIf { it > 0f } else null
        val medication = prefs.getString(KEY_MEDICATION, "").orEmpty()
        val medTakenDefault = prefs.getBoolean(KEY_MEDICATION_TAKEN_DEFAULT, false)
        return UserProfile(
            name = name,
            birthDate = bd,
            gender = gender,
            weightKg = weight,
            medication = medication,
            medicationTakenDefault = medTakenDefault,
        )
    }

    private companion object {
        const val KEY_NAME = "profile_name"
        const val KEY_BIRTH_DATE = "profile_birth_date"
        const val KEY_GENDER = "profile_gender"
        const val KEY_WEIGHT_KG = "profile_weight_kg"
        const val KEY_MEDICATION = "profile_medication"
        const val KEY_MEDICATION_TAKEN_DEFAULT = "profile_medication_taken_default"
    }
}
