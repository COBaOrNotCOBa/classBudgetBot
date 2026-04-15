package bot

import com.github.kotlintelegrambot.Bot
import com.github.kotlintelegrambot.bot
import com.github.kotlintelegrambot.dispatch
import com.github.kotlintelegrambot.dispatcher.command
import com.github.kotlintelegrambot.dispatcher.document
import com.github.kotlintelegrambot.dispatcher.text
import com.github.kotlintelegrambot.entities.ChatId
import com.github.kotlintelegrambot.entities.KeyboardReplyMarkup
import com.github.kotlintelegrambot.entities.Message
import com.github.kotlintelegrambot.entities.TelegramFile
import com.github.kotlintelegrambot.entities.keyboard.KeyboardButton
import com.github.kotlintelegrambot.logging.LogLevel
import state.ConversationState.PayState
import state.ConversationState.PayStep
import state.ConversationState.RequestAccessState
import state.ConversationState.RequestAccessStep
import state.ConversationState.AddExpenseState
import state.ConversationState.AddExpenseStep
import config.SheetsConfig
import domain.model.DestinationType
import domain.service.BalanceService
import domain.service.BalanceServiceImpl
import domain.service.ChildrenService
import domain.service.ChildrenServiceImpl
import domain.service.ExpenseService
import domain.service.ExpenseServiceImpl
import domain.service.PaymentService
import domain.service.PaymentServiceImpl
import sheets.BalancesRepositoryImpl
import sheets.ChildrenRepositoryImpl
import sheets.ExpensesRepositoryImpl
import sheets.GoogleSheetsClientImpl
import sheets.PaymentsRepositoryImpl
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LOG_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

private val usageLogFile = File("bot_usage.log")

private fun logUserUsage(
    tag: String,
    message: Message,
    childrenRepository: ChildrenRepositoryImpl
) {
    val now = Instant.now()
    val from = message.from
    val userId = from?.id
    val username = from?.username
    val fullName = listOfNotNull(from?.firstName, from?.lastName)
        .joinToString(" ")
        .ifBlank { null }

    val chatId = message.chat.id

    val line = buildString {
        append("[")
        append(LOG_TIME_FORMATTER.format(now))
        append("] [")
        append(tag)
        append("] chatId=")
        append(chatId)
        append(" userId=")
        append(userId)
        append(" username=")
        append(username)
        append(" name=")
        append(fullName)
        append('\n')
    }

    runCatching {
        usageLogFile.appendText(line)
    }.onFailure {
        println("Не удалось записать лог использования бота: ${it.message}")
    }

    // если знаем Telegram ID, пробуем пометить родителя в листе доступа
    if (userId != null) {
        runCatching {
            childrenRepository.markParentSeen(userId, now)
        }.onFailure {
            println("Не удалось пометить parentId=$userId в ListOfChildren: ${it.message}")
        }
    }
}

