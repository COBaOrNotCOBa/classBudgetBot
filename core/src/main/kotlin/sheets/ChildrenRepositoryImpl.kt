package sheets

import config.ChildrenSheetColumns
import config.SheetsConfig
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class ChildrenRepositoryImpl(
    private val sheetsClient: GoogleSheetsClientImpl,
    private val config: SheetsConfig
) : ChildrenRepository {

    override fun getAllMappings(): List<Triple<Long, String, String>> {
        val rows = sheetsClient.readRange(
            spreadsheetId = config.spreadsheetId,
            rangeA1 = config.childrenRange
        )

        if (rows.isEmpty()) return emptyList()

        return rows.drop(1).mapNotNull { row ->
            fun cell(col: Int): String? = row.getOrNull(col)?.trim()

            val parentIdStr = cell(ChildrenSheetColumns.PARENT_ID)
            val childName   = cell(ChildrenSheetColumns.CHILD_NAME)
            val parentName  = cell(ChildrenSheetColumns.PARENT_NAME)

            if (parentIdStr.isNullOrEmpty() || childName.isNullOrEmpty() || parentName.isNullOrEmpty()) {
                return@mapNotNull null
            }

            val parentId = parentIdStr.toLongOrNull() ?: return@mapNotNull null

            Triple(parentId, childName, parentName)
        }
    }

    override fun addMapping(parentId: Long, childName: String, parentName: String) {
        val row: List<Any?> = listOf(
            parentId.toString(),
            childName,
            parentName
        )

        sheetsClient.appendRowToRange(
            spreadsheetId = config.spreadsheetId,
            rangeA1 = config.childrenRange,
            values = listOf(row)
        )
    }

    override fun archiveMapping(parentId: Long, childName: String): Boolean {
        val spreadsheetId = config.spreadsheetId
        val rangeA1 = config.childrenRange            // например "ListOfChildren!A:C"
        val sheetName = rangeA1.substringBefore("!")  // "ListOfChildren"

        val rows = sheetsClient.readRange(
            spreadsheetId = spreadsheetId,
            rangeA1 = rangeA1
        )

        if (rows.size <= 1) return false // только заголовок или пусто

        var rowIndexInSheet = -1 // 1-based индекс строки в листе

        rows.drop(1).forEachIndexed { index, row ->
            val parentIdStr = row.getOrNull(ChildrenSheetColumns.PARENT_ID)?.trim()
            val childCell   = row.getOrNull(ChildrenSheetColumns.CHILD_NAME)?.trim()

            if (parentIdStr == parentId.toString() && childCell == childName) {
                rowIndexInSheet = index + 2 // +1 заголовок, +1 для 1-based
                return@forEachIndexed
            }
        }

        if (rowIndexInSheet == -1) {
            return false
        }

        // Читаем A:D конкретной строки
        val rowRange = "$sheetName!A$rowIndexInSheet:D$rowIndexInSheet"
        val rowValues = sheetsClient.readRange(spreadsheetId, rowRange)
        val row = rowValues.firstOrNull() ?: emptyList()

        val currentParentId = row.getOrNull(ChildrenSheetColumns.PARENT_ID)?.trim().orEmpty()
        if (currentParentId.isEmpty()) {
            return false
        }

        val archiveColumnIndex = 3 // D, 0-based
        val currentArchive = row.getOrNull(archiveColumnIndex)?.trim().orEmpty()
        val newArchive = if (currentArchive.isEmpty()) {
            currentParentId
        } else {
            "$currentArchive,$currentParentId"
        }

        // Очищаем PARENT_ID (A)
        sheetsClient.writeCell(
            spreadsheetId = spreadsheetId,
            sheetName = sheetName,
            rowIndex = rowIndexInSheet - 1,                 // 0-based
            columnIndex = ChildrenSheetColumns.PARENT_ID,   // 0 -> A
            value = ""
        )

        // Записываем в архивный столбец (D)
        sheetsClient.writeCell(
            spreadsheetId = spreadsheetId,
            sheetName = sheetName,
            rowIndex = rowIndexInSheet - 1,
            columnIndex = archiveColumnIndex,
            value = newArchive
        )

        return true
    }

    fun markParentSeen(parentId: Long, at: Instant) {
        val spreadsheetId = config.spreadsheetId
        val range = config.childrenRange // "ListOfChildren!A:D"
        val sheetName = range.substringBefore("!")

        val rows = sheetsClient.readRange(
            spreadsheetId = spreadsheetId,
            rangeA1 = range
        )
        if (rows.isEmpty()) return

        // ищем строку по parentId в столбце A
        val parentIdStr = parentId.toString()

        val rowIndexZeroBased = rows
            .drop(1) // пропускаем заголовок
            .indexOfFirst { row ->
                val cell = row.getOrNull(ChildrenSheetColumns.PARENT_ID)?.trim()
                cell == parentIdStr
            }.takeIf { it >= 0 } ?: return

        // rowIndexZeroBased сейчас отсчитан от второй строки, учитываем заголовок
        val absoluteRowIndex = rowIndexZeroBased + 1 // 0 — заголовок, 1 — первая строка данных

        val timestamp = lastSeenFormatter.format(at)

        sheetsClient.writeCell(
            spreadsheetId = spreadsheetId,
            sheetName = sheetName,
            rowIndex = absoluteRowIndex,               // 0-based индекс строки
            columnIndex = ChildrenSheetColumns.LAST_SEEN, // столбец D
            value = timestamp
        )
    }


    private val lastSeenFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault())
}
