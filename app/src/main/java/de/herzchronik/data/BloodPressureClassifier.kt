package de.herzchronik.data

import android.content.Context
import androidx.annotation.StringRes
import de.herzchronik.R
import java.time.LocalDate

/**
 * Blutdruck-Kategorien nach ESC/ESH-Leitlinie (WHO / Deutsche Hochdruckliga).
 */
enum class BpCategory(
    val label: String,
    val shortLabel: String,
    @StringRes val labelRes: Int,
    @StringRes val shortLabelRes: Int,
    val colorHex: Long,
    val scaleIndex: Int,
) {
    LOW("Niedrig", "Niedrig", R.string.bp_cat_low, R.string.bp_cat_low_short, 0xFF1976D2, 0),
    OPTIMAL("Optimal", "Optimal", R.string.bp_cat_optimal, R.string.bp_cat_optimal_short, 0xFF2E7D32, 1),
    NORMAL("Normal (Gut)", "Normal", R.string.bp_cat_normal, R.string.bp_cat_normal_short, 0xFF558B2F, 2),
    HIGH_NORMAL("Hochnormal", "Hochnormal", R.string.bp_cat_high_normal, R.string.bp_cat_high_normal_short, 0xFFF9A825, 3),
    GRADE_1("Erhöht (Grad 1)", "Grad 1", R.string.bp_cat_grade_1, R.string.bp_cat_grade_1_short, 0xFFEF6C00, 4),
    GRADE_2("Hoch (Grad 2)", "Grad 2", R.string.bp_cat_grade_2, R.string.bp_cat_grade_2_short, 0xFFD32F2F, 5),
    GRADE_3("Sehr hoch (Grad 3)", "Grad 3", R.string.bp_cat_grade_3, R.string.bp_cat_grade_3_short, 0xFF8E0000, 6),
}

data class BpAssessment(
    val category: BpCategory,
    val inAgeTarget: Boolean,
    val detail: String,
    val targetSummary: String,
)

/**
 * Ordnet Blutdruckwerte nach ESC/ESH ein und berücksichtigt das Alter (aus dem Geburtsdatum)
 * für den individuellen Zielbereich. Bei unterschiedlichen Stufen von Systole und Diastole
 * zählt nach Leitlinie die höhere Kategorie.
 */
object BloodPressureClassifier {

    fun targetSummary(profile: UserProfile, today: LocalDate = LocalDate.now()): String {
        val age = profile.ageYears(today)
        return when {
            age == null -> "Richtwert (Erwachsene): Optimal < 120/80 · Normal < 130/85 mmHg"
            age < 18 -> "Hinweis ($age J.): Für unter 18-Jährige gelten alters- und größenabhängige Perzentile."
            age < 65 -> "Zielbereich ($age J.): Optimal < 120/80 · Normal < 130/85 mmHg"
            age < 80 -> "Alterszielbereich ($age J.): Systolisch 130–139 (oder < 130, falls gut verträglich) · Diastolisch < 80 mmHg"
            else -> "Alterszielbereich ($age J.): Systolisch 130–149 · Diastolisch < 80 mmHg"
        }
    }