fun main() {
    val token = System.getenv("TELEGRAM_BOT_TOKEN")
        ?: error("Не найден TELEGRAM_BOT_TOKEN в переменных окружения")


    val spreadsheetId = System.getenv("SPREADSHEET_ID")
        ?: error("Не найден SPREADSHEET_ID в переменных окружения")

    val paymentPhone = System.getenv("PAYMENT_PHONE") ?: "+7XXXXXXXXXX"
    val paymentAccountRaw = System.getenv("PAYMENT_ACCOUNT") ?: "Реквизиты счета не заданы"
    val paymentAccount = paymentAccountRaw.replace("\\n", "\n")

    // Строка для QR. Рекомендуется формат ST00012 для переводов по реквизитам.
    val paymentQrText = System.getenv("PAYMENT_QR_TEXT") ?: ""

    val sheetsConfig = SheetsConfig(
        spreadsheetId = spreadsheetId,
        childrenRange = "ListOfChildren!A:E",
        balancesRange = "Main!B:AL",
        incomeRange = "Ответы на форму (1)!A:H",
        expensesSheetName = "Main",
        expensesStartColumnIndex = 4 // столбец E
    )

    val sheetsClient = GoogleSheetsClientImpl()
    val childrenRepository = ChildrenRepositoryImpl(sheetsClient, sheetsConfig)
    val childrenService: ChildrenService = ChildrenServiceImpl(childrenRepository)

    val balancesRepository = BalancesRepositoryImpl(sheetsClient, sheetsConfig)
    val balanceService: BalanceService = BalanceServiceImpl(balancesRepository)

    val paymentsRepository = PaymentsRepositoryImpl(sheetsClient, sheetsConfig)
    val paymentService: PaymentService = PaymentServiceImpl(paymentsRepository)

    val adminIdEnv = System.getenv("ADMIN_TELEGRAM_ID")
        ?: error("Не найден ADMIN_TELEGRAM_ID в переменных окружения")
    val adminTelegramId = adminIdEnv.toLongOrNull()
        ?: error("ADMIN_TELEGRAM_ID должен быть числом (telegram id админа)")

    val debtThresholdEnv = System.getenv("DEBT_THRESHOLD") ?: "5000"
    val debtThreshold = debtThresholdEnv.toBigDecimalOrNull()
        ?: error("DEBT_THRESHOLD должен быть числом, сейчас: $debtThresholdEnv")

    val expensesRepository = ExpensesRepositoryImpl(sheetsClient, sheetsConfig)
    val expenseService: ExpenseService = ExpenseServiceImpl(expensesRepository, sheetsConfig)

    val stateStore = InMemoryConversationStateStore()

    val bot = bot {
        this.token = token
        logLevel = LogLevel.Network.Body
        httpClientInterceptors = listOf(NetworkBackoffInterceptor())

        dispatch {

            command("start") {
                logUserUsage("command /start", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                bot.sendStartForUser(
                    chatId = chatId,
                    userId = userId,
                    childrenService = childrenService
                )
            }

            command("my_child") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                bot.sendMyChildForUser(
                    chatId = chatId,
                    userId = userId,
                    childrenService = childrenService,
                    withKeyboard = false
                )
            }

            command("balance") {
                logUserUsage("command /balance", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                bot.sendBalanceForUser(
                    chatId = chatId,
                    userId = userId,
                    childrenService = childrenService,
                    balanceService = balanceService,
                    withKeyboard = false
                )
            }

            command("my_payments") {
                logUserUsage("command /my_payments", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                bot.sendPaymentsForUser(
                    chatId = chatId,
                    userId = userId,
                    childrenService = childrenService,
                    paymentService = paymentService,
                    withKeyboard = false
                )
            }

            command("requisites") {
                logUserUsage("command /requisites", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                bot.sendRequisitesForUser(
                    chatId = chatId,
                    userId = userId,
                    childrenService = childrenService,
                    paymentPhone = paymentPhone,
                    paymentAccount = paymentAccount,
//                    paymentQrText = paymentQrText,
                    withKeyboard = false
                )
            }


            command("pay") {
                logUserUsage("command /pay", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                val child = childrenService.getChildByParent(userId)
                val parent = childrenService.getParentByTelegramId(userId)

                if (child == null || parent == null) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Ваш Telegram ещё не привязан к ученику."
                    )
                    return@command
                }

                // Сохраняем состояние: ждём сумму
                stateStore.setState(
                    userId,
                    PayState(step = PayStep.WAITING_FOR_AMOUNT)
                )

                bot.sendMessage(
                    chatId = chatId,
                    text = "Введите сумму перевода в рублях (например, 1500 или 100)."
                )
            }

            command("debtors") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                // Порог можно переопределить аргументом: /debtors 700
                val argsText = args.joinToString(" ").trim()
                val threshold = if (argsText.isNotEmpty()) {
                    argsText.replace(",", ".").toBigDecimalOrNull() ?: debtThreshold
                } else {
                    debtThreshold
                }

                val allBalances = balanceService.getAllBalances()
                if (allBalances.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Балансов нет, возможно, ещё не настроена основная таблица."
                    )
                    return@command
                }

                // Должники: баланс < 0 и |баланс| >= threshold
                val debtors = allBalances
                    .filter { it.amount < BigDecimal.ZERO }
                    .filter { it.amount.abs() >= threshold }
                    .sortedBy { it.childName }

                if (debtors.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Должников с задолженностью от $threshold ₽ нет."
                    )
                    return@command
                }

                val sb = StringBuilder()
                sb.appendLine("Должники (задолженность ≥ $threshold ₽):")
                sb.appendLine()

                debtors.forEach { balance ->
                    val childName = balance.childName
                    val amount = balance.amount

                    // ищем родителей ребёнка по листу ListOfChildren
                    val parents = childrenService.getParentsByChild(childName)

                    val parentsText = if (parents.isEmpty()) {
                        "родители не найдены в ListOfChildren"
                    } else {
                        parents.joinToString(separator = "; ") { p ->
                            buildString {
                                append(p.name)
                                append(" (id: ")
                                append(p.telegramId)
                                append(")")
                            }
                        }
                    }

                    sb.appendLine("• $childName: $amount ₽")
                    sb.appendLine("  Родители: $parentsText")
                    sb.appendLine()
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = sb.toString()
                )
            }

            command("remind_debtors") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                // Порог можно задать аргументом: /remind_debtors 700
                val argsText = args.joinToString(" ").trim()
                val threshold = if (argsText.isNotEmpty()) {
                    argsText.replace(",", ".").toBigDecimalOrNull() ?: debtThreshold
                } else {
                    debtThreshold
                }

                val allBalances = balanceService.getAllBalances()
                if (allBalances.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Балансов нет, возможно, ещё не настроена основная таблица."
                    )
                    return@command
                }

                // Должники: баланс < 0 и |баланс| >= threshold
                val debtors = allBalances
                    .filter { it.amount < BigDecimal.ZERO }
                    .filter { it.amount.abs() >= threshold }

                if (debtors.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Должников с задолженностью от $threshold ₽ нет. Напоминания никому не отправлены."
                    )
                    return@command
                }

                var totalChildren = 0
                var totalParentsNotified = 0

                debtors.forEach { balance ->
                    val childName = balance.childName
                    val debtAmount = balance.amount.abs()

                    val parents = childrenService.getParentsByChild(childName)
                        .filter { true }

                    if (parents.isEmpty()) {
                        // нет родителей с известным telegramId — пропускаем, но считаем ребёнка
                        totalChildren++
                        return@forEach
                    }

                    totalChildren++

                    val messageText = buildString {
                        appendLine("Напоминание о задолженности по бюджету класса.")
                        appendLine()
                        appendLine("Ребёнок: $childName")
                        appendLine("Задолженность: $debtAmount ₽")
                        appendLine()
                        appendLine("Пожалуйста, погасите долг. Реквизиты можно посмотреть через команду /requisites.")
                    }

                    parents.forEach { parent ->
                        val parentId = parent.telegramId
                        bot.sendMessage(
                            chatId = ChatId.fromId(parentId),
                            text = messageText
                        )
                        totalParentsNotified++
                    }
                }

                val adminReport = buildString {
                    appendLine("Рассылка напоминаний завершена.")
                    appendLine("Порог задолженности: $threshold ₽.")
                    appendLine("Детей-должников: $totalChildren.")
                    appendLine("Отправлено сообщений родителям: $totalParentsNotified.")
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = adminReport
                )
            }

            command("request_access") {
                logUserUsage("command /request_access", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                val child = childrenService.getChildByParent(userId)

                if (child != null) {
                    // Уже есть привязка — просто информируем и выходим,
                    // НИКАКОГО состояния не ставим и запрос админу не шлём.
                    bot.sendMessage(
                        chatId = chatId,
                        text = buildString {
                            appendLine("Ваш Telegram уже привязан к ребёнку: ${child.name}.")
                            appendLine("Если нужно добавить ещё одного ребёнка или изменить данные, обратитесь к администратору.")
                        }
                    )
                    return@command
                }

                // Пользователь не привязан — запускаем сценарий запроса доступа
                stateStore.setState(
                    userId,
                    RequestAccessState(step = RequestAccessStep.WAITING_FOR_MESSAGE)
                )

                bot.sendMessage(
                    chatId = chatId,
                    text = buildString {
                        appendLine("Пожалуйста, в одном сообщении укажите:")
                        appendLine("1) ФИ ребёнка (как в списке).")
                        appendLine("2) Ваши ФИО (как в квитанции/журнале).")
                        appendLine("3) Краткий комментарий, если нужно.")
                        appendLine()
                        appendLine("Пример:")
                        appendLine("\"Иванов Иван, мама Иванова Мария, 5Б, прошу привязать мой Telegram к ребёнку.\"")
                    }
                )
            }

            command("unlink") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                val child = childrenService.getChildByParent(userId)

                if (child == null) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Ваш Telegram сейчас не привязан ни к одному ребёнку."
                    )
                    return@command
                }

                val archived = childrenRepository.archiveMapping(
                    parentId = userId,
                    childName = child.name
                )

                if (childrenService is ChildrenServiceImpl) {
                    childrenService.invalidateCache()
                }

                if (!archived) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Не удалось удалить привязку. Пожалуйста, обратитесь к администратору."
                    )
                    return@command
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = buildString {
                        appendLine("Ваш Telegram отвязан от ребёнка: ${child.name}.")
                        appendLine("Вы больше не будете получать уведомления и видеть баланс по этому ребёнку.")
                        appendLine("При необходимости доступ можно запросить заново через /request_access.")
                    }
                )
            }

            command("add_parent") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                // Ожидаем формат: /add_parent 123456789;<Child>;<ParentName>
                val argsText = args.joinToString(" ").trim()
                if (argsText.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Укажите параметры в формате:\n/add_parent telegramId;Имя ребёнка;Имя родителя"
                    )
                    return@command
                }

                val parts = argsText.split(";").map { it.trim() }
                if (parts.size < 3) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Не получилось разобрать аргументы.\n" +
                                "Ожидается: /add_parent telegramId;Имя ребёнка;Имя родителя"
                    )
                    return@command
                }

                val parentIdStr = parts[0]
                val childName = parts[1]
                val parentName = parts[2]

                val parentId = parentIdStr.toLongOrNull()
                if (parentId == null) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "telegramId должен быть числом. Сейчас: '$parentIdStr'"
                    )
                    return@command
                }

                // Добавляем строку в ListOfChildren
                childrenRepository.addMapping(parentId, childName, parentName)

                // Сбрасываем кэш, чтобы новый родитель сразу виделся
                if (childrenService is ChildrenServiceImpl) {
                    childrenService.invalidateCache()
                }

                // Уведомляем админа
                bot.sendMessage(
                    chatId = chatId,
                    text = "Добавлена привязка:\n" +
                            "ParentId: $parentId\n" +
                            "Child: $childName\n" +
                            "ParentName: $parentName"
                )

                // Пытаемся уведомить родителя
                runCatching {
                    bot.sendMessage(
                        chatId = ChatId.fromId(parentId),
                        text = "Вам открыт доступ к бюджету по ребёнку: $childName.\n" +
                                "Теперь доступны команды: /my_child, /balance, /my_payments, /pay, /requisites."
                    )
                }.onFailure {
                    println("Не удалось отправить сообщение родителю $parentId: ${it.message}")
                }
            }

            command("collection_report") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val tag = args.joinToString(" ").trim()
                if (tag.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Укажите тег/ключ для отчёта.\n" +
                                "Например: /collection_report учебники"
                    )
                    return@command
                }

                val allPayments = paymentService.getAllPayments()
                if (allPayments.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Переводов в таблице пока нет."
                    )
                    return@command
                }

                // Фильтруем по тегу в примечании (note), регистронезависимо
                val filtered = allPayments.filter { payment ->
                    payment.note?.contains(tag, ignoreCase = true) == true
                }

                if (filtered.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "По тегу \"$tag\" переводов не найдено."
                    )
                    return@command
                }

                // Сумма по всем
                val total = filtered.fold(BigDecimal.ZERO) { acc, p -> acc + p.amount }

                // Сумма по каждому ребёнку
                val perChild = filtered
                    .groupBy { it.childName }
                    .mapValues { (_, payments) ->
                        payments.fold(BigDecimal.ZERO) { acc, p -> acc + p.amount }
                    }
                    .toList()
                    .sortedBy { (childName, _) -> childName }

                val sb = StringBuilder()
                sb.appendLine("Отчёт по сбору по тегу: \"$tag\"")
                sb.appendLine()
                sb.appendLine("Всего собрано: $total ₽")
                sb.appendLine()
                sb.appendLine("По детям:")

                perChild.forEach { (childName, sum) ->
                    sb.appendLine("• $childName — $sum ₽")
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = sb.toString()
                )
            }

            command("add_expense") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                stateStore.setState(
                    userId,
                    AddExpenseState(step = AddExpenseStep.WAITING_FOR_DESCRIPTION)
                )

                bot.sendMessage(
                    chatId = chatId,
                    text = "Добавление расхода.\n" +
                            "Сначала отправьте короткое описание расхода (например, \"учебники\", \"подарки на НГ\")."
                )
            }

            command("cancel") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                stateStore.clearState(userId)

                bot.sendMessage(
                    chatId = chatId,
                    text = "Текущий сценарий отменён."
                )
            }

            command("collection_summary") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val tag = args.joinToString(" ").trim()
                if (tag.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Укажите тег/ключ для сводного отчёта.\n" +
                                "Например: /collection_summary учебники"
                    )
                    return@command
                }

                // Доходы (переводы) по тегу
                val allPayments = paymentService.getAllPayments()
                val incomePayments = allPayments.filter { payment ->
                    payment.note?.contains(tag, ignoreCase = true) == true
                }

                val totalIncome = incomePayments.fold(BigDecimal.ZERO) { acc, p -> acc + p.amount }

                // Расходы по тегу
                val allExpenses = expenseService.getAllExpenses()
                val taggedExpenses = allExpenses.filter { expense ->
                    expense.tag.contains(tag, ignoreCase = true)
                }

                val totalExpense = taggedExpenses.fold(BigDecimal.ZERO) { acc, e -> acc + e.totalAmount }

                if (incomePayments.isEmpty() && taggedExpenses.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "По тегу \"$tag\" нет ни переводов, ни расходов."
                    )
                    return@command
                }

                val balance = totalIncome - totalExpense

                val sb = StringBuilder()
                sb.appendLine("Сводный отчёт по тегу: \"$tag\"")
                sb.appendLine()

                sb.appendLine("Доходы (переводы): $totalIncome ₽")
                sb.appendLine("Расходы: $totalExpense ₽")
                sb.appendLine("Итог по тегу: $balance ₽")
                sb.appendLine()

                if (incomePayments.isNotEmpty()) {
                    sb.appendLine("Переводы по детям:")
                    val perChildIncome = incomePayments
                        .groupBy { it.childName }
                        .mapValues { (_, payments) ->
                            payments.fold(BigDecimal.ZERO) { acc, p -> acc + p.amount }
                        }
                        .toList()
                        .sortedBy { (childName, _) -> childName }

                    perChildIncome.forEach { (childName, sum) ->
                        sb.appendLine("• $childName — $sum ₽")
                    }
                    sb.appendLine()
                }

                if (taggedExpenses.isNotEmpty()) {
                    sb.appendLine("Расходы по тегу:")
                    taggedExpenses.forEach { e ->
                        sb.appendLine("- ${e.date} — ${e.description}: ${e.totalAmount} ₽")
                    }
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = sb.toString()
                )
            }

            command("help") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                bot.sendHelpForUser(
                    chatId = chatId,
                    userId = userId,
                    childrenService = childrenService
                )
            }

            command("admin_help") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val sb = StringBuilder()
                sb.appendLine("Справка по админским командам бота бюджета класса.")
                sb.appendLine()
                sb.appendLine("Основные:")
                sb.appendLine("/debtors [порог] — показать детей с задолженностью (баланс < 0 и |баланс| ≥ порог).")
                sb.appendLine("/remind_debtors [порог] — отправить напоминания родителям должников.")
                sb.appendLine("/add_expense — пошагово добавить новый расход (описание, сумма, тег, дата).")
                sb.appendLine("/collection_report <тег> — отчёт по сборам (только приход) по тегу из комментариев переводов.")
                sb.appendLine("/collection_summary <тег> — сводка приход/расход по тегу (переводы vs расходы).")
                sb.appendLine("/pending_transfers — список переводов, ожидающих подтверждения (со строками листа).")

                sb.appendLine()
                sb.appendLine("Управление доступом:")
                sb.appendLine("/add_parent <telegramId>;<Child>;<ParentName> — добавить привязку родитель–ребёнок в лист ListOfChildren.")
                sb.appendLine("/remove_parent <telegramId>;<Child> — отвязать родителя от ребёнка (id переносится в архивный столбец).")
                sb.appendLine("Команда /request_access от родителя присылает вам шаблон /add_parent с его id.")
                sb.appendLine()
                sb.appendLine("Служебные:")
                sb.appendLine("/debug_expenses — показать, какие расходы и теги видит бот (первые 20).")
                sb.appendLine("/cancel — сброс любого текущего сценария (pay, add_expense и др.).")
                sb.appendLine("/class_balance — общий баланс класса по ячейке AL2 (итог по всем детям).")
                sb.appendLine("/confirm_payment <строка> — пометить перевод в указанной строке листа приходов как подтверждённый (колонка статуса = OK).")
                sb.appendLine("/receipt  <строка> — получить кветанцию о переводе (колонка статуса = OK).")

                sb.appendLine()
                sb.appendLine("Параметры по умолчанию:")
                sb.appendLine("- ADMIN_TELEGRAM_ID — ваш Telegram id (из переменных окружения).")
                sb.appendLine("- DEBT_THRESHOLD — базовый порог задолженности, используется в /debtors и /remind_debtors.")
                sb.appendLine()
                sb.appendLine("Параметры Google Sheets настраиваются через SheetsConfig:")
                sb.appendLine("- childrenRange — лист ListOfChildren (привязки).")
                sb.appendLine("- balancesRange — основной лист с балансами (столбец AL).")
                sb.appendLine("- incomeRange — лист с приходами (ответы на форму).")
                sb.appendLine("- expensesSheetName и expensesStartColumnIndex — лист и стартовый столбец расходов.")


                bot.sendMessage(
                    chatId = chatId,
                    text = sb.toString()
                )
            }

            command("class_balance") {
                logUserUsage("command /class_balance", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val total = balanceService.getTotalClassBalance()

                if (total == null) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Не удалось получить общий баланс класса (ячейка AL2 пуста или не распознана как число)."
                    )
                    return@command
                }

                val text = when {
                    total > BigDecimal.ZERO ->
                        "Общий баланс класса: +$total ₽ (суммарная переплата)."

                    total < BigDecimal.ZERO ->
                        "Общий баланс класса: $total ₽ (суммарная задолженность)."

                    else ->
                        "Общий баланс класса: 0 ₽."
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = text
                )
            }

            command("confirm_payment") {
                logUserUsage("command /confirm_payment", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val argsText = args.joinToString(" ").trim()
                if (argsText.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Укажите номер строки листа приходов.\n" +
                                "Например: /confirm_payment 15"
                    )
                    return@command
                }

                val rowNumber = argsText.toIntOrNull()
                if (rowNumber == null || rowNumber < 2) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Номер строки должен быть числом ≥ 2 (1-я строка — заголовок). Сейчас: '$argsText'."
                    )
                    return@command
                }

                paymentsRepository.setPaymentConfirmed(rowNumber, true)

                // Попробуем найти сам перевод по номеру строки
                val allPayments = paymentService.getAllPayments()
                val payment = allPayments.firstOrNull { it.sheetRowNumber == rowNumber }

                if (payment == null) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Статус в строке $rowNumber установлен в OK, но перевод по этой строке не найден в кэше."
                    )
                    return@command
                }

                // Уведомление администратору
                bot.sendMessage(
                    chatId = chatId,
                    text = buildString {
                        appendLine("Перевод в строке $rowNumber помечен как подтверждён.")
                        appendLine("Ребёнок: ${payment.childName}")
                        appendLine("От: ${payment.parentName}")
                        appendLine("Сумма: ${payment.amount} ₽")
                        payment.note?.takeIf { it.isNotBlank() }?.let {
                            appendLine("Комментарий: $it")
                        }
                    }
                )

                // Уведомление родителю(ям)
                val parentsForChild = childrenService.getParentsByChild(payment.childName)
                val exactParents = parentsForChild.filter { it.name == payment.parentName }

                val targets = exactParents.ifEmpty { parentsForChild }

                val parentMessage = buildString {
                    appendLine("Ваш перевод подтверждён.")
                    appendLine("Ребёнок: ${payment.childName}")
                    appendLine("Сумма: ${payment.amount} ₽")
                    payment.note?.takeIf { it.isNotBlank() }?.let {
                        appendLine("Комментарий: $it")
                    }
                }

                targets.forEach { parent ->
                    val tgId = parent.telegramId
                    runCatching {
                        bot.sendMessage(
                            chatId = ChatId.fromId(tgId),
                            text = parentMessage
                        )
                    }.onFailure {
                        println("Не удалось уведомить родителя ${parent.name} (id=$tgId) о подтверждении перевода: ${it.message}")
                    }
                }
            }

            command("pending_transfers") {
                logUserUsage("command /pending_transfers", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val allPayments = paymentService.getAllPayments()
                val pending = allPayments.filter { !it.confirmed }

                if (pending.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Нет переводов, ожидающих подтверждения."
                    )
                    return@command
                }

                val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
                    .withZone(ZoneId.systemDefault())

                val sb = StringBuilder()
                sb.appendLine("Переводы, ожидающие подтверждения:")
                sb.appendLine()

                pending.take(30).forEach { p ->
                    val dateText = formatter.format(p.timestamp)
                    val notePart = if (!p.note.isNullOrBlank()) " — ${p.note}" else ""
                    sb.appendLine("Строка ${p.sheetRowNumber}: $dateText — ${p.amount} ₽ — ${p.childName} / ${p.parentName}$notePart")
                }

                if (pending.size > 30) {
                    sb.appendLine()
                    sb.appendLine("Показаны первые 30 из ${pending.size} переводов.")
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = sb.toString()
                )
            }

            command("receipt") {
                logUserUsage("command /receipt", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val argsText = args.joinToString(" ").trim()
                if (argsText.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Укажите номер строки листа приходов, для которой хотите посмотреть квитанцию.\n" +
                                "Например: /receipt 17"
                    )
                    return@command
                }

                val rowNumber = argsText.toIntOrNull()
                if (rowNumber == null || rowNumber < 2) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Номер строки должен быть числом ≥ 2 (1-я строка — заголовок). Сейчас: '$argsText'."
                    )
                    return@command
                }

                val payments = paymentService.getAllPayments()
                val payment = payments.firstOrNull { it.sheetRowNumber == rowNumber }

                if (payment == null) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Перевод в строке $rowNumber не найден."
                    )
                    return@command
                }

                val link = payment.receiptLink
                if (link.isNullOrBlank()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Для перевода в строке $rowNumber квитанция не прикреплена."
                    )
                    return@command
                }

                val (type, fileId) = parseReceipt(link)

                // Сопроводительный текст
                val caption = buildString {
                    appendLine("Квитанция по переводу (строка $rowNumber).")
                    appendLine("Ребёнок: ${payment.childName}")
                    appendLine("От: ${payment.parentName}")
                    appendLine("Сумма: ${payment.amount} ₽")
                    payment.note?.takeIf { it.isNotBlank() }?.let {
                        appendLine("Комментарий: $it")
                    }
                }

                when (type) {
                    "photo" -> {}
                    else -> {
                        bot.sendDocument(
                            chatId = chatId,
                            document = TelegramFile.ByFileId(fileId),
                            caption = caption
                        )
                    }
                }
            }

            command("remove_parent") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                // Формат: /remove_parent telegramId;Имя ребёнка
                val argsText = args.joinToString(" ").trim()
                if (argsText.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Укажите параметры в формате:\n" +
                                "/remove_parent telegramId;Имя ребёнка"
                    )
                    return@command
                }

                val parts = argsText.split(";").map { it.trim() }
                if (parts.size < 2) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Не получилось разобрать аргументы.\n" +
                                "Ожидается: /remove_parent telegramId;Имя ребёнка"
                    )
                    return@command
                }

                val parentIdStr = parts[0]
                val childName = parts[1]

                val parentId = parentIdStr.toLongOrNull()
                if (parentId == null) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "telegramId должен быть числом. Сейчас: '$parentIdStr'"
                    )
                    return@command
                }

                val archived = childrenRepository.archiveMapping(parentId, childName)

                // Чтобы новый состав родитель–ребёнок сразу подхватился
                if (childrenService is ChildrenServiceImpl) {
                    childrenService.invalidateCache()
                }

                if (!archived) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Привязка с Telegram id $parentId и ребёнком '$childName' не найдена.\n" +
                                "Проверьте правильность данных."
                    )
                    return@command
                }

                bot.sendMessage(
                    chatId = chatId,
                    text = buildString {
                        appendLine("Привязка родителя к ребёнку удалена.")
                        appendLine("ParentId: $parentId")
                        appendLine("Ребёнок: $childName")
                        appendLine()
                        appendLine("Id перенесён в архивный столбец листа ListOfChildren.")
                    }
                )

                // По желанию — уведомить самого родителя
                runCatching {
                    bot.sendMessage(
                        chatId = ChatId.fromId(parentId),
                        text = "Ваш доступ к бюджету по ребёнку '$childName' был отключён администратором.\n" +
                                "Если это ошибка, свяжитесь с администратором."
                    )
                }.onFailure {
                    println("Не удалось отправить уведомление об отключении родителю $parentId: ${it.message}")
                }
            }



            command("debug_expenses") {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@command

                if (!isAdmin(userId, adminTelegramId)) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Команда доступна только администратору."
                    )
                    return@command
                }

                val expenses = expenseService.getAllExpenses()

                if (expenses.isEmpty()) {
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Расходы не найдены (бот не видит ни одного столбца с описанием)."
                    )
                    return@command
                }

                val sb = StringBuilder()
                sb.appendLine("Отладка расходов (первые 20):")
                sb.appendLine()

                expenses.take(20).forEach { e ->
                    sb.appendLine("Колонка: ${e.columnIndex}")
                    sb.appendLine("Описание: ${e.description}")
                    sb.appendLine("Сумма: ${e.totalAmount}")
                    sb.appendLine("Дата: ${e.date}")
                    sb.appendLine("Тег: '${e.tag}'")
                    sb.appendLine()
                }

                sb.appendLine("Всего расходов: ${expenses.size}")

                bot.sendMessage(
                    chatId = chatId,
                    text = sb.toString()
                )
            }

            text {
                logUserUsage("text", message, childrenRepository)
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@text
                val messageText = message.text ?: return@text
                val trimmed = messageText.trim()
                val normalized = trimmed.lowercase()

                // 1. Глобальная обработка кнопок / коротких команд на русском
                when (normalized) {
                    "отмена" -> {
                        stateStore.clearState(userId)
                        bot.sendMessage(
                            chatId = chatId,
                            text = "Текущий ввод отменён.",
                            replyMarkup = parentKeyboard()
                        )
                        return@text
                    }

                    "баланс" -> run {
                        stateStore.clearState(userId)

                        bot.sendBalanceForUser(
                            chatId = chatId,
                            userId = userId,
                            childrenService = childrenService,
                            balanceService = balanceService,
                            withKeyboard = true
                        )
                        return@text
                    }

                    "мои переводы", "мои платежи" -> run {
                        stateStore.clearState(userId)

                        bot.sendPaymentsForUser(
                            chatId = chatId,
                            userId = userId,
                            childrenService = childrenService,
                            paymentService = paymentService,
                            withKeyboard = true
                        )
                        return@text
                    }

                    "сообщить о переводе" -> run {
                        stateStore.clearState(userId)

                        val child = childrenService.getChildByParent(userId)
                        val parent = childrenService.getParentByTelegramId(userId)

                        if (child == null || parent == null) {
                            bot.sendMessage(
                                chatId = chatId,
                                text = "Ваш Telegram ещё не привязан к ученику.",
                                replyMarkup = parentKeyboard()
                            )
                            return@text
                        }

                        stateStore.setState(
                            userId,
                            PayState(
                                step = PayStep.WAITING_FOR_AMOUNT
                            )
                        )

                        bot.sendMessage(
                            chatId = chatId,
                            text = buildString {
                                appendLine("Сообщите о переводе.")
                                appendLine("Введите сумму в рублях (например, 1500 или 100).")
                            }
                        )
                        return@text
                    }

                    "реквизиты" -> run {
                        stateStore.clearState(userId)

                        bot.sendRequisitesForUser(
                            chatId = chatId,
                            userId = userId,
                            childrenService = childrenService,
                            paymentPhone = paymentPhone,
                            paymentAccount = paymentAccount,
//                            paymentQrText = paymentQrText,
                            withKeyboard = true
                        )
                        return@text
                    }

                    "помощь" -> run {
                        bot.sendHelpForUser(
                            chatId = chatId,
                            userId = userId,
                            childrenService = childrenService
                        )
                        return@text
                    }
                }

                // 2. Команды со слэшем не трогаем — они идут через отдельные command
                if (messageText.startsWith("/")) return@text

                // 3. Старая логика отмены через текст
                if (normalized == "cancel") {
                    stateStore.clearState(userId)
                    bot.sendMessage(
                        chatId = chatId,
                        text = "Текущий ввод отменён.",
                        replyMarkup = parentKeyboard()
                    )
                    return@text
                }

                val state = stateStore.getState(userId) ?: return@text

                when (state) {

                    is PayState -> {
                        val child = childrenService.getChildByParent(userId)
                        val parent = childrenService.getParentByTelegramId(userId)

                        if (child == null || parent == null) {
                            stateStore.clearState(userId)
                            bot.sendMessage(
                                chatId = chatId,
                                text = "Ваш Telegram ещё не привязан к ученику."
                            )
                            return@text
                        }

                        when (state.step) {

                            PayStep.WAITING_FOR_AMOUNT -> {
                                val raw = messageText.replace(",", ".").trim()

                                val amount = raw.toBigDecimalOrNull()
                                if (amount == null || amount <= BigDecimal.ZERO) {
                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Не могу разобрать сумму. Введите положительное число, например 1500 или 100."
                                    )
                                    return@text
                                }

                                stateStore.setState(
                                    userId,
                                    state.copy(
                                        step = PayStep.WAITING_FOR_DESTINATION,
                                        amount = amount
                                    )
                                )

                                bot.sendMessage(
                                    chatId = chatId,
                                    text = buildString {
                                        appendLine("Сумма: $amount ₽.")
                                        appendLine()
                                        appendLine("Куда был сделан перевод?")
                                        appendLine("1 — на номер телефона в Сбербанк")
                                        appendLine("2 — на счёт в Сбербанк")
                                        appendLine()
                                        appendLine("Ответьте числом 1 или 2.")
                                    }
                                )
                            }

                            PayStep.WAITING_FOR_DESTINATION -> {
                                val dest = when (messageText.trim()) {
                                    "1" -> DestinationType.PHONE
                                    "2" -> DestinationType.ACCOUNT
                                    else -> {
                                        bot.sendMessage(
                                            chatId = chatId,
                                            text = "Не понял выбор. Введите 1 — перевод по номеру телефона, 2 — на счёт."
                                        )
                                        return@text
                                    }
                                }

                                stateStore.setState(
                                    userId,
                                    state.copy(
                                        step = PayStep.WAITING_FOR_RECEIPT_DECISION,
                                        destinationRaw = dest.name
                                    )
                                )

                                bot.sendMessage(
                                    chatId = chatId,
                                    text = buildString {
                                        appendLine("Принято: перевод ${if (dest == DestinationType.PHONE) "по номеру телефона" else "на счёт"} в Сбербанк.")
                                        appendLine()
                                        appendLine("Хотите приложить квитанцию о переводе?")
                                        appendLine("Отправьте «да» — чтобы загрузить файл pdf,")
                                        appendLine("или «-» — чтобы пропустить этот шаг.")
                                    }
                                )
                            }

                            PayStep.WAITING_FOR_RECEIPT_DECISION -> {
                                val l = messageText.trim().lowercase()
                                when (l) {
                                    "-", "нет", "ne", "no" -> {
                                        // без квитанции — сразу к комментарию
                                        stateStore.setState(
                                            userId,
                                            state.copy(
                                                step = PayStep.WAITING_FOR_NOTE,
                                                receiptLink = null
                                            )
                                        )

                                        bot.sendMessage(
                                            chatId = chatId,
                                            text = "Теперь отправьте комментарий к переводу (например, \"учебники\"),\n" +
                                                    "или отправьте '-' если без комментария."
                                        )
                                    }

                                    "да", "aga", "yes" -> {
                                        // ждём файл
                                        stateStore.setState(
                                            userId,
                                            state.copy(
                                                step = PayStep.WAITING_FOR_RECEIPT_FILE
                                            )
                                        )

                                        bot.sendMessage(
                                            chatId = chatId,
                                            text = "Пришлите квитанцию одним файлом (pdf как документ или фото).\n" +
                                                    "Если передумали — отправьте '-' обычным сообщением, чтобы пропустить."
                                        )
                                    }

                                    else -> {
                                        bot.sendMessage(
                                            chatId = chatId,
                                            text = "Ответ не распознан. Напишите «да» чтобы приложить квитанцию или «-» чтобы пропустить."
                                        )
                                    }
                                }
                            }

                            PayStep.WAITING_FOR_RECEIPT_FILE -> {
                                val trimmed = messageText.trim()
                                if (trimmed == "-") {
                                    // пропускаем квитанцию
                                    stateStore.setState(
                                        userId,
                                        state.copy(
                                            step = PayStep.WAITING_FOR_NOTE,
                                            receiptLink = null
                                        )
                                    )

                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Квитанция пропущена.\n" +
                                                "Теперь отправьте комментарий к переводу (например, \"учебники\"),\n" +
                                                "или '-' если без комментария."
                                    )
                                } else {
                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Похоже, вы отправили текст. Пришлите квитанцию как файл (pdf) или фото, либо '-' чтобы пропустить."
                                    )
                                }
                            }

                            PayStep.WAITING_FOR_NOTE -> {
                                val amount = state.amount
                                if (amount == null) {
                                    stateStore.clearState(userId)
                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Что-то пошло не так со сценарием перевода. Попробуйте ещё раз с /pay."
                                    )
                                    return@text
                                }

                                val destination = state.destinationRaw
                                    ?.let { runCatching { DestinationType.valueOf(it) }.getOrNull() }
                                    ?: DestinationType.OTHER

                                val noteText = messageText.trim()
                                val finalNote = if (noteText == "-" || noteText.isEmpty()) null else noteText

                                val rowNumber = paymentService.registerPayment(
                                    parent = parent,
                                    child = child,
                                    amount = amount,
                                    destination = destination,
                                    receiptLink = state.receiptLink,
                                    note = finalNote
                                )

                                stateStore.clearState(userId)

                                // Сообщение родителю
                                bot.sendMessage(
                                    chatId = chatId,
                                    text = buildString {
                                        appendLine("Перевод зарегистрирован.")
                                        appendLine("Ребёнок: ${child.name}")
                                        appendLine("Сумма: $amount ₽")
                                        appendLine("Куда: ${if (destination == DestinationType.PHONE) "по номеру телефона в Сбербанк" else if (destination == DestinationType.ACCOUNT) "на счёт в Сбербанк" else destination.name}")
                                        if (!finalNote.isNullOrBlank()) {
                                            appendLine("Комментарий: $finalNote")
                                        }
                                        if (state.receiptLink != null) {
                                            appendLine("Квитанция приложена.")
                                        }
                                        appendLine("Ожидает подтверждения.")
                                    }
                                )

                                // Оповещение админа
                                runCatching {
                                    val notePart = if (!finalNote.isNullOrBlank()) " — $finalNote" else ""
                                    bot.sendMessage(
                                        chatId = ChatId.fromId(adminTelegramId),
                                        text = buildString {
                                            appendLine("Новый перевод.")
                                            appendLine("Строка листа приходов: $rowNumber")
                                            appendLine("Ребёнок: ${child.name}")
                                            appendLine("От: ${parent.name}")
                                            appendLine("Сумма: $amount ₽$notePart")
                                            appendLine("Куда: ${if (destination == DestinationType.PHONE) "по номеру телефона в Сбербанк" else if (destination == DestinationType.ACCOUNT) "на счёт в Сбербанк" else destination.name}")
                                            if (state.receiptLink != null) {
                                                appendLine("Квитанция: есть (file_id хранится в таблице).")
                                            }
                                            appendLine()
                                            appendLine("Для подтверждения перевода:")
                                            appendLine("/confirm_payment $rowNumber")
                                        }
                                    )
                                }.onFailure {
                                    println("Не удалось отправить уведомление админу о новом переводе: ${it.message}")
                                }
                            }
                        }
                    }

                    is RequestAccessState -> {
                        val messageText = messageText.trim()
                        if (messageText.isEmpty()) {
                            bot.sendMessage(
                                chatId = chatId,
                                text = "Сообщение пустое. Пожалуйста, опишите запрос или отмените командой /start."
                            )
                            return@text
                        }

                        stateStore.clearState(userId)

                        val from = message.from
                        val username = from?.username?.let { "@$it" } ?: "(username отсутствует)"
                        val fullName = listOfNotNull(from?.firstName, from?.lastName)
                            .joinToString(" ")
                            .ifEmpty { "(имя не указано)" }

                        val adminText = buildString {
                            appendLine("Новый запрос доступа к ребёнку.")
                            appendLine()
                            appendLine("От:")
                            appendLine("Telegram id: $userId")
                            appendLine("Имя: $fullName")
                            appendLine("Username: $username")
                            appendLine()
                            appendLine("Текст запроса:")
                            appendLine(messageText)
                            appendLine()
                            appendLine("Для добавления привязки используйте команду:")
                            appendLine("/add_parent $userId;<Child>;<ParentName>")
                        }

                        bot.sendMessage(
                            chatId = ChatId.fromId(adminTelegramId),
                            text = adminText
                        )

                        bot.sendMessage(
                            chatId = chatId,
                            text = "Ваш запрос отправлен администратору. После обработки вам придёт уведомление."
                        )
                    }

                    is AddExpenseState -> {
                        if (!isAdmin(userId, adminTelegramId)) {
                            stateStore.clearState(userId)
                            bot.sendMessage(
                                chatId = chatId,
                                text = "Сценарий добавления расходов доступен только администратору."
                            )
                            return@text
                        }

                        when (state.step) {

                            AddExpenseStep.WAITING_FOR_DESCRIPTION -> {
                                val description = messageText.trim()
                                if (description.isEmpty()) {
                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Описание пустое. Пожалуйста, отправьте краткое описание расхода."
                                    )
                                    return@text
                                }

                                stateStore.setState(
                                    userId,
                                    state.copy(
                                        step = AddExpenseStep.WAITING_FOR_AMOUNT,
                                        description = description
                                    )
                                )

                                bot.sendMessage(
                                    chatId = chatId,
                                    text = "Описание: $description\n" +
                                            "Теперь отправьте общую сумму расхода в рублях (например, 3000 или 50)."
                                )
                            }

                            AddExpenseStep.WAITING_FOR_AMOUNT -> {
                                val raw = messageText.replace(",", ".").trim()
                                val amount = raw.toBigDecimalOrNull()

                                if (amount == null || amount <= BigDecimal.ZERO) {
                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Не могу разобрать сумму. Введите положительное число."
                                    )
                                    return@text
                                }

                                stateStore.setState(
                                    userId,
                                    state.copy(
                                        step = AddExpenseStep.WAITING_FOR_TAG,
                                        totalAmount = amount
                                    )
                                )

                                bot.sendMessage(
                                    chatId = chatId,
                                    text = "Сумма: $amount ₽.\n" +
                                            "Теперь отправьте тег для расхода (например, \"учебники\", \"подарок_НГ\").\n" +
                                            "Этот тег будет использоваться в отчётах. Если без тега — отправьте '-'."
                                )
                            }

                            AddExpenseStep.WAITING_FOR_TAG -> {
                                val amount = state.totalAmount
                                val description = state.description

                                if (amount == null || description.isNullOrEmpty()) {
                                    stateStore.clearState(userId)
                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Что-то пошло не так со сценарием расхода. Начните заново с /add_expense."
                                    )
                                    return@text
                                }

                                val tagRaw = messageText.trim()
                                val tag = if (tagRaw == "-" || tagRaw.isEmpty()) "" else tagRaw

                                stateStore.setState(
                                    userId,
                                    state.copy(
                                        step = AddExpenseStep.WAITING_FOR_DATE,
                                        tag = tag
                                    )
                                )

                                bot.sendMessage(
                                    chatId = chatId,
                                    text = "Дата расхода.\n" +
                                            "Отправьте дату в формате dd.MM.yyyy (например, 05.09.2025),\n" +
                                            "или отправьте '-' для использования сегодняшней даты."
                                )
                            }

                            AddExpenseStep.WAITING_FOR_DATE -> {
                                val amount = state.totalAmount
                                val description = state.description
                                val tag = state.tag ?: ""

                                if (amount == null || description.isNullOrEmpty()) {
                                    stateStore.clearState(userId)
                                    bot.sendMessage(
                                        chatId = chatId,
                                        text = "Что-то пошло не так со сценарием расхода. Начните заново с /add_expense."
                                    )
                                    return@text
                                }

                                val raw = messageText.trim()
                                val date = if (raw == "-" || raw.isEmpty()) {
                                    LocalDate.now()
                                } else {
                                    runCatching {
                                        LocalDate.parse(raw, DateTimeFormatter.ofPattern("dd.MM.yyyy"))
                                    }.getOrElse {
                                        bot.sendMessage(
                                            chatId = chatId,
                                            text = "Не удалось разобрать дату. Использую сегодняшнюю."
                                        )
                                        LocalDate.now()
                                    }
                                }

                                val expense = expenseService.addExpense(
                                    description = description,
                                    totalAmount = amount,
                                    date = date,
                                    tag = tag
                                )

                                stateStore.clearState(userId)

                                bot.sendMessage(
                                    chatId = chatId,
                                    text = buildString {
                                        appendLine("Расход добавлен.")
                                        appendLine("Описание: ${expense.description}")
                                        appendLine("Сумма: ${expense.totalAmount} ₽")
                                        appendLine("Дата: ${expense.date}")
                                        if (expense.tag.isNotBlank()) {
                                            appendLine("Тег: ${expense.tag}")
                                        }
                                    }
                                )
                            }

                        }
                    }

                }
            }

            document {
                val chatId = ChatId.fromId(message.chat.id)
                val userId = message.from?.id ?: return@document

                val state = stateStore.getState(userId)
                if (state is PayState &&
                    state.step == PayStep.WAITING_FOR_RECEIPT_FILE
                ) {
                    val doc = message.document ?: return@document
                    val fileId = doc.fileId  // это то, что будем хранить в таблице

                    val newState = state.copy(
                        step = PayStep.WAITING_FOR_NOTE,
                        receiptLink = "doc:$fileId"
                    )
                    stateStore.setState(userId, newState)

                    bot.sendMessage(
                        chatId = chatId,
                        text = "Квитанция (файл) получена.\nТеперь отправьте комментарий к переводу (например, \"учебники\"),\nили '-' если без комментария."
                    )
                }
            }

