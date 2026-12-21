package com.xyj19.ydsjxy.adblock

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 规则集合。
 *
 * 规则文件复用 AdGuard 语法，方便看的人不必再学一套：
 *   `||host^`    拦这个域及其所有子域
 *   `@@||host^`  放行（豁免）
 *   `#` / `!` 开头是注释
 *
 * 匹配采用**最长前缀优先**：同时匹配到拦和放行规则时，长的那条说了算，
 * 一样长则放行优先。这样 `@@||qq.com^` 与 `||gdt.qq.com^` 能共存——
 * 广点通是 qq.com 的子域，但规则更具体，所以拦得住；
 * 而 qq.com 下的其它子域（log.tbs、android.bugly）照常放行。
 */
class RuleSet private constructor(
    private val blockRules: List<String>,
    private val allowRules: List<String>,
) {

    enum class Decision { ALLOW, BLOCK }

    fun decide(host: String): Decision {
        val h = host.lowercase().trimEnd('.')
        var bestLen = -1
        var best = Decision.ALLOW
        for (r in blockRules) {
            if (matches(h, r) && r.length > bestLen) {
                bestLen = r.length
                best = Decision.BLOCK
            }
        }
        for (r in allowRules) {
            if (matches(h, r) && r.length > bestLen) {
                bestLen = r.length
                best = Decision.ALLOW
            } else if (matches(h, r) && r.length == bestLen) {
                best = Decision.ALLOW
            }
        }
        return best
    }

    /** 规则是「域本身或其后缀」，例如规则 `jd.com` 命中 `jd.com` 与 `img.jd.com`。 */
    private fun matches(host: String, rule: String): Boolean =
        host == rule || host.endsWith("." + rule)

    val blockCount: Int get() = blockRules.size
    val allowCount: Int get() = allowRules.size
    val totalCount: Int get() = blockRules.size + allowRules.size

    companion object {
        private const val ASSET_NAME = "rules.txt"

        /**
         * 自检用的广告域清单。
         *
         * 挑的是各家的主通道 + 之前漏过的兄弟域，
         * 覆盖腾讯 / 京东 / 优帆 / 天目 / 百度 / 快手 / 穿山甲 / OPPO。
         * 规则要是漏了哪个，自检会报出来。
         */
        val SELF_CHECK_HOSTS = listOf(
            "mi.gdt.qq.com",            // 腾讯广点通
            "gdt.qq.com",               // 腾讯广点通（父域）
            "sdk.e.qq.com",             // 腾讯广点通 SDK 主域
            "ugdtimg.com",              // 腾讯素材图床
            "gdtimg.com",               // 腾讯广告审核页 / 片尾卡（兄弟域）
            "imtt.dd.qq.com",           // 腾讯广告下载 CDN
            "tencent-ssp.66mobi.com",   // 腾讯 SSP 落地页
            "janapi.jd.com",            // 京东 SDK
            "xlog.jd.com",              // 京东日志
            "dsp-x.jd.com",             // 京东广告投放
            "img1.360buyimg.com",       // 京东素材图床
            "adx-data.yfanads.com",     // 优帆 ADX（京东开屏就是它投的）
            "api.yfanads.com",          // 优帆
            "sdk.tianmu.mobi",          // 天目
            "mobads.baidu.com",         // 百度联盟
            "api-access.pangolin-sdk-toutiao.com",  // 穿山甲
            "open.e.kuaishou.com",      // 快手
            "uapi.ads.heytapmobi.com",  // OPPO
        )

        /** 单元测试用：直接给规则列表，绕开 assets 依赖。 */
        internal fun forTest(block: List<String>, allow: List<String>): RuleSet =
            RuleSet(block.toList(), allow.toList())

        /** 空规则：什么都不拦。加载失败时的兜底。 */
        fun empty(): RuleSet = RuleSet(emptyList(), emptyList())

        fun load(context: Context): RuleSet {
            return parse(context.assets.open(ASSET_NAME).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
            })
        }

        /**
         * 解析一段规则文本。
         *
         * 内置规则和云端规则走的是同一个入口 —— 语法一样，
         * 不然云端那份出了岔子，症状会很难查。
         */
        fun parse(text: String): RuleSet {
            val block = ArrayList<String>()
            val allow = ArrayList<String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                when {
                    line.isEmpty() -> Unit
                    line.startsWith("#") || line.startsWith("!") -> Unit
                    line.startsWith("@@||") -> {
                        val host = line.removePrefix("@@||").removeSuffix("^").trim().lowercase()
                        if (host.isNotEmpty()) allow.add(host)
                    }
                    line.startsWith("||") -> {
                        val host = line.removePrefix("||").removeSuffix("^").trim().lowercase()
                        if (host.isNotEmpty()) block.add(host)
                    }
                    else -> Unit
                }
            }
            // 长规则先匹配，命中即返回
            block.sortByDescending { it.length }
            allow.sortByDescending { it.length }
            return RuleSet(block, allow)
        }
    }
}
