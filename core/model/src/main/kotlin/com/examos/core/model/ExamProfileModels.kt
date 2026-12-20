package com.examos.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ExamSectionConfig(
    val id: String,
    val name: String,
    val subject: String,
    val questionCount: Int,
    val durationMinutes: Int? = null,
    val markingOverride: MarkingRule? = null,
    val allowedQuestionTypes: List<QuestionType> = listOf(QuestionType.SINGLE_CHOICE_MCQ),
    val navigationRule: SectionNavigationRule = SectionNavigationRule.FREE,
    val optionalGroup: String? = null
)

@Serializable
data class ExamProfile(
    val id: String,
    val ownerProfileId: String? = null,
    val name: String,
    val shortName: String,
    val category: ExamCategory,
    val year: Int = 2026,
    val stage: String = "Stage I",
    val paper: String = "Paper 1",
    val durationMinutes: Int,
    val sectionalTimingEnabled: Boolean = false,
    val totalQuestions: Int,
    val maxMarks: Double,
    val defaultPositiveMarks: Double = 1.0,
    val defaultNegativeMarks: Double = 0.25,
    val questionTypeMarkingOverrides: Map<QuestionType, MarkingRule> = emptyMap(),
    val sections: List<ExamSectionConfig> = emptyList(),
    val subjects: List<String> = emptyList(),
    val topics: List<String> = emptyList(),
    val optionalSubjects: List<String> = emptyList(),
    val difficultyDistribution: Map<DifficultyLevel, Int> = emptyMap(),
    val navigationRule: SectionNavigationRule = SectionNavigationRule.FREE,
    val verificationStatus: VerificationStatus = VerificationStatus.EDITABLE_TEMPLATE,
    val verificationNote: String = "Editable template — verify current pattern against the official examination notification.",
    val sourceDate: String = "2026-12-10",
    val sourceReference: String? = null,
    val version: Int = 1,
    val isBuiltIn: Boolean = true,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)
