package com.sokoul.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** openspec web-online: the cloud's copy of the page plans is the apps' own, never edited by hand. */
class PlanExportTest {
    @Test fun cloudPlansAreCurrent() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        val file = File(root, "cloud/src/plans.json")
        assertTrue("Run gradlew :server:exportPlans", file.exists())
        assertEquals("cloud/src/plans.json is stale: run gradlew :server:exportPlans", PlanExport.json(), file.readText().replace("\r\n", "\n"))
    }

    @Test fun everyHomeRowIsExported() {
        val home = PlanExport.export(java.time.LocalDate.of(2026, 11, 26))["sections"].toString()
        com.sokoul.pc.data.PagePlans.home.forEach { assertTrue(it.id, home.contains("\"${it.id}\"")) }
    }

    @Test fun cloudSagaDataMatchesTheAppResources() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        listOf("curated_sagas.json", "all_sagas.json").forEach { name ->
            assertEquals("cloud/src/$name is stale: run gradlew :server:exportPlans",
                File(root, "app/src/main/resources/$name").readBytes().toList(),
                File(root, "cloud/src/$name").readBytes().toList())
        }
    }
}
