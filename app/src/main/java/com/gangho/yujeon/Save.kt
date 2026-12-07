package com.gangho.yujeon

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 영구 진행(Meta)을 SharedPreferences에 JSON으로 저장 (기획서 31장: 비급·기록·해금은 회귀 후에도 유지) */
object Save {
    private const val PREF = "gangho_save"
    private const val KEY = "meta"

    fun save(ctx: Context, m: Meta) {
        val o = JSONObject()
        o.put("maseok", m.maseok); o.put("scrolls", m.scrolls)
        o.put("atkLv", m.atkLv); o.put("hpLv", m.hpLv)
        o.put("school", m.school.name); o.put("rep", m.reputation)
        o.put("sectId", m.sectId ?: ""); o.put("sectLv", m.sectLv)
        o.put("dojoLv", m.dojoLv); o.put("supplyLv", m.supplyLv)
        o.put("cleared", m.clearedMax); o.put("injury", m.injuryNext)
        o.put("dead", m.deadDisciples)
        val arr = JSONArray()
        for (d in m.disciples) {
            val j = JSONObject()
            j.put("n", d.name); j.put("s", d.school.name); j.put("p", d.personality)
            j.put("pw", d.power); j.put("m", d.morale); j.put("i", d.injured)
            j.put("a", d.affinity); j.put("al", d.alive)
            arr.put(j)
        }
        o.put("disciples", arr)
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
    }

    fun load(ctx: Context): Meta {
        val m = Meta()
        val s = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null) ?: return m
        try {
            val o = JSONObject(s)
            m.maseok = o.optInt("maseok"); m.scrolls = o.optInt("scrolls")
            m.atkLv = o.optInt("atkLv"); m.hpLv = o.optInt("hpLv")
            m.school = School.valueOf(o.optString("school", "SWORD"))
            m.reputation = o.optInt("rep")
            m.sectId = o.optString("sectId", "").ifEmpty { null }
            m.sectLv = o.optInt("sectLv"); m.dojoLv = o.optInt("dojoLv"); m.supplyLv = o.optInt("supplyLv")
            m.clearedMax = o.optInt("cleared"); m.injuryNext = o.optBoolean("injury")
            m.deadDisciples = o.optInt("dead")
            val arr = o.optJSONArray("disciples") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val j = arr.getJSONObject(i)
                m.disciples.add(
                    Disciple(
                        j.getString("n"), School.valueOf(j.getString("s")), j.getString("p"),
                        j.getInt("pw"), j.getInt("m"), j.getBoolean("i"), j.getInt("a"), j.getBoolean("al")
                    )
                )
            }
        } catch (e: Exception) { return Meta() }
        return m
    }

    fun reset(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
