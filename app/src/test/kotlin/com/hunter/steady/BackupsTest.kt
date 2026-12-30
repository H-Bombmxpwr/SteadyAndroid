package com.hunter.steady

import com.hunter.steady.platform.AutoBackup
import com.hunter.steady.ui.screens.tables
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.*

class BackupsTest {
    @Test fun keepsTheNewestFiveOfItsOwn() {
        val ours = (1..7).map { "Steady 2026-12-0$it.json" }
        assertEquals(listOf("Steady 2026-12-02.json", "Steady 2026-12-01.json"), AutoBackup.old(ours.shuffled() + listOf("notes.json", "Steady plan.json", "Steady 2025-01-01.json.txt")))
    }
    @Test fun looksInsideAZip() {
        val b = ByteArrayOutputStream(); ZipOutputStream(b).use { z -> for ((n, t) in listOf("Nutrition.csv" to "Date,Meal", "readme.txt" to "hi")) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        assertEquals(listOf("Date,Meal"), tables(b.toByteArray()).map { String(it) }); assertEquals(1, tables("Date,Weight".toByteArray()).size)
    }
}
