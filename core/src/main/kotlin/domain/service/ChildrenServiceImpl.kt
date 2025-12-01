package domain.service

import domain.model.Child
import domain.model.Parent
import sheets.ChildrenRepository

class ChildrenServiceImpl(
    private val childrenRepository: ChildrenRepository
) : ChildrenService {

    // Кэшируем результаты, чтобы не ходить в Sheets при каждом вызове.
    // На первых порах можно обойтись без сложного кеширования.
    @Volatile
    private var cache: List<Pair<Parent, Child>>? = null

    private fun loadMappings(): List<Pair<Parent, Child>> {
        val cached = cache
        if (cached != null) return cached

        val fromRepo = childrenRepository.getAllMappings()
        val mapped = fromRepo.map { (parentId, childName, parentName) ->
            val parent = Parent(
                telegramId = parentId,
                username = null,         // username мы знаем только из Telegram, не из таблицы
                name = parentName
            )
            val child = Child(
                key = childName,
                name = childName
            )
            parent to child
        }

        cache = mapped
        return mapped
    }

    override fun getChildByParent(telegramId: Long): Child? {
        return loadMappings()
            .firstOrNull { (parent, _) -> parent.telegramId == telegramId }
            ?.second
    }

    override fun getParentsByChild(childName: String): List<Parent> {
        return loadMappings()
            .filter { (_, child) -> child.name == childName }
            .map { (parent, _) -> parent }
    }

    override fun getAllParentChildMappings(): List<Pair<Parent, Child>> {
        return loadMappings()
    }

    override fun getParentByTelegramId(telegramId: Long): Parent? {
        return loadMappings()
            .firstOrNull { (parent, _) -> parent.telegramId == telegramId }
            ?.first
    }

    fun invalidateCache() {
        cache = null
    }
}
