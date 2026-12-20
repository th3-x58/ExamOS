# ExamOS
Offline-first Android app for Indian competitive exam prep. Local question bank import (PDF/DOCX/OCR), CBT mock simulator, deterministic scoring, and PDF reports.

**About**
*One question bank. Every examination.*

ExamOS is a standalone, offline-first native Android application for managing question banks, running computer-based mock tests, and analyzing performance across 50 major Indian competitive exams (UPSC, SSC, Railways, Banking, GATE, JEE, NEET, CAT, CLAT, CUET, and more).

Everything runs locally on the device—no mandatory cloud backend, no account creation, and no paid APIs required to use the app.

#### What it does

* **Local Profiles:** Supports up to 5 isolated user profiles per device with optional PIN or biometric lock.
* **Configurable Exam Engine:** Uses versioned JSON/database templates rather than hardcoded rules. Edit marking schemes, sections, timers, and question distributions per exam year or stage.
* **Document Import & OCR:** Extracts questions, options, diagrams, and separate answer keys from PDFs, DOCX files, and scanned papers (via on-device ML Kit OCR). Every extracted question goes through a manual verification queue before it can enter a test.
* **CBT Exam Simulator:** Full mock, sectional, topic-wise, and PYQ test modes with a state-tracked question palette, autosave, and timestamp-based timers that survive app kills and reboots.
* **Deterministic Scoring:** Handles single/multiple-correct MCQs, NAT with tolerance, partial marking, negative marking, and manual descriptive grading. Fully decoupled from the UI and unit-tested.
* **Exportable PDF Reports:** Generates two downloadable PDFs per attempt—a question-by-question Assessment Report and a Performance Analysis Report with subject/topic breakdowns and time metrics.
* **Optional AI Analysis:** Bring-your-own-key integration (starting with Gemini) stored via Android Keystore for post-test mistake analysis. Completely optional; offline deterministic analytics work out of the box.

#### Tech Stack

* **Core:** Kotlin, Jetpack Compose (Material 3), MVVM + Clean Architecture, Hilt, Coroutines, DataStore
* **Storage & Security:** Room (SQLite), SQLCipher, Android Keystore, WorkManager
* **Documents & Charts:** PDFBox Android, Google ML Kit (on-device OCR), OOXML/Apache POI, Vico, Android PdfDocument
