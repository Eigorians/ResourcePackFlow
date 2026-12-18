package com.eastcompany.eastsub.gacha.wiki

import com.eastcompany.eastsub.gacha.model.ModelConfigManager
import com.eastcompany.eastsub.resourcePackFlow.wiki.PlugWikiClient
import org.bukkit.plugin.Plugin
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ガチャの中身が変わったら、PlugWiki のガチャ一覧のページを送り直す。
 *
 * Web 管理画面では続けて何度も変更されるので、最初の変更から [DELAY_TICKS] 待って、
 * その間に変わった作成者のページと「ガチャ一覧」をまとめて 1 回で送る。
 * [changed] はどのスレッドから呼んでもよい。送るのはメインスレッド。
 */
class GachaWikiPublisher(
    private val plugin: Plugin,
    private val modelConfigManager: ModelConfigManager,
    private val pages: GachaWikiPages,
    private val client: () -> PlugWikiClient?
) {

    /** 送り直す作成者 (小文字 → 名前) */
    private val pending = ConcurrentHashMap<String, String>()
    private val scheduled = AtomicBoolean(false)

    /** このサーバーの起動中に送った作成者のページ (小文字)。モデルが無くなったら消すため */
    private val published = ConcurrentHashMap.newKeySet<String>()

    /** 作成者のモデルやガチャの設定が変わった */
    fun changed(author: String) {
        if (author.isBlank()) return
        pending[author.lowercase()] = author
        schedule(DELAY_TICKS)
    }

    /** 起動時: 全員のページを送る */
    fun publishAll() {
        modelConfigManager.getAllAuthorNames().forEach { pending[it.lowercase()] = it }
        schedule(1L)
    }

    private fun schedule(delay: Long) {
        if (!scheduled.compareAndSet(false, true)) return
        try {
            plugin.server.scheduler.runTaskLater(plugin, Runnable { flush() }, delay)
        } catch (e: Exception) {
            // プラグインの停止中など。予約できなければ次の変更でまた試す
            scheduled.set(false)
            plugin.logger.warning("[PlugWiki] ガチャ一覧の送信を予約できませんでした: $e")
        }
    }

    /** たまっている変更を送る (メインスレッド) */
    fun flush() {
        scheduled.set(false)
        val authors = pending.keys.toList().mapNotNull { pending.remove(it) }
        if (authors.isEmpty()) return
        val wiki = client() ?: return
        if (!wiki.isAvailable) return

        for (author in authors) {
            val page = "$ROOT_PAGE/$author"
            val body = try {
                pages.authorPage(author)
            } catch (e: Exception) {
                plugin.logger.warning("[PlugWiki] $author のガチャのページを作れませんでした: ${e.message}")
                continue
            }
            if (body != null) {
                wiki.putPage(page, body)
                published += author.lowercase()
            } else if (published.remove(author.lowercase())) {
                wiki.deletePage(page)
            }
        }
        val all = modelConfigManager.getAllAuthorNames()
        wiki.putPage(ROOT_PAGE, pages.indexPage(all))
        wiki.putPage(ITEMS_PAGE, pages.itemsPage(all))
    }

    companion object {
        const val ROOT_PAGE = "ガチャ一覧"

        /** 全員のガチャから出るモデルの一覧 */
        const val ITEMS_PAGE = "アイテム一覧"

        /** 変更からまとめて送るまで (30 秒) */
        const val DELAY_TICKS = 20L * 30
    }
}
