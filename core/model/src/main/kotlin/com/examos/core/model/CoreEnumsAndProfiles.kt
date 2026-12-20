package com.examos.core.model

import kotlinx.serialization.Serializable

@Serializable
data class UserProfile(
    val id: String,
    val displayName: String,
    val avatarIdentifier: String = "avatar_default",
    val avatarImagePath: String? = null,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val biometricEnabled: Boolean = false,
    val isGuest: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    val hasPin: Boolean get() = !pinHash.isNullOrBlank() && !pinSalt.isNullOrBlank()
}

@Serializable
enum class ExamCategory(val displayName: String, val folderKey: String) {
    CIVIL_SERVICES_DEFENCE("Civil Services & Defence", "civil_services"),
    SSC_CENTRAL("SSC & Central Recruitment", "other"),
    RAILWAYS("Railways", "other"),
    BANKING_FINANCE("Banking & Financial Regulators", "banking"),
    ENGINEERING_SCIENTIFIC("Engineering & Scientific", "engineering"),
    MEDICAL_ENTRANCE("Medical & Postgraduate Entrance", "medical"),
    MANAGEMENT("Management", "management"),
    LAW("Law", "other"),
    UNIVERSITY_TEACHING("University & Teaching", "other"),
    CUSTOM("Custom Examinations", "other")
}

@Serializable
enum class VerificationStatus(val label: String) {
    EDITABLE_TEMPLATE("Editable Template"),
    USER_VERIFIED("User Verified"),
    OFFICIAL_VERIFIED("Official Pattern Verified")
}

@Serializable
enum class SectionNavigationRule(val label: String) {
    FREE("Free Navigation"),
    SEQUENTIAL_ONLY("Sequential Sections Only"),
    LOCKED_AFTER_EXIT("Locked After Leaving Section")
}

@Serializable
enum class PartialMarkingType {
    NONE,
    PER_CORRECT_OPTION_NO_WRONG,
    PROPORTIONAL
}

@Serializable
data class MarkingRule(
    val positiveMarks: Double = 1.0,
    val negativeMarks: Double = 0.0,
    val partialMarkingType: PartialMarkingType = PartialMarkingType.NONE,
    val zeroMarksOnUnattempted: Boolean = true,
    val numericalTolerance: Double = 0.0
)

@Serializable
enum class QuestionType(val displayName: String, val shortCode: String) {
    SINGLE_CHOICE_MCQ("Single-Correct MCQ", "MCQ"),
    MULTIPLE_CHOICE_MCQ("Multiple-Correct MCQ", "MSQ"),
    NUMERICAL_ANSWER_TYPE("Numerical Answer Type", "NAT"),
    TRUE_FALSE("True / False", "T/F"),
    SHORT_ANSWER("Short Answer", "SA"),
    DESCRIPTIVE_ESSAY("Descriptive / Essay", "DESC"),
    IMAGE_BASED("Image-Based", "IMG"),
    CASE_BASED("Case / Passage-Based", "CASE"),
    TABLE_DIAGRAM_MATH("Table / Diagram / Math", "TDM");

    val isAutoGradable: Boolean
        get() = this != SHORT_ANSWER && this != DESCRIPTIVE_ESSAY
}

@Serializable
enum class DifficultyLevel(val label: String) {
    EASY("Easy"),
    MEDIUM("Medium"),
    DIFFICULT("Difficult"),
    UNSPECIFIED("Unspecified")
}

@Serializable
enum class QuestionValidationStatus(val label: String) {
    VERIFIED("Verified"),
    NEEDS_REVIEW("Needs Review"),
    INCOMPLETE("Incomplete"),
    ANSWER_MISSING("Answer Missing"),
    PARSING_FAILED("Parsing Failed");

    val isPublishableByDefault: Boolean
        get() = this == VERIFIED
}
