package com.vault.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class VaultTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var vault: Vault

    @Before fun fresh() {
        // Safety: only the separate .qa copy of the app may be wiped
        check(context.packageName.endsWith(".qa"))
        context.getSharedPreferences("v", 0).edit().clear().commit()
        File(context.filesDir, "vault.bin").delete()
        File(context.filesDir, "att").deleteRecursively()
        vault = Vault(context)
        vault.setup("123456")
    }

    private fun item(files: List<Att> = emptyList(), deletedAt: Long = 0) = Item(UUID.randomUUID().toString(), "Login", "Mail",
        "General", listOf(Field("Password", "s3cret-value", true)), files = files, deletedAt = deletedAt)

    private fun attachment(text: String) = Att(UUID.randomUUID().toString(), "a.txt", "text/plain")
        .also { vault.writeFile(it.id, text.toByteArray()) }

    @Test fun rightAndWrongPin() {
        vault.lock()
        assertFalse(vault.unlock("000000"))
        assertTrue(Vault(context).unlock("123456"))
    }

    @Test fun lockoutAfterFiveWrongPins() {
        repeat(5) { vault.unlock("000000") }
        assertTrue(vault.waitSeconds() > 0)
        assertFalse(vault.unlock("123456"))
    }

    @Test fun changingPin() {
        assertFalse(vault.changePin("000000", "654321"))
        assertTrue(vault.changePin("123456", "654321"))
        assertFalse(Vault(context).unlock("123456"))
        assertTrue(Vault(context).unlock("654321"))
    }

    @Test fun savingEncryptsAndOldBinItemsArePurged() {
        val now = System.currentTimeMillis()
        val d = vault.load().copy(items = listOf(item()), bin = listOf(item(deletedAt = now), item(deletedAt = now - 31L * 86_400_000)))
        vault.save(d)
        assertFalse(String(File(context.filesDir, "vault.bin").readBytes(), Charsets.ISO_8859_1).contains("s3cret-value"))
        val loaded = vault.load()
        assertEquals(d.items, loaded.items)
        assertEquals(listOf(d.bin[0]), loaded.bin)
    }

    @Test fun unusedAttachmentsAreDeleted() {
        val keep = attachment("keep")
        val drop = attachment("drop")
        vault.save(vault.load().copy(items = listOf(item(listOf(keep)))))
        assertEquals("keep", vault.readFile(keep.id).decodeToString())
        assertTrue(runCatching { vault.readFile(drop.id) }.isFailure)
    }

    @Test fun backupAndRestore() {
        val a = attachment("hello")
        val d = vault.load().copy(items = listOf(item(listOf(a))))
        vault.save(d)
        val file = File(context.cacheDir, "test.kyr")
        vault.exportBackup(d, "backup-password", file)
        assertTrue(runCatching { vault.readBackup(file, "wrong-password") }.isFailure)
        vault.save(d.copy(items = emptyList()))
        assertEquals(d.items, vault.readBackup(file, "backup-password").items)
        assertEquals("hello", vault.readFile(a.id).decodeToString())
    }

    @Test fun appStartsWithoutCrashing() {
        ActivityScenario.launch(MainActivity::class.java).use { Thread.sleep(4000) }
    }
}
