package dev.oter.maniaccore.api.event

import dev.oter.maniaccore.api.state.Disposable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.reflect.KClass

interface ManiacEvent

abstract class CancellableEvent : ManiacEvent {
    var isCancelled: Boolean = false
}

enum class EventPriority {
    HIGHEST, HIGH, NORMAL, LOW, LOWEST
}

class ManiacEventBus {
    private data class HandlerEntry<T : ManiacEvent>(
        val ownerId: String,
        val priority: EventPriority,
        val handler: (T) -> Unit
    )

    private val listeners = ConcurrentHashMap<KClass<out ManiacEvent>, CopyOnWriteArrayList<HandlerEntry<*>>>()

    fun <T : ManiacEvent> subscribe(
        eventClass: KClass<T>,
        priority: EventPriority = EventPriority.NORMAL,
        ownerId: String = "core",
        handler: (T) -> Unit
    ): Disposable {
        val list = listeners.computeIfAbsent(eventClass) { CopyOnWriteArrayList() }
        val entry = HandlerEntry(ownerId, priority, handler)
        list += entry
        list.sortBy { it.priority.ordinal }
        return Disposable { list.remove(entry) }
    }

    inline fun <reified T : ManiacEvent> subscribe(
        priority: EventPriority = EventPriority.NORMAL,
        ownerId: String = "core",
        noinline handler: (T) -> Unit
    ): Disposable = subscribe(T::class, priority, ownerId, handler)

    @Suppress("UNCHECKED_CAST")
    fun <T : ManiacEvent> post(event: T): T {
        val list = listeners[event::class] ?: return event
        for (raw in list) {
            (raw as HandlerEntry<T>).handler.invoke(event)
        }
        return event
    }

    fun unsubscribeByOwner(ownerId: String) {
        listeners.values.forEach { list ->
            list.removeIf { it.ownerId == ownerId }
        }
    }
}