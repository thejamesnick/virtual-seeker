package dev.sms.playground

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** The two networks the Playground can use. */
enum class Network(val label: String, val chain: String, val rpcUrl: String) {
    // On the virtual Seeker, localhost:8899 reaches Surfpool on the computer via `adb reverse`.
    LOCALNET("Localnet", "solana:localnet", "http://localhost:8899"),
    DEVNET("Devnet", "solana:devnet", "https://api.devnet.solana.com"),
}

/** Minimal Solana JSON-RPC client. Call from a background thread. */
class Rpc(private val url: String) {
    class RpcException(message: String) : Exception(message)

    private fun call(method: String, params: JSONArray): Any {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", method).put("params", params)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true
            connectTimeout = 8_000; readTimeout = 20_000
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { throw RpcException("HTTP ${conn.responseCode}") }
            json.optJSONObject("error")?.let { throw RpcException(it.optString("message", "RPC error")) }
            return json.get("result")
        } catch (e: java.io.IOException) {
            throw RpcException("can't reach $url (${e.javaClass.simpleName})")
        } finally {
            conn.disconnect()
        }
    }

    fun latestBlockhash(): ByteArray =
        Base58.decode((call("getLatestBlockhash", JSONArray().put(JSONObject().put("commitment", "confirmed"))) as JSONObject)
            .getJSONObject("value").getString("blockhash"))

    fun balanceLamports(address: String): Long =
        (call("getBalance", JSONArray().put(address).put(JSONObject().put("commitment", "confirmed"))) as JSONObject)
            .getLong("value")

    /** True if [owner] holds a Seeker Genesis Token. Same check as @solana-mobile/skr-genesis-token. */
    fun hasGenesisToken(owner: String): Boolean {
        val accounts = (call("getTokenAccountsByOwner", JSONArray().put(owner)
            .put(JSONObject().put("programId", GenesisToken.TOKEN_2022))
            .put(JSONObject().put("encoding", "jsonParsed"))) as JSONObject).getJSONArray("value")
        val mints = (0 until accounts.length())
            .map { accounts.getJSONObject(it).getJSONObject("account").getJSONObject("data").getJSONObject("parsed").getJSONObject("info") }
            .filter { it.getJSONObject("tokenAmount").getString("amount") != "0" }
            .map { it.getString("mint") }.distinct()
        return mints.chunked(100).any { batch ->
            val found = (call("getMultipleAccounts", JSONArray().put(JSONArray(batch))
                .put(JSONObject().put("encoding", "base64"))) as JSONObject).getJSONArray("value")
            (0 until found.length()).any { i ->
                found.optJSONObject(i)?.let {
                    it.getString("owner") == GenesisToken.TOKEN_2022 &&
                        GenesisToken.isGenesisMint(java.util.Base64.getDecoder().decode(it.getJSONArray("data").getString(0)))
                } ?: false
            }
        }
    }

    fun requestAirdrop(address: String, lamports: Long): String =
        call("requestAirdrop", JSONArray().put(address).put(lamports)) as String

    /** "confirmed"/"finalized", an error message, or null while still pending. */
    fun signatureStatus(signature: String): String? {
        val value = (call("getSignatureStatuses", JSONArray().put(JSONArray().put(signature))
            .put(JSONObject().put("searchTransactionHistory", true))) as JSONObject).getJSONArray("value")
        val status = value.optJSONObject(0) ?: return null
        if (!status.isNull("err")) return "failed: ${status.get("err")}"
        return status.optString("confirmationStatus").takeIf { it == "confirmed" || it == "finalized" }
    }

    /** Waits until the signature is confirmed (or fails / times out). */
    fun awaitConfirmation(signature: String, timeoutMs: Long = 30_000): String {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            signatureStatus(signature)?.let { return it }
            Thread.sleep(700)
        }
        return "not confirmed after ${timeoutMs / 1000}s"
    }
}
