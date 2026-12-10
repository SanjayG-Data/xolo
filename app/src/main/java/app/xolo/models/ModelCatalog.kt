package app.xolo.models

/**
 * Model files Xolo knows. Sizes and SHA-256 checksums come from the Hugging Face API
 * (LFS object ids) on 2026-12-10, so an import can be checked byte for byte.
 */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val tier: String,
    val license: String,
    val url: String,
)

object ModelCatalog {
    val GEMMA4_E2B = ModelSpec(
        id = "gemma4-e2b",
        displayName = "Gemma 4 E2B",
        fileName = "gemma-4-E2B-it.litertlm",
        sizeBytes = 2_588_147_712,
        sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
        tier = "Recommended (balanced)",
        license = "Apache 2.0",
        url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
    )
    val GEMMA4_E4B = ModelSpec(
        id = "gemma4-e4b",
        displayName = "Gemma 4 E4B",
        fileName = "gemma-4-E4B-it.litertlm",
        sizeBytes = 3_659_530_240,
        sha256 = "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0",
        tier = "Smart / slower",
        license = "Apache 2.0",
        url = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
    )
    val QWEN3_1_7B = ModelSpec(
        id = "qwen3-1.7b",
        displayName = "Qwen3 1.7B",
        fileName = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
        sizeBytes = 977_184_032,
        sha256 = "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8",
        tier = "Small / fast",
        license = "Apache 2.0",
        url = "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
    )

    /** In order of preference when choosing a default. */
    val all = listOf(GEMMA4_E2B, GEMMA4_E4B, QWEN3_1_7B)

    fun byId(id: String?) = all.firstOrNull { it.id == id }

    /** Files that look like a known model but are NOT for Android phones. */
    val wrongVariants = mapOf(
        "gemma-4-E2B-it-gpu.litertlm" to "This is the web-browser version. Download gemma-4-E2B-it.litertlm instead.",
        "gemma-4-E2B-it-web.litertlm" to "This is the web-browser version. Download gemma-4-E2B-it.litertlm instead.",
        "gemma-4-E4B-it-gpu.litertlm" to "This is the web-browser version. Download gemma-4-E4B-it.litertlm instead.",
        "gemma-4-E4B-it-web.litertlm" to "This is the web-browser version. Download gemma-4-E4B-it.litertlm instead.",
    )
}
