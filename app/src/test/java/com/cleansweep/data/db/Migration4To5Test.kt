/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Migration4To5Test {

    @Test
    fun databaseVersionIsFiveAndAllMigrationsAreContiguous() {
        assertEquals(5, CleanSweepDatabase.VERSION)
        assertEquals(4, MIGRATION_4_5.startVersion)
        assertEquals(5, MIGRATION_4_5.endVersion)

        val pairs = ALL_MIGRATIONS.map { it.startVersion to it.endVersion }
        assertEquals(
            listOf(1 to 2, 2 to 3, 3 to 4, 4 to 5),
            pairs
        )
    }

    @Test
    fun migration4To5CreatesMoveHistoryTableWithExactColumnsAndIndices() {
        assertEquals(4, MIGRATION_4_5_STATEMENTS.size)

        val createTable = MIGRATION_4_5_STATEMENTS.first()
        assertTrue(createTable.startsWith("CREATE TABLE IF NOT EXISTS `move_history`"))
        assertFalse("Migration must never drop tables", createTable.contains("DROP ", ignoreCase = true))

        val requiredColumns = listOf(
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL",
            "`batchId` TEXT NOT NULL",
            "`sourcePath` TEXT NOT NULL",
            "`sourceFolderName` TEXT NOT NULL",
            "`targetPath` TEXT NOT NULL",
            "`targetFolderName` TEXT NOT NULL",
            "`fileName` TEXT NOT NULL",
            "`mimeType` TEXT NOT NULL",
            "`isVideo` INTEGER NOT NULL",
            "`fileSize` INTEGER NOT NULL",
            "`taskId` INTEGER",
            "`taskName` TEXT",
            "`movedAt` INTEGER NOT NULL",
            "`revertedAt` INTEGER"
        )
        requiredColumns.forEach { columnDef ->
            assertTrue("Missing column definition: $columnDef", createTable.contains(columnDef))
        }

        val indices = MIGRATION_4_5_STATEMENTS.drop(1)
        assertTrue(indices.any { it.contains("`index_move_history_batchId`") && it.contains("(`batchId`)") })
        assertTrue(indices.any { it.contains("`index_move_history_movedAt`") && it.contains("(`movedAt`)") })
        assertTrue(indices.any { it.contains("`index_move_history_revertedAt`") && it.contains("(`revertedAt`)") })

        MIGRATION_4_5_STATEMENTS.forEach { sql ->
            assertFalse("Must never alter/drop existing user tables: $sql", sql.contains("organization_tasks", ignoreCase = true))
            assertFalse("Must never alter/drop existing trash table: $sql", sql.contains("trash_items", ignoreCase = true))
        }
    }

    @Test
    fun migration4To5MatchesExportedRoomSchemaV5() {
        val schemaFile = listOf(
            File("schemas/com.cleansweep.data.db.CleanSweepDatabase/5.json"),
            File("app/schemas/com.cleansweep.data.db.CleanSweepDatabase/5.json")
        ).firstOrNull { it.isFile }
        assertTrue("Expected exported Room schema 5.json to exist", schemaFile != null)

        val content = schemaFile!!.readText()
        assertTrue(content.contains("\"version\": 5"))
        MIGRATION_4_5_STATEMENTS.forEach { sql ->
            val templateSql = sql
                .replace("`move_history` (", "`\${TABLE_NAME}` (")
                .replace("ON `move_history`", "ON `\${TABLE_NAME}`")
            assertTrue(
                "Exported 5.json must contain matching SQL: $templateSql",
                content.contains(templateSql)
            )
        }
    }
}
