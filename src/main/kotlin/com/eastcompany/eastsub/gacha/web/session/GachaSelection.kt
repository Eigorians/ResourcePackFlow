package com.eastcompany.eastsub.gacha.web.session

import com.eastcompany.eastsub.gacha.model.GachaSettingManager
import com.sun.net.httpserver.HttpExchange
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Web画面で「今どのガチャを編集しているか」。
 *
 * URL の ?gacha=ID を優先し、無ければ一覧画面で最後に開いたガチャ（Cookie）を使う。
 * モデル登録画面は Cookie を見て、開いていたガチャに新しいモデルを入れる。
 */
object GachaSelection {

    private const val COOKIE = "gacha_sel"

    /** 選択中のガチャID。その作成者に存在しなければメイン */
    fun current(exchange: HttpExchange, playerName: String, settings: GachaSettingManager): String {
        val fromQuery = queryParam(exchange.requestURI.rawQuery, "gacha")
        val fromCookie = cookie(exchange.requestHeaders.getFirst("Cookie"), COOKIE)

        return listOfNotNull(fromQuery, fromCookie)
            .firstOrNull { settings.isValidId(it) && settings.hasGacha(playerName, it) }
            ?: GachaSettingManager.MAIN_GACHA
    }

    /**
     * 新しく登録するモデルを入れるガチャ。
     * メインなら null（モデルの保存形式ではメインを null で表すため）
     */
    fun forNewModel(exchange: HttpExchange, playerName: String, settings: GachaSettingManager?): String? =
        settings?.let { current(exchange, playerName, it) }
            ?.takeIf { it != GachaSettingManager.MAIN_GACHA }

    /** 登録画面に出す「登録先」のガチャ名。ガチャが1つしか無い作成者には出さない (null) */
    fun targetName(exchange: HttpExchange, playerName: String, settings: GachaSettingManager?): String? {
        settings ?: return null
        val gachas = settings.listGachas(playerName)
        if (gachas.size <= 1) return null
        val id = current(exchange, playerName, settings)
        return gachas.firstOrNull { it.id == id }?.name
    }

    /** 選択中のガチャを覚える（レスポンスヘッダを送る前に呼ぶ） */
    fun remember(exchange: HttpExchange, gacha: String) {
        exchange.responseHeaders.add("Set-Cookie", "$COOKIE=$gacha; Path=/; HttpOnly; SameSite=Lax")
    }

    private fun queryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        for (pair in rawQuery.split("&")) {
            val parts = pair.split("=", limit = 2)
            if (parts.size == 2 && parts[0] == key) {
                return runCatching { URLDecoder.decode(parts[1], StandardCharsets.UTF_8) }.getOrNull()
            }
        }
        return null
    }

    private fun cookie(header: String?, key: String): String? {
        if (header.isNullOrBlank()) return null
        for (c in header.split(";")) {
            val parts = c.trim().split("=", limit = 2)
            if (parts.size == 2 && parts[0] == key) return parts[1]
        }
        return null
    }
}
