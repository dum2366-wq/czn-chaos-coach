package com.example.cznchaoscoach

import com.example.cznchaoscoach.data.IconCategory
import com.example.cznchaoscoach.domain.IconPathResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class IconPathResolverTest {

    @Test
    fun `slugifies id correctly`() {
        assertEquals("orlea", IconPathResolver.slugify("Orlea"))
        assertEquals("eq_001", IconPathResolver.slugify("EQ #001!"))
        assertEquals("god_s_hammer", IconPathResolver.slugify("  God's Hammer  "))
    }

    @Test
    fun `unwraps single parent folder and normalizes case`() {
        val resolved = IconPathResolver.resolveZipEntry("icons/combatants/Orlea.webp")
        assertNotNull(resolved)
        assertEquals(IconCategory.COMBATANTS, resolved?.category)
        assertEquals("orlea", resolved?.slugId)
        assertEquals("webp", resolved?.extension)
        assertEquals("combatants/orlea.webp", resolved?.relativePath)
    }

    @Test
    fun `supports direct root category layout`() {
        val resolved = IconPathResolver.resolveZipEntry("equipment/eq_001.PNG")
        assertNotNull(resolved)
        assertEquals(IconCategory.EQUIPMENT, resolved?.category)
        assertEquals("eq_001", resolved?.slugId)
        assertEquals("png", resolved?.extension)
        assertEquals("equipment/eq_001.png", resolved?.relativePath)
    }

    @Test
    fun `rejects path traversal and absolute paths`() {
        assertNull(IconPathResolver.resolveZipEntry("../evil.png"))
        assertNull(IconPathResolver.resolveZipEntry("combatants/../evil.png"))
        assertNull(IconPathResolver.resolveZipEntry("/etc/passwd"))
        assertNull(IconPathResolver.resolveZipEntry("a\\..\\b.png"))
        assertNull(IconPathResolver.resolveZipEntry("C:\\Windows\\system32\\a.png"))

        val baseDir = File(System.getProperty("java.io.tmpdir"), "czn_test_icons")
        assertNull(IconPathResolver.safeDestinationFile(baseDir, "../outside.png"))
        assertNotNull(IconPathResolver.safeDestinationFile(baseDir, "cards/softie.webp"))
    }

    @Test
    fun `skips macosx metadata and hidden files`() {
        assertNull(IconPathResolver.resolveZipEntry("__MACOSX/combatants/._orlea.webp"))
        assertNull(IconPathResolver.resolveZipEntry("combatants/._file.png"))
        assertNull(IconPathResolver.resolveZipEntry("cards/.hidden.png"))
    }

    @Test
    fun `enforces extension and category whitelist`() {
        assertNull(IconPathResolver.resolveZipEntry("combatants/script.sh"))
        assertNull(IconPathResolver.resolveZipEntry("combatants/icon.gif"))
        assertNull(IconPathResolver.resolveZipEntry("combatants/icon.svg"))
        assertNull(IconPathResolver.resolveZipEntry("unknown_cat/orlea.webp"))
        assertNotNull(IconPathResolver.resolveZipEntry("cards/Softie.jpg"))
        assertNotNull(IconPathResolver.resolveZipEntry("cards/Softie.jpeg"))
    }
}