//            photo {
//                val chatId = ChatId.fromId(message.chat.id)
//                val userId = message.from?.id ?: return@photo
//
//                val state = stateStore.getState(userId)
//                if (state is ConversationState.PayState &&
//                    state.step == ConversationState.PayStep.WAITING_FOR_RECEIPT_FILE
//                ) {
//                    val sizes = message.photo
//                    val best = sizes?.maxByOrNull { it.fileSize ?: 0 } ?: return@photo
//                    val fileId = best.fileId
//
//                    val newState = state.copy(
//                        step = ConversationState.PayStep.WAITING_FOR_NOTE,
//                        receiptLink = fileId
//                    )
//                    stateStore.setState(userId, newState)
//
//                    bot.sendMessage(
//                        chatId = chatId,
//                        text = "Квитанция (фото) получена.\nТеперь отправьте комментарий к переводу (например, \"учебники\"),\nили '-' если без комментария."
//                    )
//                }
//            }

        }
    }

    bot.startPolling()
}

private fun isAdmin(userId: Long?, adminId: Long): Boolean =
    userId != null && userId == adminId

private fun parseReceipt(link: String): Pair<String, String> {
    // возвращаем (type, fileId)
    return when {
        link.startsWith("doc:") -> "doc" to link.removePrefix("doc:")
        link.startsWith("photo:") -> "photo" to link.removePrefix("photo:")
        else -> "doc" to link   // старый формат: просто fileId, считаем документом
    }
}