    fun assess(
        systolic: Int,
        diastolic: Int,
        profile: UserProfile,
        today: LocalDate = LocalDate.now(),
    ): BpAssessment {
        val category = classifyEscEsh(systolic, diastolic)
        val age = profile.ageYears(today)
        val target = targetSummary(profile, today)

        val inAgeTarget = when {
            age == null || age < 65 -> systolic in 90..129 && diastolic in 60..84
            age < 80 -> systolic in 100..139 && diastolic in 60..84
            else -> systolic in 110..149 && diastolic in 60..84
        }

        val detail = buildString {
            when {
                age != null && age < 18 -> {
                    append("ESC/ESH-Erwachsenenskala (${category.label}) – für Kinder/Jugendliche ($age J.) bitte ärztliche Perzentile verwenden.")
                }
                category == BpCategory.LOW -> {
                    append("Werte unter 90/60 mmHg gelten als niedriger Blutdruck.")
                    if (profile.gender == Gender.FEMALE && (age == null || age < 60)) {
                        append(" Bei jüngeren Frauen kommen niedrigere Ruhewerte häufiger vor und sind ohne Beschwerden oft unbedenklich.")
                    }
                }
                category == BpCategory.OPTIMAL -> {
                    append("Optimaler Blutdruckbereich (< 120/80 mmHg).")
                }
                category == BpCategory.NORMAL -> {
                    append("Normaler, guter Blutdruckbereich (120–129 / 80–84 mmHg).")
                }
                category == BpCategory.HIGH_NORMAL -> {
                    if (age != null && age >= 65 && inAgeTarget) {
                        append("Hochnormal nach allgemeiner Skala, liegt für $age Jahre aber im typischen Alterszielbereich.")
                    } else {
                        append("Hochnormaler Bereich (130–139 / 85–89 mmHg) – regelmäßig beobachten.")
                    }
                }
                category == BpCategory.GRADE_1 -> {
                    if (age != null && age >= 80 && inAgeTarget) {
                        append("Leicht erhöht nach allgemeiner Skala, liegt ab 80 Jahren oft noch im tolerierten Alterszielbereich.")
                    } else {
                        append("Leicht erhöhter Blutdruck / Hypertonie Grad 1 (140–159 / 90–99 mmHg).")
                    }
                }
                category == BpCategory.GRADE_2 -> {
                    append("Mittelgradig erhöhter Blutdruck / Hypertonie Grad 2 (160–179 / 100–109 mmHg) – ärztlich abklären.")
                }
                category == BpCategory.GRADE_3 -> {
                    append("Stark erhöhter Blutdruck / Hypertonie Grad 3 (≥ 180/110 mmHg) – zeitnah ärztlich abklären.")
                }
            }
        }

        return BpAssessment(
            category = category,
            inAgeTarget = inAgeTarget,
            detail = detail,
            targetSummary = target,
        )
    }

    fun localizedTargetSummary(context: Context, profile: UserProfile, today: LocalDate = LocalDate.now()): String {
        val ctx = AppLocale.wrap(context)
        val age = profile.ageYears(today)
        return when {
            age == null -> ctx.getString(R.string.bp_target_default)
            age < 18 -> ctx.getString(R.string.bp_target_minor, age)
            age < 65 -> ctx.getString(R.string.bp_target_adult, age)
            age < 80 -> ctx.getString(R.string.bp_target_senior65, age)
            else -> ctx.getString(R.string.bp_target_senior80, age)
        }
    }

    fun localizedDetail(
        context: Context,
        assessment: BpAssessment,
        profile: UserProfile,
        today: LocalDate = LocalDate.now(),
    ): String {
        val ctx = AppLocale.wrap(context)
        val age = profile.ageYears(today)
        val cat = assessment.category
        return when {
            age != null && age < 18 -> ctx.getString(R.string.bp_detail_minor, ctx.getString(cat.labelRes), age)
            cat == BpCategory.LOW -> buildString {
                append(ctx.getString(R.string.bp_detail_low))
                if (profile.gender == Gender.FEMALE && (age == null || age < 60)) {
                    append(ctx.getString(R.string.bp_detail_low_female_note))
                }
            }
            cat == BpCategory.OPTIMAL -> ctx.getString(R.string.bp_detail_optimal)
            cat == BpCategory.NORMAL -> ctx.getString(R.string.bp_detail_normal)
            cat == BpCategory.HIGH_NORMAL ->
                if (age != null && age >= 65 && assessment.inAgeTarget) {
                    ctx.getString(R.string.bp_detail_high_normal_senior, age)
                } else {
                    ctx.getString(R.string.bp_detail_high_normal)
                }
            cat == BpCategory.GRADE_1 ->
                if (age != null && age >= 80 && assessment.inAgeTarget) {
                    ctx.getString(R.string.bp_detail_grade_1_senior80)
                } else {
                    ctx.getString(R.string.bp_detail_grade_1)
                }
            cat == BpCategory.GRADE_2 -> ctx.getString(R.string.bp_detail_grade_2)
            cat == BpCategory.GRADE_3 -> ctx.getString(R.string.bp_detail_grade_3)
            else -> assessment.detail
        }
    }

    private fun classifyEscEsh(systolic: Int, diastolic: Int): BpCategory {
        // Hohe Werte haben immer Vorrang (z. B. 150/55 ist isolierte systolische Hypertonie, keine Hypotonie).
        if (systolic >= 180 || diastolic >= 110) return BpCategory.GRADE_3
        if (systolic >= 160 || diastolic >= 100) return BpCategory.GRADE_2
        if (systolic >= 140 || diastolic >= 90) return BpCategory.GRADE_1
        if (systolic >= 130 || diastolic >= 85) return BpCategory.HIGH_NORMAL
        if (systolic < 90 || diastolic < 60) return BpCategory.LOW
        if (systolic < 120 && diastolic < 80) return BpCategory.OPTIMAL
        return BpCategory.NORMAL
    }
}
