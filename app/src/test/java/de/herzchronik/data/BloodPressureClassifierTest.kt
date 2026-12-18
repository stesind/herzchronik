package de.herzchronik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BloodPressureClassifierTest {

    private val today = LocalDate.of(2026, 12, 18)
    private val adult40 = UserProfile(birthDate = LocalDate.of(1986, 6, 1), gender = Gender.MALE, weightKg = 80f)
    private val senior70 = UserProfile(birthDate = LocalDate.of(1956, 6, 1), gender = Gender.FEMALE, weightKg = 68f)
    private val senior82 = UserProfile(birthDate = LocalDate.of(1944, 6, 1), gender = Gender.MALE, weightKg = 74f)
    private val teen15 = UserProfile(birthDate = LocalDate.of(2011, 6, 1), gender = Gender.DIVERSE, weightKg = 55f)

    @Test
    fun standardEscEshCategories() {
        assertEquals(BpCategory.LOW, BloodPressureClassifier.assess(85, 58, adult40, today).category)
        assertEquals(BpCategory.OPTIMAL, BloodPressureClassifier.assess(118, 76, adult40, today).category)
        assertEquals(BpCategory.NORMAL, BloodPressureClassifier.assess(125, 82, adult40, today).category)
        assertEquals(BpCategory.HIGH_NORMAL, BloodPressureClassifier.assess(135, 86, adult40, today).category)
        assertEquals(BpCategory.GRADE_1, BloodPressureClassifier.assess(145, 92, adult40, today).category)
        assertEquals(BpCategory.GRADE_2, BloodPressureClassifier.assess(165, 102, adult40, today).category)
        assertEquals(BpCategory.GRADE_3, BloodPressureClassifier.assess(185, 112, adult40, today).category)
    }

    @Test
    fun higherValueWinsOnMixedCategories() {
        // Isolierte systolische Hypertonie (150/55) darf nicht als Hypotonie eingestuft werden.
        assertEquals(BpCategory.GRADE_1, BloodPressureClassifier.assess(150, 55, adult40, today).category)
        assertEquals(BpCategory.GRADE_2, BloodPressureClassifier.assess(120, 105, adult40, today).category)
        assertEquals(BpCategory.NORMAL, BloodPressureClassifier.assess(115, 82, adult40, today).category)
    }

    @Test
    fun ageAdjustedTargetsForSeniors() {
        val adultAssessment = BloodPressureClassifier.assess(135, 78, adult40, today)
        assertEquals(BpCategory.HIGH_NORMAL, adultAssessment.category)
        assertFalse(adultAssessment.inAgeTarget)

        val senior70Assessment = BloodPressureClassifier.assess(135, 78, senior70, today)
        assertEquals(BpCategory.HIGH_NORMAL, senior70Assessment.category)
        assertTrue(senior70Assessment.inAgeTarget)

        val senior82Assessment = BloodPressureClassifier.assess(144, 78, senior82, today)
        assertEquals(BpCategory.GRADE_1, senior82Assessment.category)
        assertTrue(senior82Assessment.inAgeTarget)
    }

    @Test
    fun minorShowsPercentileNotice() {
        val result = BloodPressureClassifier.assess(115, 72, teen15, today)
        assertTrue(result.detail.contains("Perzentile"))
        assertTrue(result.targetSummary.contains("Perzentile"))
    }
}
