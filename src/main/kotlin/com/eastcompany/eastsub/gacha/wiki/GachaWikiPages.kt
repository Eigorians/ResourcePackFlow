package com.eastcompany.eastsub.gacha.wiki

import com.eastcompany.eastsub.gacha.item.GachaItemBuilder
import com.eastcompany.eastsub.gacha.model.GachaSettingManager
import com.eastcompany.eastsub.gacha.model.ModelRarity
import com.eastcompany.eastsub.gacha.model.RegisteredModelData
import com.eastcompany.eastsub.gacha.stand.GachaDrawer
import com.eastcompany.eastsub.resourcePackFlow.wiki.WikiText
import org.bukkit.Material
import org.bukkit.NamespacedKey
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
    private val drawer: GachaDrawer,
    /** リソースパックのアイテム定義 (assets/<名前空間>/items/<ID>.json) の中身。無ければ null */
    private val packItemJson: (NamespacedKey) -> String? = { null }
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

    /**
     * 「アイテム一覧」の本文: 全員のガチャから出るモデルを 1 つの表にする。
     * 同じモデルが複数のガチャに入っていれば、出るガチャの欄に並べる。
     */
    fun itemsPage(authors: List<String>): String = buildString {
        class Row(val author: String, val model: RegisteredModelData, val gachas: MutableList<String>)

        val rows = LinkedHashMap<String, Row>()
        for (author in authors) {
            for (e in entries(author)) {
                val drawable = e.odds.map { it.first }.toSet()
                for (m in e.models) {
                    val gacha = "[[$author>{{root}}/ガチャ一覧/$author]]：${cell(e.name)}" +
                            if (e.odds.isEmpty() || m.rarity in drawable) "" else "（今は出ません）"
                    rows.getOrPut("${author.lowercase()}/${m.modelId}") { Row(author, m, mutableListOf()) }.gachas += gacha
                }
            }
        }

        appendLine("# ガチャのアイテム一覧")
        appendLine()
        appendLine("ガチャ台から出るモデル（アイテムの見た目）を、全員のガチャからまとめた一覧です。レア度の高い順に並んでいます。このページは自動で更新されます。")
        appendLine()
        if (rows.isEmpty()) {
            appendLine("今はまだ、回せるガチャがありません。")
        } else {
            val sorted = rows.values.sortedWith(
                compareBy<Row>({ it.model.rarity.ordinal }, { it.model.hiddenFromPreview }, { if (it.model.hiddenFromPreview) "" else it.model.itemName }, { it.author.lowercase() })
            )
            appendLine("全部で ${sorted.size} 個あります。確率はガチャごとに違うので、出るガチャのリンク先で見てください。")
            appendLine()
            appendLine("| モデル | レア度 | 出るガチャ | 説明 |")
            appendLine("|:--|:--|:--|:--|")
            for (r in sorted) {
                val (name, desc) = modelCells(r.model)
                appendLine("| $name | ${r.model.rarity.displayName} | ${r.gachas.joinToString("、")} | $desc |")
            }
        }
        appendLine()
        appendLine("[[ガチャ一覧>{{root}}/ガチャ一覧]] / [[ガチャの遊び方>{{root}}/ガチャの遊び方]]")
    }

    private fun modelRow(m: RegisteredModelData, drawable: Boolean): String {
        val rarity = m.rarity.displayName + if (drawable) "" else "（今は出ません）"
        val (name, desc) = modelCells(m)
        return "| $name | $rarity | $desc |"
    }

    /**
     * リソースパックのモデルの絵文字。パックに絵が無いものは null
     * - item_model: gacha:alice/wand → :gacha.alice.wand:
     * - custom_model_data の文字: 名札の app_chat → :minecraft.name_tag.app_chat:
     */
    private fun packEmoji(m: RegisteredModelData): String? = runCatching {
        if (m.slotType.equals("custom_model_data", ignoreCase = true)) customModelDataEmoji(m) else itemModelEmoji(m)
    }.getOrNull()

    private fun itemModelEmoji(m: RegisteredModelData): String? {
        val key = GachaItemBuilder.itemModelKey(m)
        if (key.namespace == NamespacedKey.MINECRAFT) return null
        if (packItemJson(key) == null) return null
        return emoji("${key.namespace}.${key.key.replace('/', '.')}")
    }

    /** custom_model_data の文字で見た目を変えるモデル。数 (floats) で変えるものは絵文字が無い */
    private fun customModelDataEmoji(m: RegisteredModelData): String? {
        if (m.customModelDataFloat != null) return null
        val text = GachaItemBuilder.gachaKey(m)
        // 小文字・数字・_ - . 以外の入った文字 ("gacha:..." など) は Wiki が絵文字にしない
        if (!PACK_EMOJI.matches(text)) return null
        val item = Material.matchMaterial(m.baseItem ?: return null)?.key ?: return null
        val json = packItemJson(item) ?: return null
        if ("\"$text\"" !in json) return null
        return emoji("${item.namespace}.${item.key}.$text")
    }

    private fun emoji(name: String): String? = if (PACK_EMOJI.matches(name)) ":$name:" else null

    /** モデルの名前と説明の欄。「？」表示のモデルは明かさない */
    private fun modelCells(m: RegisteredModelData): Pair<String, String> {
        if (m.hiddenFromPreview) return "？？？" to "当選するまで非公開"
        val icon = packEmoji(m) ?: itemEmoji(m.baseItem) ?: itemEmoji(m.recommendedItem)
        val name = (icon?.let { "$it " } ?: "") + cell(m.itemName)
        val desc = m.description?.let { cell(it) }.orEmpty()
        return name to desc
    }

    companion object {
        fun itemEmoji(id: String?): String? = WikiText.itemEmoji(id)

        fun cell(text: String): String = WikiText.cell(text)

        private val PACK_EMOJI = Regex("[a-z0-9_.-]+")
    }
}
