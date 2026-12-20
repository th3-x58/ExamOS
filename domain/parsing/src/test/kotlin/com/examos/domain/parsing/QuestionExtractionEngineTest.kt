package com.examos.domain.parsing

import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionExtractionEngineTest {

    @Test
    fun `extracts numbered MCQs inline options trailing answer key and preserves page numbers`() {
        val page1 = ExtractedPageContent(
            pageNumber = 1,
            text = """
                1. Which data structure uses FIFO?
                (A) Stack
                (B) Queue
                (C) Tree
                (D) Graph

                2. [MSQ] Which of the following are prime numbers?
                (A) 2 (B) 4 (C) 5 (D) 9
            """.trimIndent()
        )
        val page2 = ExtractedPageContent(
            pageNumber = 2,
            text = """
                3. [NAT] Compute the sum of first 5 natural numbers.

                4. What is the capital of India?
                (A) Mumbai
                (B) New Delhi

                Answer Key
                1. B - Queue follows First-In-First-Out.
                2. A, C
                3. 15
            """.trimIndent()
        )

        val report = QuestionExtractionEngine.extract(
            sourceDocumentName = "sample_paper.pdf",
            pages = listOf(page1, page2)
        )

        assertEquals(4, report.drafts.size)
        assertEquals(3, report.matchedAnswerCount)

        val q1 = report.drafts[0]
        assertEquals("1", q1.questionNumber)
        assertEquals(1, q1.sourcePageNumber)
        assertEquals(4, q1.options.size)
        assertEquals(listOf("B"), q1.effectiveAnswer?.selectedLabels)
        assertTrue(q1.explanation?.contains("First-In-First-Out") == true)
        assertEquals(QuestionValidationStatus.VERIFIED, q1.validationStatus)

        val q2 = report.drafts[1]
        assertEquals(QuestionType.MULTIPLE_CHOICE_MCQ, q2.questionType)
        assertEquals(4, q2.options.size)
        assertEquals(listOf("A", "C"), q2.effectiveAnswer?.selectedLabels)

        val q3 = report.drafts[2]
        assertEquals(2, q3.sourcePageNumber)
        assertEquals(QuestionType.NUMERICAL_ANSWER_TYPE, q3.questionType)
        assertEquals(15.0, q3.effectiveAnswer?.numericalValue ?: 0.0, 1e-6)

        // Q4 had no answer key entry — must NEVER fabricate an answer!
        val q4 = report.drafts[3]
        assertNull(q4.effectiveAnswer)
        assertEquals(QuestionValidationStatus.ANSWER_MISSING, q4.validationStatus)
    }

    @Test
    fun `matches separate answer key document and detects duplicate text within batch`() {
        val page = ExtractedPageContent(
            pageNumber = 1,
            text = """
                1. Newton's second law relates force to mass and acceleration.
                A. True
                B. False

                2. Newton's second law relates force to mass and acceleration.
                A. True
                B. False
            """.trimIndent()
        )
        val separateKey = """
            1. True
            2. A
        """.trimIndent()

        val report = QuestionExtractionEngine.extract(
            sourceDocumentName = "physics.docx",
            pages = listOf(page),
            separateAnswerKeyText = separateKey
        )

        assertEquals(2, report.drafts.size)
        assertEquals(QuestionType.TRUE_FALSE, report.drafts[0].questionType)
        assertNotNull(report.drafts[0].matchedAnswerKey)
        assertNotNull(report.drafts[1].duplicateOfQuestionId)
        assertEquals(QuestionValidationStatus.NEEDS_REVIEW, report.drafts[1].validationStatus)
    }

    @Test
    fun `extracts scanned medical PG style QNo numeric options and inline Ans with Ref`() {
        val page = ExtractedPageContent(
            pageNumber = 4,
            text = """
                Q.No. 1. A 32-year-old female presents with malar rash and photosensitivity. Most specific antibody is:
                (1) Anti-dsDNA
                (2) Anti-Smith
                (3) Anti-Ro
                (4) ANA
                Ans. (2)
                Ref: Harrison 21st ed. Anti-Smith is most specific for SLE.
            """.trimIndent()
        )

        val report = QuestionExtractionEngine.extract(
            sourceDocumentName = "neet_pg_recall.pdf",
            pages = listOf(page)
        )

        assertEquals(1, report.drafts.size)
        val q = report.drafts[0]
        assertEquals("1", q.questionNumber)
        assertEquals(4, q.sourcePageNumber)
        assertEquals(4, q.options.size)
        assertEquals("B", q.options[1].label)
        assertEquals("Anti-Smith", q.options[1].text)
        assertEquals(QuestionType.CASE_BASED, q.questionType)
        assertEquals(listOf("B"), q.effectiveAnswer?.selectedLabels)
        assertTrue(q.explanation?.contains("Harrison") == true)
    }
}
