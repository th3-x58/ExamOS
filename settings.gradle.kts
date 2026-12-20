pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ExamOS"

include(":app")
include(":core:model")
include(":core:common")
include(":core:security")
include(":core:database")
include(":core:design")
include(":domain:scoring")
include(":domain:parsing")
include(":domain:validation")
include(":domain:analytics")
include(":data:importer")
include(":data:local")
include(":data:repository")
include(":feature:onboarding")
include(":feature:dashboard")
include(":feature:exam_catalogue")
include(":feature:question_banks")
include(":feature:exam_builder")
include(":feature:exam_engine")
include(":feature:assessment")
include(":feature:analytics")
include(":feature:ai_analysis")
include(":feature:settings")