private fun parentKeyboard(): KeyboardReplyMarkup {
    return KeyboardReplyMarkup(
        keyboard = listOf(
            listOf(
                KeyboardButton(text = "Баланс"),
                KeyboardButton(text = "Мои переводы")
            ),
            listOf(
                KeyboardButton(text = "Сообщить о переводе")
            ),
            listOf(
                KeyboardButton(text = "Реквизиты"),
                KeyboardButton(text = "Помощь")
            ),
            listOf(
                KeyboardButton(text = "Отмена")
            )
        ),
        resizeKeyboard = true,
        oneTimeKeyboard = false
    )
}

private fun Bot.sendBalanceForUser(
    chatId: ChatId,
    userId: Long,
    childrenService: ChildrenService,
    balanceService: BalanceService,
    withKeyboard: Boolean
) {
    val child = childrenService.getChildByParent(userId)

    if (child == null) {
        sendMessage(
            chatId = chatId,
            text = "Ваш Telegram ещё не привязан к ученику.",
            replyMarkup = if (withKeyboard) parentKeyboard() else null
        )
        return
    }

    val balance = balanceService.getBalanceForChild(child)

    if (balance == null) {
        sendMessage(
            chatId = chatId,
            text = "Для ребёнка ${child.name} пока нет данных по балансу.",
            replyMarkup = if (withKeyboard) parentKeyboard() else null
        )
        return
    }

    val amount = balance.amount
    val textResp = when {
        amount > BigDecimal.ZERO ->
            "Текущий баланс по ребёнку ${child.name}: +$amount ₽."

        amount < BigDecimal.ZERO ->
            "Текущий баланс по ребёнку ${child.name}: $amount ₽ (задолженность)."

        else ->
            "Текущий баланс по ребёнку ${child.name}: 0 ₽."
    }

    sendMessage(
        chatId = chatId,
        text = textResp,
        replyMarkup = if (withKeyboard) parentKeyboard() else null
    )
}

