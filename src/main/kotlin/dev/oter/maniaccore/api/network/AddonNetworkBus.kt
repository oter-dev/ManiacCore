package dev.oter.maniaccore.api.network

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.state.Disposable
import java.util.UUID

data class AddonPacketContext(
    val senderUuid: UUID?,
    val senderName: String?,
    val isServer: Boolean,
    val hasAdminPermission: Boolean
)

interface AddonNetworkBus {
    fun onServer(addonId: String, channel: String, handler: (AddonPacketContext, JsonObject) -> Unit): Disposable
    fun onClient(addonId: String, channel: String, handler: (AddonPacketContext, JsonObject) -> Unit): Disposable
    fun sendToServer(addonId: String, channel: String, payload: JsonObject)
    fun sendToPlayer(playerId: UUID, addonId: String, channel: String, payload: JsonObject)
    fun sendToAll(addonId: String, channel: String, payload: JsonObject)
}