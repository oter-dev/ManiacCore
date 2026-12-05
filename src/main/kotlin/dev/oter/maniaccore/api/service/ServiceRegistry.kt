package dev.oter.maniaccore.api.service

import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

class ServiceRegistry {
    private val services = ConcurrentHashMap<KClass<*>, Any>()

    fun <T : Any> register(type: KClass<T>, instance: T) {
        services[type] = instance
    }

    inline fun <reified T : Any> register(instance: T) {
        register(T::class, instance)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrNull(type: KClass<T>): T? = services[type] as? T

    inline fun <reified T : Any> getOrNull(): T? = getOrNull(T::class)

    fun <T : Any> get(type: KClass<T>): T =
        getOrNull(type) ?: error("Service not registered: ${type.qualifiedName}")

    inline fun <reified T : Any> get(): T = get(T::class)

    fun registeredTypeNames(): List<String> =
        services.keys.map { it.simpleName ?: it.toString() }.sorted()
}