private fun Bot.sendPaymentsForUser(
    chatId: ChatId,
    userId: Long,
    childrenService: ChildrenService,
    paymentService: PaymentService,
    withKeyboard: Boolean
) {
    val child = childrenService.getChildByParent(userId)
    val parent = childrenService.getParentByTelegramId(userId)

    if (child == null || parent == null) {
        sendMessage(
            chatId = chatId,
            text = "Ваш Telegram ещё не привязан к ученику.",
            replyMarkup = if (withKeyboard) parentKeyboard() else null
        )
        return
    }

    val payments = paymentService.getPaymentsForParent(parent, child)

    if (payments.isEmpty()) {
        sendMessage(
            chatId = chatId,
            text = "Для ребёнка ${child.name} пока нет зарегистрированных переводов.",
            replyMarkup = if (withKeyboard) parentKeyboard() else null
        )
        return
    }

    val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    val sb = StringBuilder()
    sb.appendLine("Переводы по ребёнку ${child.name}:")

    payments.forEach { p ->
        val notePart = if (!p.note.isNullOrBlank()) " — ${p.note}" else ""
        val statusPart = if (p.confirmed) " (подтверждён)" else " (ожидает подтверждения)"
        val dateText = formatter.format(p.timestamp)
        sb.appendLine("$dateText — ${p.amount} ₽ — ${p.parentName}$notePart$statusPart")
    }

    val total = payments.fold(BigDecimal.ZERO) { acc, p -> acc + p.amount }
    sb.appendLine()
    sb.appendLine("Всего внесено: $total ₽.")

    sendMessage(
        chatId = chatId,
        text = sb.toString(),
        replyMarkup = if (withKeyboard) parentKeyboard() else null
    )
}

