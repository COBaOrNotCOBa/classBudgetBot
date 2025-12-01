package sheets

import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.sheets.v4.Sheets
import com.google.api.services.sheets.v4.model.ValueRange
import com.google.auth.http.HttpCredentialsAdapter
import com.google.auth.oauth2.GoogleCredentials

class GoogleSheetsClientImpl {

    private val jsonFactory = GsonFactory.getDefaultInstance()
    private val httpTransport: NetHttpTransport = GoogleNetHttpTransport.newTrustedTransport()
    private val sheetsService: Sheets

    init {
        // Используем GOOGLE_APPLICATION_CREDENTIALS из переменной окружения.
        // Credentials.json должен соответствовать сервисному аккаунту с доступом к таблице.
        val credentials = GoogleCredentials.getApplicationDefault()
            .createScoped(listOf("https://www.googleapis.com/auth/spreadsheets"))

        val requestInitializer = HttpCredentialsAdapter(credentials)

        sheetsService = Sheets.Builder(httpTransport, jsonFactory, requestInitializer)
            .setApplicationName("ClassBudgetBot")
            .build()
    }

    /**
     * Чтение диапазона по spreadsheetId + A1-диапазону.
     */
    fun readRange(spreadsheetId: String, rangeA1: String): List<List<String?>> {
        val response: ValueRange = sheetsService.spreadsheets().values()
            .get(spreadsheetId, rangeA1)
            .execute()

        val values = response.getValues() ?: emptyList()
        return values.map { row -> row.map { it?.toString() } }
    }

    /**
     * Добавление строк в конец диапазона (append).
     */
    fun appendRowToRange(
        spreadsheetId: String,
        rangeA1: String,
        values: List<List<Any?>>
    ) {
        val body = ValueRange().setValues(values)

        sheetsService.spreadsheets().values()
            .append(spreadsheetId, rangeA1, body)
            .setValueInputOption("USER_ENTERED")
            .execute()
    }

    /**
     * Запись одиночной ячейки по (sheetName, rowIndex, columnIndex).
     * rowIndex/columnIndex — 0-based.
     */
    fun writeCell(
        spreadsheetId: String,
        sheetName: String,
        rowIndex: Int,      // 0-based: 0 -> первая строка
        columnIndex: Int,   // 0-based: 0 -> A
        value: Any?
    ) {
        val columnLetter = columnIndexToLetter(columnIndex)
        val rowNumber = rowIndex + 1
        val rangeA1 = "$sheetName!$columnLetter$rowNumber"

        val body = ValueRange().setValues(listOf(listOf(value)))

        sheetsService.spreadsheets().values()
            .update(spreadsheetId, rangeA1, body)
            .setValueInputOption("USER_ENTERED")
            .execute()
    }

    /**
     * Запись диапазона значений в A1-диапазон.
     */
    fun writeRange(
        spreadsheetId: String,
        rangeA1: String,
        values: List<List<Any?>>
    ) {
        val body = ValueRange().setValues(values)

        sheetsService.spreadsheets().values()
            .update(spreadsheetId, rangeA1, body)
            .setValueInputOption("USER_ENTERED")
            .execute()
    }

    private fun columnIndexToLetter(index: Int): String {
        var i = index
        val sb = StringBuilder()
        while (i >= 0) {
            val rem = i % 26
            sb.append(('A'.code + rem).toChar())
            i = i / 26 - 1
        }
        return sb.reverse().toString()
    }
}
