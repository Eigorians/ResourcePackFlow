package com.eastcompany.eastsub.gacha.model

import com.eastcompany.eastsub.gacha.api.VaultHook
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/**
 * ガチャごとの設定データ（金額 ＋ レアリティ重み）
 */
data class PlayerGachaSettings(
    val price: Int = VaultHook.GachaConfig.DEFAULT_COST,
    val weights: Map<String, Int> = mapOf(
        "MISS" to 50,
        "F" to 50,
        "S" to 0,
        "A" to 0,
        "B" to 0,
        "C" to 0,
        "D" to 0,
        "E" to 0,
        "UNCLASSIFIED" to 0
    )
)

/** 作成者が持つガチャ1つ分 */
data class GachaInfo(
    val id: String,
    val name: String
)

/**
 * 作成者ごとのガチャ（1人で複数持てる）と、ガチャごとの金額・重み設定を管理する。
 *
 * - メインのガチャ: 全員が必ず1つ持つ。以前からのデータは全てここに入る
 *     設定: resourcepack/config/data/<作成者名>.json （以前と同じ場所）
 * - 追加したガチャ:
 *     設定: resourcepack/config/data/<作成者名>/<ガチャID>.json
 * - ガチャの一覧と名前:
 *     resourcepack/config/gachas/<作成者名>.json
 */