private fun Bot.sendRequisitesForUser(
    chatId: ChatId,
    userId: Long,
    childrenService: ChildrenService,
    paymentPhone: String,
    paymentAccount: String,
//    paymentQrText: String,
    withKeyboard: Boolean
) {
    val child = childrenService.getChildByParent(userId)

    if (child == null) {
        sendMessage(
            chatId = chatId,
            text = buildString {
                appendLine("Ваш Telegram ещё не привязан к ученику.")
                appendLine("Чтобы получить реквизиты, сначала запросите доступ через /request_access,")
                appendLine("после чего администратор привяжет ваш аккаунт к ребёнку.")
            },
            replyMarkup = if (withKeyboard) parentKeyboard() else null
        )
        return
    }

    val sb = StringBuilder()
    sb.appendLine("Реквизиты для перевода в бюджет класса:")

    if (paymentPhone.isNotBlank()) {
        sb.appendLine()
        sb.appendLine("По номеру телефона (Сбербанк):")
        sb.appendLine(paymentPhone)
    }

    if (paymentAccount.isNotBlank()) {
        sb.appendLine()
        sb.appendLine("На счёт / карту (Сбербанк):")
        sb.appendLine(paymentAccount)
    }

    if (paymentPhone.isBlank() && paymentAccount.isBlank()) {
        sb.appendLine()
        sb.appendLine("Реквизиты не настроены. Обратитесь к администратору.")
    }

    sb.appendLine()
    sb.appendLine("После перевода, пожалуйста, сообщите через команду /pay.")

    // Сначала текст
    sendMessage(
        chatId = chatId,
        text = sb.toString(),
        replyMarkup = if (withKeyboard) parentKeyboard() else null
    )

    // Затем QR (если задан)
//    if (paymentQrText.isNotBlank()) {
//        val qrFile = generateQrPng(paymentQrText)
//        try {
//            sendPhoto(
//                chatId = chatId,
//                photo = TelegramFile.ByFile(qrFile),
//                caption = "QR-код для перевода по реквизитам (не во всех банках QR обрабатывает).\n" +
//                        "Отсканируйте его в приложении банка, чтобы реквизиты подставились автоматически."
//            )
//        } finally {
//            qrFile.delete()
//        }
//    }
}

