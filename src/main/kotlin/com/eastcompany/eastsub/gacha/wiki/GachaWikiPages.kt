package com.eastcompany.eastsub.gacha.wiki

import com.eastcompany.eastsub.gacha.model.GachaSettingManager
import com.eastcompany.eastsub.gacha.model.ModelRarity
import com.eastcompany.eastsub.gacha.model.RegisteredModelData
import com.eastcompany.eastsub.gacha.stand.GachaDrawer
import org.bukkit.Material
import java.util.Locale

/**
 * PlugWiki に載せるガチャ一覧のページ (Markdown) を作る。
 *
 * - 「ガチャ一覧」: 作成者の一覧
 * - 「ガチャ一覧/<作成者>」: その人のガチャごとの金額・確率・モデル
 *
 * 載せるのは、ガチャ台から実際に出るモデルがあるガチャだけ (未分類のモデルは載せない)。
 * 「？」表示のモデルは、ガチャ台の一覧と同じく名前も説明も明かさない。
 * ページ名とリンクは root からの相対名 ({{root}} は PlugWikiClient が置き換える)。
 */
class GachaWikiPages(
    private val settings: GachaSettingManager,
    private val drawer: GachaDrawer
) {

    /** 一覧に載せるガチャ (実際に出るモデルがあるものだけ) */
    data class GachaEntry(
        val name: String,
        val price: Int,
        val odds: List<Pair<ModelRarity, Double>>,
        val models: List<RegisteredModelData>
    )

    fun entries(author: String): List<GachaEntry> =
        settings.listGachas(author).mapNotNull { gacha ->
            val models = drawer.validModels(author, gacha.id)
            if (models.isEmpty()) return@mapNotNull null
            GachaEntry(
                name = gacha.name,
                price = settings.loadPrice(author, gacha.id),
                odds = drawer.odds(author, gacha.id).map { it.rarity to it.percent },
                models = models.sortedWith(compareBy({ it.rarity.ordinal }, { it.itemName }))
            )
        }

    /** 作成者のページの本文。載せるガチャが無ければ null */
    fun authorPage(author: String): String? {
        val entries = entries(author)
        if (entries.isEmpty()) return null

        return buildString {
            appendLine("# $author のガチャ")
            appendLine()
            appendLine("ガチャ台でマネキンを右クリックして「$author」に切り替えると回せます。このページは自動で更新されます。")
            appendLine()
            if (entries.size > 1) {
                appendLine("#contents")
                appendLine()
            }
            for (e in entries) {
                appendLine("## ${cell(e.name)}")
                appendLine()
                appendLine("**1 回の金額:** ${e.price} PEN")
                appendLine()
                appendLine("### 確率")
                appendLine()
                if (e.odds.isEmpty()) {
                    appendLine("どのモデルも同じ確率で出ます。")
                } else {
                    appendLine("| レア度 | 確率 |")
                    appendLine("|:--|--:|")
                    e.odds.forEach { (rarity, percent) ->
                        appendLine("| ${rarity.displayName} | ${String.format(Locale.ROOT, "%.1f", percent)}% |")
                    }
                    appendLine()
                    appendLine("同じレア度のモデルは、どれも同じ確率で出ます。")
                }
                appendLine()
                appendLine("### モデル（${e.models.size} 個）")
                appendLine()
                appendLine("| モデル | レア度 | 説明 |")
                appendLine("|:--|:--|:--|")
                // 重みが 0 のレア度のモデルは出ない (確率の表が空なら全部同じ確率で出る)
                val drawable = e.odds.map { it.first }.toSet()
                e.models.forEach { appendLine(modelRow(it, e.odds.isEmpty() || it.rarity in drawable)) }
                appendLine()
            }
            appendLine("[[ガチャ一覧へ戻る>{{root}}/ガチャ一覧]]")
        }
    }

    /** 「ガチャ一覧」の本文 */
    fun indexPage(authors: List<String>): String = buildString {
        val rows = authors.mapNotNull { author ->
            val entries = entries(author)
            if (entries.isEmpty()) null
            else "| [[$author>{{root}}/ガチャ一覧/$author]] | ${entries.joinToString("、") { cell(it.name) }} | ${entries.sumOf { it.models.size }} |"
        }

        appendLine("# ガチャ一覧")
        appendLine()
        appendLine("ガチャ台で回せるガチャの一覧です。作成者の名前を押すと、金額・確率・出るモデルが見られます。このページは自動で更新されます。")
        appendLine()
        if (rows.isEmpty()) {
            appendLine("今はまだ、回せるガチャがありません。")
        } else {
            appendLine("| 作成者 | ガチャ | モデル数 |")
            appendLine("|:--|:--|--:|")
            rows.forEach { appendLine(it) }
        }
        appendLine()
        appendLine("遊び方は [[ガチャの遊び方>{{root}}/ガチャの遊び方]] を見てください。")
    }

    private fun modelRow(m: RegisteredModelData, drawable: Boolean): String {
        val rarity = m.rarity.displayName + if (drawable) "" else "（今は出ません）"
        if (m.hiddenFromPreview) {
            return "| ？？？ | $rarity | 当選するまで非公開 |"
        }
        val icon = itemEmoji(m.baseItem) ?: itemEmoji(m.recommendedItem)
        val name = (icon?.let { "$it " } ?: "") + cell(m.itemName)
        val desc = m.description?.let { cell(it) }.orEmpty()
        return "| $name | $rarity | $desc |"
    }

    companion object {
        /** "stick" や "minecraft:diamond_sword" を :stick: の絵文字にする。アイテムでなければ null */
        fun itemEmoji(id: String?): String? {
            if (id.isNullOrBlank()) return null
            val material = Material.matchMaterial(id.trim()) ?: return null
            // ブロック専用のもの (水など) はアイテムの絵文字が無いので外す
            if (!runCatching { material.isItem }.getOrDefault(true)) return null
            return ":${material.key.key}:"
        }

        /** 表のセルに入れられる 1 行の文字にする */
        fun cell(text: String): String = text
            .replace(Regex("""§[0-9a-fk-orA-FK-OR]"""), "")
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" / ")
            .replace("|", "｜")
            .replace("[[", "［［")
            .replace("]]", "］］")
    }
}
