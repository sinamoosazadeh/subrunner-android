package ir.subrunner.data

import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeProtocol
import ir.subrunner.domain.Security
import ir.subrunner.domain.Transport
import kotlinx.serialization.json.Json

/** Persistence codec for the canonical Node spec stored in `node.specJson`. */
object NodeCodec {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun encode(node: Node): String = json.encodeToString(Node.serializer(), node)

    fun decode(specJson: String): Node? = try {
        json.decodeFromString(Node.serializer(), specJson)
    } catch (e: Exception) {
        null
    }

    fun protocolOf(name: String): NodeProtocol? = NodeProtocol.entries.firstOrNull { it.name == name }

    fun transportOf(node: Node): String = if (node.transport == Transport.TCP) "TCP" else node.transport.name

    fun securityOf(node: Node): String = when (node.security) {
        Security.NONE -> "NONE"
        Security.TLS -> "TLS"
        Security.REALITY -> "REALITY"
    }
}