private fun Bot.sendHelpForUser(
    chatId: ChatId,
    userId: Long,
    childrenService: ChildrenService
) {
    val child = childrenService.getChildByParent(userId)
    val isLinked = child != null

    val sb = StringBuilder()

    sb.appendLine("Справка по боту бюджета класса.")
    sb.appendLine()

    if (!isLinked) {
        sb.appendLine("Ваш Telegram ещё не привязан к ученику.")
        sb.appendLine("Чтобы запросить доступ, используйте команду /request_access и следуйте указаниям.")
        sb.appendLine()
    } else {
        sb.appendLine("Вы привязаны к ребёнку: ${child.name}.")
        sb.appendLine()
    }

    sb.appendLine("Доступные команды для родителей:")
    sb.appendLine("/start — краткая информация и проверка привязки.")
    sb.appendLine("/my_child — показать, за каким ребёнком вы закреплены.")
    sb.appendLine("/balance — текущий баланс по ребёнку.")
    sb.appendLine("/my_payments — все переводы по ребёнку и общая сумма.")
    sb.appendLine("/pay — сообщить о переводе (сумма, направление, квитанция, комментарий).")
    sb.appendLine("/requisites — номер телефона и реквизиты для перевода.")
    sb.appendLine("/request_access — запросить привязку к ребёнку.")
    sb.appendLine("/unlink — отвязать ваш Telegram от ребёнка.")
    sb.appendLine("/cancel — отменить текущий сценарий.")
    sb.appendLine()
    sb.appendLine("На клавиатуре под строкой ввода вы найдёте основные команды.")

    sendMessage(
        chatId = chatId,
        text = sb.toString(),
        replyMarkup = parentKeyboard()
    )
}

