package com.sanayu.music.together

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.sanayu.music.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a conversation keeps on this phone alone: messages written but not yet on the server, so a dead
 * connection or a closed app loses none, and the ones this person deleted only for themselves.
 * A conversation is named by its pair id or its room code.
 */
@Singleton
class ChatMemory @Inject constructor(@ApplicationContext private val context: Context) {
    fun hidden(conversation: String): Flow<Set<String>> =
        context.dataStore.data.map { it[hiddenKey(conversation)].orEmpty() }.distinctUntilChanged()

    suspend fun hide(conversation: String, message: String) {
        context.dataStore.edit { it[hiddenKey(conversation)] = (it[hiddenKey(conversation)].orEmpty() + message).toList().takeLast(MAX_HIDDEN).toSet() }
    }

    internal suspend fun <T> pending(conversation: String, serializer: KSerializer<T>): List<T> {
        val saved = context.dataStore.data.first()[pendingKey(conversation)] ?: return emptyList()
        return runCatching { TogetherJson.decodeFromString(ListSerializer(serializer), saved) }.getOrDefault(emptyList())
    }

    internal suspend fun <T> keepPending(conversation: String, serializer: KSerializer<T>, messages: List<T>) {
        context.dataStore.edit {
            if (messages.isEmpty()) it.remove(pendingKey(conversation))
            else it[pendingKey(conversation)] = TogetherJson.encodeToString(ListSerializer(serializer), messages.takeLast(MAX_PENDING))
        }
    }

    suspend fun forget(conversation: String) {
        context.dataStore.edit { it.remove(hiddenKey(conversation)); it.remove(pendingKey(conversation)) }
    }

    private fun hiddenKey(conversation: String) = stringSetPreferencesKey("chatHidden_$conversation")
    private fun pendingKey(conversation: String) = stringPreferencesKey("chatPending_$conversation")

    private companion object {
        const val MAX_HIDDEN = 500
        const val MAX_PENDING = 100
    }
}
