package bot

import state.ConversationState
import state.ConversationStateStore
import java.util.concurrent.ConcurrentHashMap

class InMemoryConversationStateStore : ConversationStateStore {

    private val map = ConcurrentHashMap<Long, ConversationState>()

    override fun getState(userId: Long): ConversationState? = map[userId]

    override fun setState(userId: Long, state: ConversationState) {
        map[userId] = state
    }

    override fun clearState(userId: Long) {
        map.remove(userId)
    }
}
