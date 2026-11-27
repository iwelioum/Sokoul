package com.sokoul.pc

import com.sokoul.pc.data.L
import com.sokoul.pc.startup.PermissionNeed
import com.sokoul.pc.startup.StartupPermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** openspec/changes/startup-permissions: what the first screen asks, and when it lets the person go on. */
class StartupPermissionsTest {
    private val install = PermissionNeed("install", L("Install updates", "Installer les mises à jour"), L("", ""), required = true)
    private val alarms = PermissionNeed("alarms", L("Record on time", "Enregistrer à l'heure exacte"), L("", ""), required = false)
    private val needs = listOf(install, alarms)

    @Test fun `the first launch lists every missing permission`() {
        assertEquals(needs, StartupPermissions.toAsk(needs, { false }, asked = emptySet()))
        assertEquals(listOf(alarms), StartupPermissions.toAsk(needs, { it == "install" }, asked = emptySet()))
        assertEquals(emptyList<PermissionNeed>(), StartupPermissions.toAsk(needs, { true }, asked = emptySet()))
    }

    @Test fun `later, only a withdrawn required permission brings the screen back`() {
        assertEquals(emptyList<PermissionNeed>(), StartupPermissions.toAsk(needs, { it == "install" }, asked = setOf("install", "alarms")))
        assertEquals(needs, StartupPermissions.toAsk(needs, { false }, asked = setOf("install", "alarms")))
    }

    @Test fun `a permission added by an update is offered once`() {
        val reopen = PermissionNeed("reopen", L("Open again after an update", "Se rouvrir après une mise à jour"), L("", ""), required = false)
        val withNew = needs + reopen
        assertEquals(listOf(alarms, reopen), StartupPermissions.toAsk(withNew, { it == "install" }, asked = setOf("install", "alarms")))
        assertEquals(emptyList<PermissionNeed>(), StartupPermissions.toAsk(withNew, { it == "install" }, asked = setOf("install", "alarms", "reopen")))
        // The first version stored "1": nothing counted as asked.
        assertEquals(emptySet<String>(), StartupPermissions.askedOf("1"))
        assertEquals(setOf("alarms", "install"), StartupPermissions.askedOf("alarms,install"))
    }

    @Test fun `continuing needs the required ones, unless the device has no page for them`() {
        assertFalse(StartupPermissions.canContinue(needs, { false }, emptySet()))
        assertTrue(StartupPermissions.canContinue(needs, { it == "install" }, emptySet()))
        assertTrue(StartupPermissions.canContinue(needs, { false }, setOf("install")))
    }
}
