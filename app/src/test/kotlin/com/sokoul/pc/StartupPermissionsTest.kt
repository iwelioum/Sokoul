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
        assertEquals(needs, StartupPermissions.toAsk(needs, { false }, askedBefore = false))
        assertEquals(listOf(alarms), StartupPermissions.toAsk(needs, { it == "install" }, askedBefore = false))
        assertEquals(emptyList<PermissionNeed>(), StartupPermissions.toAsk(needs, { true }, askedBefore = false))
    }

    @Test fun `later, only a withdrawn required permission brings the screen back`() {
        assertEquals(emptyList<PermissionNeed>(), StartupPermissions.toAsk(needs, { it == "install" }, askedBefore = true))
        assertEquals(needs, StartupPermissions.toAsk(needs, { false }, askedBefore = true))
    }

    @Test fun `continuing needs the required ones, unless the device has no page for them`() {
        assertFalse(StartupPermissions.canContinue(needs, { false }, emptySet()))
        assertTrue(StartupPermissions.canContinue(needs, { it == "install" }, emptySet()))
        assertTrue(StartupPermissions.canContinue(needs, { false }, setOf("install")))
    }
}
