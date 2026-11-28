package ir.subrunner.parser

import ir.subrunner.domain.ParseOutcome
import ir.subrunner.domain.ReasonCode
import ir.subrunner.engine.OutboundMapper
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Importer for sing-box JSON documents (a config with `outbounds`, or a bare array of outbounds).
 *
 * Outbound objects are mapped through the same [OutboundMapper] the runtime uses, so imported
 * JSON and imported URIs produce identical canonical Nodes.
 */
object SingBoxJsonParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class Result(
        val nodes: List<ParseOutcome>,
        val rejected: List<ReasonCode>,
        val documentError: ReasonCode? = null,
    )

    fun parse(text: String, maxOutbounds: Int = 5000): Result {
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            return Result(emptyList(), emptyList(), ReasonCode.UNSUPPORTED_FORMAT)
        }
        val outbounds: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> root["outbounds"] as? JsonArray
                ?: return Result(emptyList(), emptyList(), ReasonCode.SOURCE_EMPTY)
            else -> return Result(emptyList(), emptyList(), ReasonCode.UNSUPPORTED_FORMAT)
        }
        val results = ArrayList<ParseOutcome>(minOf(outbounds.size, maxOutbounds))
        val rejected = ArrayList<ReasonCode>()
        for ((index, element) in outbounds.withIndex()) {
            if (index >= maxOutbounds) break
            val obj = element as? JsonObject ?: continue
            val outcome = OutboundMapper.fromJson(obj).let { mapped ->
                when (mapped) {
                    is ParseOutcome.Accepted -> NodeSanity.check(mapped.node)
                    is ParseOutcome.Rejected -> mapped
                }
            }
            if (outcome is ParseOutcome.Rejected) rejected += outcome.reason
            results += outcome
        }
        return Result(results, rejected)
    }

    /** Detects an Xray-core style document, which v1 intentionally does not import. */
    fun isXrayDocument(text: String): Boolean {
        val lower = text.take(200_000).lowercase()
        return lower.contains("\"protocol\"") && lower.contains("\"settings\"") && lower.contains("\"inbounds\"")
    }
}