class GachaSettingManager(
    private val dataFolder: File,
    private val logger: Logger
) {

    companion object {
        /** メインのガチャのID */
        const val MAIN_GACHA = "main"

        /** メインのガチャの名前を付けていないときの表示名 */
        const val DEFAULT_MAIN_NAME = "メイン"

        const val MAX_NAME_LENGTH = 24

        /** 1人が持てるガチャの数（メインを含む） */
        const val MAX_GACHAS = 20

        private val ID_REGEX = Regex("^[a-z0-9]{1,16}$")
    }

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    private val dataDir = File(dataFolder, "resourcepack/config/data")
    private val gachasDir = File(dataFolder, "resourcepack/config/gachas")

    init {
        if (!dataDir.exists()) {
            dataDir.mkdirs()
        }
    }

    // ------------------------------------------------------------------
    // 金額・重み
    // ------------------------------------------------------------------

    private fun settingsFile(playerName: String, gacha: String): File {
        val owner = playerName.lowercase()
        return if (gacha == MAIN_GACHA) {
            File(dataDir, "$owner.json")
        } else {
            File(File(dataDir, owner), "$gacha.json")
        }
    }

    /**
     * ガチャの設定（金額・重み）を全取得
     */
    fun loadSettings(playerName: String, gacha: String = MAIN_GACHA): PlayerGachaSettings {
        if (playerName.isBlank() || !isValidId(gacha)) return PlayerGachaSettings()

        val file = settingsFile(playerName, gacha)
        if (!file.exists()) {
            return PlayerGachaSettings()
        }

        return try {
            val json = file.readText(StandardCharsets.UTF_8)
            val settings = gson.fromJson(json, PlayerGachaSettings::class.java)
            if (settings != null) {
                // 最低金額 100 のバリデーション補正
                val validPrice = if (settings.price < VaultHook.GachaConfig.DEFAULT_COST) VaultHook.GachaConfig.DEFAULT_COST else settings.price
                settings.copy(price = validPrice)
            } else {
                PlayerGachaSettings()
            }
        } catch (e: Exception) {
            logger.warning("${file.name} の読み込みに失敗したため初期値を使用します: ${e.message}")
            PlayerGachaSettings()
        }
    }

    /**
     * 重み（Weights）のみを取得する互換ヘルパー
     */
    fun loadWeights(playerName: String, gacha: String = MAIN_GACHA): Map<String, Int> {
        return loadSettings(playerName, gacha).weights
    }

    /**
     * ガチャ金額（Price）のみを取得するヘルパー（最低 100）
     */
    fun loadPrice(playerName: String, gacha: String = MAIN_GACHA): Int {
        return loadSettings(playerName, gacha).price
    }

    /**
     * ガチャの設定を一括保存する
     */
    fun saveSettings(playerName: String, settings: PlayerGachaSettings, gacha: String = MAIN_GACHA): Boolean {
        if (playerName.isBlank() || !isValidId(gacha)) return false

        val file = settingsFile(playerName, gacha)
        val validPrice = if (settings.price < VaultHook.GachaConfig.DEFAULT_COST) VaultHook.GachaConfig.DEFAULT_COST else settings.price
        val targetSettings = settings.copy(price = validPrice)

        return try {
            file.parentFile?.mkdirs()
            val json = gson.toJson(targetSettings)
            file.writeText(json, StandardCharsets.UTF_8)
            notifyChange(playerName)
            true
        } catch (e: Exception) {
            logger.severe("${file.name} への保存に失敗しました: ${e.message}")
            false
        }
    }

    /**
     * 重み（Weights）のみを更新・保存する
     */
    fun saveWeights(playerName: String, weightsMap: Map<String, Int>, gacha: String = MAIN_GACHA): Boolean {
        val currentSettings = loadSettings(playerName, gacha)
        val updatedSettings = currentSettings.copy(weights = weightsMap)
        return saveSettings(playerName, updatedSettings, gacha)
    }

    /**
     */
    fun savePrice(playerName: String, price: Int, gacha: String = MAIN_GACHA): Boolean {
        val validPrice = if (price < VaultHook.GachaConfig.DEFAULT_COST) VaultHook.GachaConfig.DEFAULT_COST else price
        val currentSettings = loadSettings(playerName, gacha)
        val updatedSettings = currentSettings.copy(price = validPrice)
        return saveSettings(playerName, updatedSettings, gacha)
    }

    /**
     * 初期重みのデフォルト値
     */
    fun getDefaultWeights(): Map<String, Int> {
        return PlayerGachaSettings().weights
    }

    // ------------------------------------------------------------------
    // ガチャの一覧
    // ------------------------------------------------------------------

    /** gachas/<作成者名>.json の中身 */
    private data class StoredGachas(
        val mainName: String? = null,
        val gachas: List<GachaInfo>? = null
    )

    /** 作成者名(小文字) → 一覧。ガチャ台の切り替えで頻繁に読むのでキャッシュする */
    private val gachaCache = ConcurrentHashMap<String, StoredGachas>()

    private fun gachasFile(playerName: String) = File(gachasDir, "${playerName.lowercase()}.json")

    private fun loadStored(playerName: String): StoredGachas {
        val key = playerName.lowercase()
        gachaCache[key]?.let { return it }

        val file = gachasFile(playerName)
        val stored = if (file.isFile) {
            try {
                gson.fromJson(file.readText(StandardCharsets.UTF_8), StoredGachas::class.java) ?: StoredGachas()
            } catch (e: Exception) {
                logger.warning("${file.name} (ガチャ一覧) の読み込みに失敗しました: ${e.message}")
                StoredGachas()
            }
        } else {
            StoredGachas()
        }

        gachaCache[key] = stored
        return stored
    }

    private fun saveStored(playerName: String, stored: StoredGachas): Boolean {
        val file = gachasFile(playerName)
        return try {
            file.parentFile?.mkdirs()
            file.writeText(gson.toJson(stored), StandardCharsets.UTF_8)
            gachaCache[playerName.lowercase()] = stored
            notifyChange(playerName)
            true
        } catch (e: Exception) {
            logger.severe("${file.name} (ガチャ一覧) の保存に失敗しました: ${e.message}")
            false
        }
    }

    /** 作成者のガチャ一覧（先頭は必ずメイン） */
    fun listGachas(playerName: String): List<GachaInfo> {
        val stored = loadStored(playerName)
        val main = GachaInfo(MAIN_GACHA, stored.mainName?.takeIf { it.isNotBlank() } ?: DEFAULT_MAIN_NAME)
        val others = stored.gachas.orEmpty().filter { isValidId(it.id) && it.id != MAIN_GACHA }
        return listOf(main) + others
    }

    fun hasGacha(playerName: String, gacha: String): Boolean =
        gacha == MAIN_GACHA || listGachas(playerName).any { it.id == gacha }

    /** ガチャの表示名。見つからなければ null */
    fun gachaName(playerName: String, gacha: String): String? =
        listGachas(playerName).firstOrNull { it.id == gacha }?.name

    /** 名前として使えなければエラーメッセージ、使えれば null */
    fun validateName(name: String): String? = when {
        name.isBlank() -> "ガチャの名前を入力してください。"
        name.length > MAX_NAME_LENGTH -> "ガチャの名前は${MAX_NAME_LENGTH}文字以内にしてください。"
        name.any { it == '§' || it.isISOControl() } -> "ガチャの名前に使えない文字が含まれています。"
        else -> null
    }

    /** ガチャを追加する。作れなければ null */
    fun createGacha(playerName: String, name: String): GachaInfo? {
        val trimmed = name.trim()
        if (playerName.isBlank() || validateName(trimmed) != null) return null

        val stored = loadStored(playerName)
        val others = stored.gachas.orEmpty()
        if (others.size + 1 >= MAX_GACHAS) return null

        val id = generateId(others.map { it.id }.toSet())
        val info = GachaInfo(id, trimmed)

        return if (saveStored(playerName, stored.copy(gachas = others + info))) info else null
    }

    fun renameGacha(playerName: String, gacha: String, name: String): Boolean {
        val trimmed = name.trim()
        if (validateName(trimmed) != null) return false

        val stored = loadStored(playerName)
        return if (gacha == MAIN_GACHA) {
            saveStored(playerName, stored.copy(mainName = trimmed))
        } else {
            val others = stored.gachas.orEmpty()
            if (others.none { it.id == gacha }) return false
            saveStored(playerName, stored.copy(gachas = others.map { if (it.id == gacha) it.copy(name = trimmed) else it }))
        }
    }

    /**
     * ガチャを一覧から消し、設定ファイルも消す。メインは消せない。
     * 入っていたモデルの移動は呼び出し側で行う。
     */
    fun deleteGacha(playerName: String, gacha: String): Boolean {
        if (gacha == MAIN_GACHA) return false

        val stored = loadStored(playerName)
        val others = stored.gachas.orEmpty()
        if (others.none { it.id == gacha }) return false

        if (!saveStored(playerName, stored.copy(gachas = others.filter { it.id != gacha }))) return false

        settingsFile(playerName, gacha).delete()
        return true
    }

    /** 金額・確率・ガチャの一覧が保存されたときに作成者名で呼ばれる (Wiki のガチャ一覧の更新用) */
    @Volatile
    var onChange: ((String) -> Unit)? = null

    /** 通知先でエラーが起きても、保存そのものは成功扱いのままにする */
    private fun notifyChange(playerName: String) {
        try {
            onChange?.invoke(playerName)
        } catch (e: Exception) {
            logger.warning("ガチャ設定の変更の通知に失敗しました: ${e.message}")
        }
    }

    fun isValidId(gacha: String): Boolean = gacha == MAIN_GACHA || gacha.matches(ID_REGEX)

    private fun generateId(used: Set<String>): String {
        while (true) {
            val id = "g" + java.lang.Long.toString(System.nanoTime() and 0xffffffffL, 36)
            if (id != MAIN_GACHA && id !in used && id.matches(ID_REGEX)) return id
        }
    }
}