private fun Bot.sendStartForUser(
    chatId: ChatId,
    userId: Long,
    childrenService: ChildrenService
) {
    val child = childrenService.getChildByParent(userId)

    if (child == null) {
        sendMessage(
            chatId = chatId,
            text = buildString {
                appendLine("Ваш Telegram ещё не привязан к ученику.")
                appendLine("Используйте /request_access, чтобы отправить запрос администратору.")
                appendLine("Полный список команд — /help.")
            },
            replyMarkup = parentKeyboard()
        )
    } else {
        sendMessage(
            chatId = chatId,
            text = buildString {
                appendLine("Вы закреплены за ребёнком: ${child.name}.")
                appendLine("Основные команды вынесены на клавиатуру.")
                appendLine("Полный список — /help.")
            },
            replyMarkup = parentKeyboard()
        )
    }
}

private fun Bot.sendMyChildForUser(
    chatId: ChatId,
    userId: Long,
    childrenService: ChildrenService,
    withKeyboard: Boolean
) {
    val child = childrenService.getChildByParent(userId)

    if (child == null) {
        sendMessage(
            chatId = chatId,
            text = "Ваш Telegram ещё не привязан к ученику.",
            replyMarkup = if (withKeyboard) parentKeyboard() else null
        )
    } else {
        sendMessage(
            chatId = chatId,
            text = "Вы закреплены за ребёнком: ${child.name}.",
            replyMarkup = if (withKeyboard) parentKeyboard() else null
        )
    }
}
