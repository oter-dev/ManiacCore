package dev.oter.maniaccore.api.state

import java.util.concurrent.CopyOnWriteArrayList

fun interface Disposable {
    fun dispose()
}

open class ReactiveState<T>(initial: T) {
    @Volatile
    protected var currentValue: T = initial
    protected val listeners = CopyOnWriteArrayList<(T) -> Unit>()

    open val value: T
        get() = currentValue

    fun subscribe(immediate: Boolean = false, listener: (T) -> Unit): Disposable {
        listeners += listener
        if (immediate) listener(currentValue)
        return Disposable { listeners.remove(listener) }
    }
}

class MutableReactiveState<T>(initial: T) : ReactiveState<T>(initial) {
    override var value: T
        get() = currentValue
        set(newValue) {
            if (currentValue == newValue) return
            currentValue = newValue
            for (listener in listeners) {
                listener(newValue)
            }
        }

    fun setForce(newValue: T) {
        currentValue = newValue
        for (listener in listeners) {
            listener(newValue)
        }
    }

    inline fun update(transform: (T) -> T) {
        value = transform(value)
    }
}