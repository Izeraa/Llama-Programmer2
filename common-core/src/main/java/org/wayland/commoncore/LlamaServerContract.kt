package org.wayland.commoncore

/** Contrato HTTP OpenAI-compatível exposto pelo servidor llamafile local/LAN. */
object LlamaServerContract {
    const val DEFAULT_PORT = 8080
    const val LOCAL_HOST = "127.0.0.1"
    const val LAN_HOST = "0.0.0.0"

    const val HEALTH_PATH = "/health"
    const val MODELS_PATH = "/v1/models"
    const val CHAT_COMPLETIONS_PATH = "/v1/chat/completions"

    const val LLAMAFILE_VERSION = "0.10.6"
    const val LLAMAFILE_BASE_URL =
        "https://github.com/mozilla-ai/llamafile/releases/download/$LLAMAFILE_VERSION"

    fun baseUrl(host: String = LOCAL_HOST, port: Int = DEFAULT_PORT): String {
        return "http://$host:$port"
    }
}
