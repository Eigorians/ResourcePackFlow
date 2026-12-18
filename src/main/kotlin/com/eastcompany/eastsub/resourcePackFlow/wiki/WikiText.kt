package com.eastcompany.eastsub.resourcePackFlow.wiki

import org.bukkit.Material

/** Wiki のページを作るときの文字の整え方 */
object WikiText {

    /** "stick" や "minecraft:diamond_sword" を :stick: の絵文字にする。アイテムでなければ null */
    fun itemEmoji(id: String?): String? {
        if (id.isNullOrBlank()) return null
        val material = Material.matchMaterial(id.trim()) ?: return null
        // ブロック専用のもの (水など) はアイテムの絵文字が無いので外す
        if (!runCatching { material.isItem }.getOrDefault(true)) return null
        val key = material.key.key
        // ゲームが特別な方法で描くもの (盾・頭など) は Wiki の絵文字が無い
        if (NO_EMOJI.any { it.matches(key) }) return null
        return ":$key:"
    }

    private val NO_EMOJI = listOf(
        Regex("shield|conduit|decorated_pot"),
        Regex(".*shulker_box"),
        Regex(".*_(head|skull)"),
        Regex(".*copper_golem_statue")
    )

    /** 表のセルに入れられる 1 行の文字にする */
    fun cell(text: String): String = text
        .replace(Regex("""§[0-9a-fk-orA-FK-OR]"""), "")
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" / ")
        .replace("|", "｜")
        .replace("[[", "［［")
        .replace("]]", "］］")

    /** &a などの色コードを外す (設定ファイルに手で書く色) */
    fun stripAmpersandColors(text: String): String =
        text.replace(Regex("""&[0-9a-fk-orA-FK-OR]"""), "")
}
