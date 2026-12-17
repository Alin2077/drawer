package com.chouti.drawer

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 规则求值与执行，和网页里的 fireRule 保持同一套逻辑。 */
object RuleEngine {
    data class Outcome(val fired: Boolean, val title: String, val text: String, val reason: String)

    fun evaluate(c: Context, rule: JSONObject): Outcome {
        val action = rule.optJSONObject("action")
            ?: return Outcome(false, "", "", "规则没有动作")
        return when (action.optString("type")) {
            "NOTIFY_ITEM" -> notifyItem(c, rule, action)
            "NOTIFY" -> Outcome(
                true,
                action.optString("title", "").ifEmpty { "提醒" },
                action.optString("text", ""),
                ""
            )
            "OPEN_APP" -> Outcome(
                true,
                "打开应用",
                action.optString("appName", "").ifEmpty { action.optString("packageName", "") },
                ""
            )
            else -> Outcome(false, "", "", "未知的动作类型")
        }
    }

    private fun notifyItem(c: Context, rule: JSONObject, action: JSONObject): Outcome {
        val ids = action.optJSONArray("itemIds") ?: JSONArray()
        val skipIfLent = rule.optJSONObject("condition")?.optBoolean("skipIfLent", false) ?: false
        val all = ArrayList<JSONObject>()
        for (i in 0 until ids.length()) {
            val it = Store.item(c, ids.optString(i)) ?: continue
            all.add(it)
        }
        if (all.isEmpty()) return Outcome(false, "", "", "没有选中任何物品")
        val skip = if (skipIfLent) all.filter { it.optString("borrower", "").isNotEmpty() } else emptyList()
        val use = all.filter { !skip.contains(it) }
        if (use.isEmpty()) return Outcome(false, "", "", "选中的物品都已借出，整条跳过")

        val title = action.optString("text", "").ifEmpty { "记得带上" }
        val sb = StringBuilder()
        for (it in use) {
            sb.append(it.optString("name"))
                .append(" · ")
                .append(Store.placeName(c, it.optString("placeId")))
                .append('\n')
        }
        var text = sb.toString().trimEnd()
        if (skip.isNotEmpty()) {
            text += "\n（已借出，跳过 " + skip.joinToString("、") { it.optString("name") } + "）"
        }
        return Outcome(true, title, text, "")
    }

    /** 后台触发：跑规则、记一条记录、发通知。 */
    fun fire(c: Context, rule: JSONObject) {
        val id = rule.optString("id")
        val name = rule.optString("name", "").ifEmpty { "未命名规则" }
        val o = evaluate(c, rule)
        val log = JSONObject()
            .put("id", UUID.randomUUID().toString().replace("-", "").take(8))
            .put("ruleId", id)
            .put("ruleName", name)
            .put("at", System.currentTimeMillis())
            .put("fired", o.fired)
            .put("reason", o.reason)
            .put("title", o.title)
            .put("text", o.text)
            .put("simulated", false)
        Store.addLog(c, log)
        if (!o.fired) return

        val action = rule.optJSONObject("action")
        if (action?.optString("type") == "OPEN_APP") {
            val pkg = action.optString("packageName", "")
            Notifier.openApp(c, o.title, o.text, pkg, hasLaunchIntent(c, pkg))
        } else {
            Notifier.show(c, o.title, o.text)
        }
    }

    fun hasLaunchIntent(c: Context, pkg: String): Boolean =
        pkg.isNotEmpty() && c.packageManager.getLaunchIntentForPackage(pkg) != null

    fun launchApp(c: Context, pkg: String): Boolean {
        if (!hasLaunchIntent(c, pkg)) return false
        val i = c.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            c.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }
}
