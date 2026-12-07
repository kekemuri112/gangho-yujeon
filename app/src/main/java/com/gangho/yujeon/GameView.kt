package com.gangho.yujeon

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.cos
import kotlin.random.Random

/**
 * 화면 전체를 관리하는 단일 View (외부 라이브러리 없음).
 * 논리 해상도: 높이 360 고정, 폭은 화면 비율에 맞춰 가변.
 */
class GameView(private val ctx: Context) : View(ctx) {

    private enum class Scr { TOWN, GATE_SELECT, APPROVAL, SECT, COMBAT, PATH, RESULT, MSG }

    private class Btn(val r: RectF, val act: () -> Unit)

    /** 한 번의 게이트 공략 (로그라이크 1회분) */
    private class Run(val grade: GateGrade, val player: Player, val atkMul: Float, val totalRooms: Int) {
        var roomNo = 0
        var maseok = 0f
        var scrolls = 0
        var combat: Combat? = null
        var options: List<RoomType> = emptyList()
        var buffTaken = false
        var banner = ""
        var bannerT = 0f
        var collected = false
        var clearDelay = 0f
        var forced = false
    }

    private val meta = Save.load(ctx)
    private var scr = Scr.TOWN
    private var run: Run? = null
    private var pendingGrade: GateGrade = GateGrade.WHITE
    private var dispatchMode = false
    private var msgLines: List<String> = emptyList()
    private var msgBack = Scr.TOWN
    private var resultLines: List<String> = emptyList()
    private var resultMaseok = 0
    private var resultScrolls = 0

    private val rnd = Random(System.nanoTime())
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val btns = mutableListOf<Btn>()
    private val held = HashMap<Int, Int>()
    private var last = 0L
    private var sc = 1f
    private var vw = 640f

    fun persist() = Save.save(ctx, meta)

    // ------------------------------------------------------------------ 파생 수치
    private fun maxHp() = 100f + meta.hpLv * 12 + meta.sectLv * 6 + meta.supplyLv * 5
    private fun atkMul() = 1f + meta.atkLv * 0.08f + meta.sectLv * 0.02f
    private fun myPower() = 40 + meta.atkLv * 10 + meta.hpLv * 8 + meta.sectLv * 8
    private fun absorbCost(lv: Int) = 10 + lv * 8
    private fun sectName() = Sects.list.firstOrNull { it.id == meta.sectId }?.name

    // ------------------------------------------------------------------ 메인 루프
    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else min(0.05f, (now - last) / 1e9f)
        last = now
        sc = height / 360f
        vw = width / sc
        btns.clear()
        c.save()
        c.scale(sc, sc)
        when (scr) {
            Scr.TOWN -> drawTown(c)
            Scr.GATE_SELECT -> drawGateSelect(c)
            Scr.APPROVAL -> drawApproval(c)
            Scr.SECT -> drawSect(c)
            Scr.COMBAT -> { updateCombat(dt); drawCombat(c) }
            Scr.PATH -> drawPath(c)
            Scr.RESULT -> drawResult(c)
            Scr.MSG -> drawMsg(c)
        }
        c.restore()
        postInvalidateOnAnimation()
    }

    // ------------------------------------------------------------------ 그리기 도우미
    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int = Color.WHITE,
                    align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false) {
        tp.textSize = size; tp.color = col; tp.textAlign = align; tp.isFakeBoldText = bold
        c.drawText(s, x, y, tp)
    }

    private fun rect(c: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int) {
        fp.style = Paint.Style.FILL; fp.color = col
        c.drawRect(x, y, x + w, y + h, fp)
    }

    private fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, ratio: Float, col: Int) {
        rect(c, x, y, w, h, Color.argb(160, 0, 0, 0))
        rect(c, x, y, w * ratio.coerceIn(0f, 1f), h, col)
    }

    private fun btn(c: Canvas, x: Float, y: Float, w: Float, h: Float, label: String,
                    sub: String? = null, enabled: Boolean = true,
                    fill: Int = Color.rgb(78, 62, 48), act: () -> Unit) {
        fp.style = Paint.Style.FILL
        fp.color = if (enabled) fill else Color.rgb(50, 50, 50)
        c.drawRoundRect(RectF(x, y, x + w, y + h), 8f, 8f, fp)
        fp.style = Paint.Style.STROKE; fp.strokeWidth = 1.5f
        fp.color = if (enabled) Color.rgb(210, 180, 120) else Color.GRAY
        c.drawRoundRect(RectF(x, y, x + w, y + h), 8f, 8f, fp)
        val col = if (enabled) Color.WHITE else Color.GRAY
        if (sub == null) txt(c, label, x + w / 2, y + h / 2 + 6f, 16f, col, Paint.Align.CENTER, true)
        else {
            txt(c, label, x + w / 2, y + h / 2 - 2f, 15f, col, Paint.Align.CENTER, true)
            txt(c, sub, x + w / 2, y + h / 2 + 14f, 11f, if (enabled) Color.rgb(220, 205, 170) else Color.GRAY, Paint.Align.CENTER)
        }
        if (enabled) btns.add(Btn(RectF(x, y, x + w, y + h), act))
    }

    private fun mountains(c: Canvas, off: Float, baseY: Float, amp: Float, col: Int, seed: Float) {
        val p = Path()
        p.moveTo(0f, 360f)
        var x = 0f
        while (x <= vw + 40f) {
            val y = baseY - amp * (0.5f + 0.5f * sin((x + off) * 0.011f + seed) * cos((x + off) * 0.0041f + seed * 2f))
            p.lineTo(x, y); x += 40f
        }
        p.lineTo(vw + 40f, 360f); p.close()
        fp.style = Paint.Style.FILL; fp.color = col
        c.drawPath(p, fp)
    }

    private fun menuBg(c: Canvas, tint: Int = Color.rgb(226, 220, 205)) {
        rect(c, 0f, 0f, vw, 360f, tint)
        mountains(c, 0f, 250f, 90f, Color.argb(120, 120, 130, 120), 1f)
        mountains(c, 300f, 290f, 70f, Color.argb(150, 80, 90, 85), 3f)
        rect(c, 0f, 0f, vw, 360f, Color.argb(150, 20, 18, 16))
    }

    private fun title(c: Canvas, s: String) {
        txt(c, s, 20f, 34f, 24f, Color.rgb(240, 220, 170), bold = true)
    }

    // ------------------------------------------------------------------ 거점(객잔)
    private fun drawTown(c: Canvas) {
        menuBg(c)
        title(c, "객잔 — 거점")
        val sect = sectName()
        txt(c, "소속: " + (sect ?: "독립 무림인"), 20f, 62f, 15f)
        txt(c, "마석 ${meta.maseok}   비급 조각 ${meta.scrolls}   평판 ${meta.reputation}", 20f, 84f, 15f, Color.rgb(160, 225, 255))
        txt(c, "무공 계열: ${meta.school.label}", 20f, 112f, 15f)
        val k = Kits.of(meta.school)
        txt(c, "기본 ${k.basic.name} / 무공 ${k.skill1.name}, ${k.skill2.name} / 필살 ${k.ultimate.name}", 20f, 132f, 12f, Color.LTGRAY)
        txt(c, "공격 Lv ${meta.atkLv} (x${"%.2f".format(atkMul())})   체력 Lv ${meta.hpLv} (최대 ${maxHp().toInt()})", 20f, 160f, 14f)
        txt(c, "예상 전력 ${myPower()}   최고 클리어 ${if (meta.clearedMax == 0) "없음" else meta.clearedMax.toString() + "급"}", 20f, 182f, 14f)
        if (meta.injuryNext) txt(c, "※ 귀환부 위급 사용의 후유증: 다음 출정 시 체력 -20%", 20f, 206f, 12f, Color.rgb(255, 150, 120))
        txt(c, "게이트에서 얻은 마석은 개인에게 흡수하거나 문파에 투자합니다.", 20f, 330f, 12f, Color.LTGRAY)

        val bx = vw - 270f
        val bw = 250f
        var y = 50f
        btn(c, bx, y, bw, 40f, "게이트 출정", "등급을 고르고 직접 공략") { dispatchMode = false; scr = Scr.GATE_SELECT }
        y += 46f
        btn(c, bx, y, bw, 40f, if (meta.sectId == null) "문파 (가입 / 정보)" else "문파 관리", sectName()) { scr = Scr.SECT }
        y += 46f
        val ac = absorbCost(meta.atkLv)
        btn(c, bx, y, bw, 40f, "마석 흡수: 공격 강화", "비용 $ac", meta.maseok >= ac) {
            meta.maseok -= ac; meta.atkLv++; persist()
        }
        y += 46f
        val hc = absorbCost(meta.hpLv)
        btn(c, bx, y, bw, 40f, "마석 흡수: 체력 강화", "비용 $hc", meta.maseok >= hc) {
            meta.maseok -= hc; meta.hpLv++; persist()
        }
        y += 46f
        btn(c, bx, y, bw, 40f, "무공 계열 변경", "현재 ${meta.school.label}") {
            meta.school = School.values()[(meta.school.ordinal + 1) % School.values().size]; persist()
        }
        y += 46f
        btn(c, bx, y, 120f, 34f, "저장", null, true) { persist(); toast("저장되었습니다.") }
        btn(c, bx + 130f, y, 120f, 34f, "초기화", null, true, Color.rgb(110, 40, 40)) {
            Save.reset(ctx); resetMeta(); toast("진행 데이터를 초기화했습니다.")
        }
    }

    private fun resetMeta() {
        val m = Meta()
        meta.maseok = m.maseok; meta.scrolls = m.scrolls; meta.atkLv = 0; meta.hpLv = 0
        meta.school = School.SWORD; meta.reputation = 0; meta.sectId = null; meta.sectLv = 0
        meta.dojoLv = 0; meta.supplyLv = 0; meta.clearedMax = 0; meta.injuryNext = false
        meta.disciples.clear(); meta.deadDisciples = 0
    }

    private fun toast(s: String) {
        msgLines = listOf(s); msgBack = scr; scr = Scr.MSG
    }

    // ------------------------------------------------------------------ 게이트 선택 / 출정 승인
    private fun drawGateSelect(c: Canvas) {
        menuBg(c)
        title(c, if (dispatchMode) "문파원 파견 — 게이트 선택" else "게이트 선택")
        txt(c, "색상 = 위험도. 권장 전력과 내 전력을 비교해 출정 여부를 판단하세요.", 20f, 56f, 13f, Color.LTGRAY)
        val n = GateGrade.values().size
        val gap = 8f
        val w = (vw - 40f - gap * (n - 1)) / n
        for ((i, g) in GateGrade.values().withIndex()) {
            val x = 20f + i * (w + gap)
            val locked = g.grade > meta.clearedMax + 1
            val col = if (locked) Color.rgb(45, 45, 45) else g.color
            rect(c, x, 76f, w, 200f, col)
            val dark = g == GateGrade.WHITE || g == GateGrade.YELLOW
            val tc = if (dark) Color.rgb(30, 30, 30) else Color.WHITE
            txt(c, g.label, x + w / 2, 104f, 16f, tc, Paint.Align.CENTER, true)
            txt(c, g.desc, x + w / 2, 128f, 12f, tc, Paint.Align.CENTER)
            val pw = if (dispatchMode) partyPower() else myPower()
            txt(c, "권장 전력 ${g.power}", x + w / 2, 160f, 13f, tc, Paint.Align.CENTER)
            txt(c, (if (dispatchMode) "파티 " else "내 ") + "전력 $pw", x + w / 2, 180f, 13f, tc, Paint.Align.CENTER)
            txt(c, "보상 x${"%.1f".format(g.rewardMul)}", x + w / 2, 200f, 13f, tc, Paint.Align.CENTER)
            if (locked) txt(c, "잠김", x + w / 2, 236f, 14f, Color.GRAY, Paint.Align.CENTER, true)
            else btn(c, x + 6f, 226f, w - 12f, 38f, if (dispatchMode) "파견" else "입장") {
                if (dispatchMode) doDispatch(g) else tryEnter(g)
            }
        }
        btn(c, 20f, 300f, 120f, 40f, "뒤로") { scr = if (dispatchMode) Scr.SECT else Scr.TOWN }
    }

    private fun tryEnter(g: GateGrade) {
        pendingGrade = g
        // 기획서 21장: 문파 소속 시 실력 부족하면 출정 제한 (강행 가능, 책임은 플레이어)
        if (meta.sectId != null && myPower() < g.power * 0.7f) scr = Scr.APPROVAL
        else startRun(g, false)
    }

    private fun drawApproval(c: Canvas) {
        menuBg(c)
        title(c, "문파의 출정 제한")
        val g = pendingGrade
        txt(c, "${sectName()}: \"${g.label} 게이트는 지금의 실력으로는 무리일세.\"", 20f, 80f, 16f)
        txt(c, "내 전력 ${myPower()} / 권장 ${g.power} (70% 미만이면 출정 제한)", 20f, 106f, 14f, Color.LTGRAY)
        txt(c, "강행 시 책임은 본인에게 있습니다:", 20f, 146f, 14f, Color.rgb(255, 200, 150))
        txt(c, "· 지원 부족으로 시작 체력 -25%", 30f, 170f, 14f)
        txt(c, "· 문파 내 신뢰도(평판) -10", 30f, 190f, 14f)
        txt(c, "· 동행 문파원·지원 장비·비급 조각 유실 위험 (확장 예정)", 30f, 210f, 14f)
        btn(c, 20f, 260f, 200f, 44f, "출정 강행", null, true, Color.rgb(120, 40, 40)) {
            meta.reputation = max(0, meta.reputation - 10); startRun(g, true)
        }
        btn(c, 240f, 260f, 200f, 44f, "취소") { scr = Scr.GATE_SELECT }
    }

    // ------------------------------------------------------------------ 문파
    private fun eligibleToJoin() = meta.reputation >= 20 || meta.clearedMax >= 2

    private fun drawSect(c: Canvas) {
        menuBg(c)
        if (meta.sectId == null) {
            title(c, "문파 — 가입 제안")
            if (eligibleToJoin()) txt(c, "당신의 명성을 들은 문파들이 초청장을 보내왔습니다.", 20f, 58f, 14f)
            else txt(c, "가입 조건: 평판 20 이상 또는 2급(노란색) 게이트 공략  (현재 평판 ${meta.reputation})", 20f, 58f, 14f, Color.rgb(255, 200, 150))
            val n = Sects.list.size
            val gap = 10f
            val w = (vw - 40f - gap * (n - 1)) / n
            for ((i, s) in Sects.list.withIndex()) {
                val x = 20f + i * (w + gap)
                rect(c, x, 80f, w, 190f, Color.argb(190, 40, 34, 28))
                txt(c, s.name, x + w / 2, 108f, 18f, Color.rgb(240, 220, 170), Paint.Align.CENTER, true)
                txt(c, s.side, x + w / 2, 130f, 13f, Color.LTGRAY, Paint.Align.CENTER)
                txt(c, s.philosophy, x + w / 2, 156f, 12f, Color.WHITE, Paint.Align.CENTER)
                txt(c, "특화: ${s.bonusSchool.label}", x + w / 2, 178f, 12f, Color.LTGRAY, Paint.Align.CENTER)
                btn(c, x + 10f, 210f, w - 20f, 40f, "가입", null, eligibleToJoin()) { joinSect(s) }
            }
        } else {
            val s = Sects.list.first { it.id == meta.sectId }
            title(c, "문파 관리 — ${s.name}")
            txt(c, s.philosophy, 20f, 56f, 13f, Color.LTGRAY)
            txt(c, "마석 ${meta.maseok}   비급 조각 ${meta.scrolls}   평판 ${meta.reputation}", 20f, 78f, 14f, Color.rgb(160, 225, 255))

            // 시설 투자 (기획서 18·20장: 마석 문파 투자)
            val x = 20f
            val sc1 = 15 + meta.sectLv * 12
            btn(c, x, 92f, 200f, 38f, "문파 상징물 Lv${meta.sectLv}", "투자 $sc1", meta.maseok >= sc1) {
                meta.maseok -= sc1; meta.sectLv++; persist()
            }
            val dc = 20 + meta.dojoLv * 15
            btn(c, x, 136f, 200f, 38f, "수련장 Lv${meta.dojoLv}", "확장 $dc", meta.maseok >= dc) {
                meta.maseok -= dc; meta.dojoLv++; persist()
            }
            val uc = 20 + meta.supplyLv * 15
            btn(c, x, 180f, 200f, 38f, "보급소 Lv${meta.supplyLv}", "확장 $uc", meta.maseok >= uc) {
                meta.maseok -= uc; meta.supplyLv++; persist()
            }
            val alive = meta.disciples.count { it.alive }
            btn(c, x, 224f, 200f, 34f, "제자 훈련", "비용 10", meta.maseok >= 10 && alive > 0) {
                meta.maseok -= 10
                for (d in meta.disciples) if (d.alive && !d.injured) { d.power += 2 + meta.dojoLv; d.morale = min(100, d.morale + 5); d.affinity += 1 }
                persist()
            }
            btn(c, x, 262f, 200f, 34f, "부상 치료", "비용 8", meta.maseok >= 8 && meta.disciples.any { it.alive && it.injured }) {
                meta.maseok -= 8
                for (d in meta.disciples) if (d.alive) d.injured = false
                persist()
            }
            btn(c, x, 300f, 96f, 34f, "제자 모집", "30", meta.maseok >= 30 && alive < 6) { recruit() }
            btn(c, x + 104f, 300f, 96f, 34f, "문파원 파견") { dispatchMode = true; scr = Scr.GATE_SELECT }

            // 제자 목록
            val lx = 240f
            txt(c, "문파원 (사망 ${meta.deadDisciples}명)", lx, 110f, 15f, Color.rgb(240, 220, 170), bold = true)
            var y = 134f
            for (d in meta.disciples) {
                val st = if (!d.alive) "사망" else if (d.injured) "부상" else "건재"
                val col = if (!d.alive) Color.GRAY else if (d.injured) Color.rgb(255, 170, 130) else Color.WHITE
                txt(c, "${d.name} [${d.school.label}] 전력${d.power} 사기${d.morale} 친밀${d.affinity} · $st", lx, y, 13f, col)
                txt(c, d.personality, lx + 14f, y + 15f, 11f, Color.LTGRAY)
                y += 36f
                if (y > 330f) break
            }
            txt(c, "※ 문파원 사망은 영구 손실입니다. 파견 전 전력과 상성을 확인하세요.", lx, 350f, 11f, Color.rgb(255, 200, 150))
        }
        btn(c, vw - 130f, 10f, 110f, 34f, "뒤로") { scr = Scr.TOWN }
    }

    private fun joinSect(s: Sect) {
        meta.sectId = s.id
        val names = when (s.id) {
            "sorim" -> listOf("혜명(慧明)", "법정(法正)", "원각(圓覺)")
            "wudang" -> listOf("청운(靑雲)", "현석(玄石)", "도연(道緣)")
            else -> listOf("독고린", "막야", "백리상")
        }
        val traits = listOf("과묵하고 성실한 사형", "호승심이 강한 동문", "눈치가 빠르고 온화한 사제")
        val schools = School.values()
        meta.disciples.clear()
        for (i in 0..2) {
            val sch = if (i == 0) s.bonusSchool else schools[(s.bonusSchool.ordinal + i) % schools.size]
            meta.disciples.add(Disciple(names[i], sch, traits[i], 25 + rnd.nextInt(10) + if (s.side == "사파") 8 else 0))
        }
        meta.reputation += 5
        persist()
        msgLines = listOf("${s.name}에 입문했습니다.", "동문 ${names.joinToString(", ")}과(와) 인연을 맺었습니다.", "문파 가입으로 문파 시설·제자 파견이 열렸습니다.")
        msgBack = Scr.SECT; scr = Scr.MSG
    }

    private fun recruit() {
        meta.maseok -= 30
        val pool = listOf("무진", "설화", "강우", "담이", "태건", "서린", "하윤", "도겸")
        val used = meta.disciples.map { it.name }
        val name = (pool - used.toSet()).randomOrNull(rnd) ?: "신입${rnd.nextInt(99)}"
        val sch = School.values()[rnd.nextInt(3)]
        meta.disciples.add(Disciple(name, sch, "새로 들어온 신입 제자", 15 + rnd.nextInt(10) + meta.dojoLv * 2))
        persist()
    }

    private fun partyPower(): Int {
        val party = meta.disciples.filter { it.alive && !it.injured }.sortedByDescending { it.power }.take(3)
        return party.sumOf { (it.power * (0.6f + it.morale / 250f)).toInt() }
    }

    /** 기획서 23장: 단순 합산이 아니라 계열 상성·사기·부상·조합을 반영하는 자동 공략 */
    private fun doDispatch(g: GateGrade) {
        val party = meta.disciples.filter { it.alive && !it.injured }.sortedByDescending { it.power }.take(3)
        if (party.isEmpty()) { msgLines = listOf("파견 가능한 제자가 없습니다. (부상·사망 제외)"); msgBack = Scr.SECT; scr = Scr.MSG; return }
        val weak = School.values()[rnd.nextInt(3)]
        var pw = 0f
        for (d in party) {
            var v = d.power * (0.6f + d.morale / 250f)
            if (d.school == weak) v *= 1.25f
            pw += v
        }
        if (party.map { it.school }.toSet().size >= 3) pw *= 1.1f
        pw *= 1f + 0.04f * meta.dojoLv
        val need = g.power * (0.8f + rnd.nextFloat() * 0.4f)
        val ratio = pw / need
        val lines = mutableListOf<String>()
        lines.add("${g.label} 게이트 파견 — 파티: ${party.joinToString(", ") { it.name }}")
        lines.add("게이트 특성: ${weak.label}에 약함 / 파티 ${pw.toInt()} vs 요구 ${need.toInt()}")
        var reward = 0f
        when {
            ratio >= 1.2f -> {
                lines.add("대성공! 피해 없이 게이트를 정리했습니다.")
                reward = 8f * g.rewardMul
                party.forEach { it.morale = min(100, it.morale + 8); it.affinity += 3 }
            }
            ratio >= 0.9f -> {
                lines.add("성공. 일부가 부상을 입었습니다.")
                reward = 6.5f * g.rewardMul
                party.forEach { if (rnd.nextFloat() < 0.3f) { it.injured = true; lines.add("  ${it.name} 부상") }; it.morale = min(100, it.morale + 3) }
            }
            ratio >= 0.6f -> {
                lines.add("실패 — 후퇴했습니다. 다수가 부상.")
                reward = 2.4f * g.rewardMul
                party.forEach { if (rnd.nextFloat() < 0.6f) { it.injured = true; lines.add("  ${it.name} 부상") }; it.morale = max(0, it.morale - 8) }
            }
            else -> {
                lines.add("참패! 문파원이 목숨을 잃을 수 있습니다.")
                meta.reputation = max(0, meta.reputation - 5)
                for (d in party) {
                    if (rnd.nextFloat() < 0.4f) {
                        d.alive = false; meta.deadDisciples++; lines.add("  ${d.name} 전사 — 영구 손실")
                    } else { d.injured = true; lines.add("  ${d.name} 중상") }
                    d.morale = max(0, d.morale - 15)
                }
            }
        }
        meta.maseok += reward.toInt()
        if (reward > 0) lines.add("마석 +${reward.toInt()}")
        persist()
        msgLines = lines; msgBack = Scr.SECT; scr = Scr.MSG
    }

    // ------------------------------------------------------------------ 게이트 진행
    private fun startRun(g: GateGrade, forced: Boolean) {
        var hp = maxHp()
        if (meta.injuryNext) { hp *= 0.8f; meta.injuryNext = false }
        if (forced) hp *= 0.75f
        val p = Player(Kits.of(meta.school), hp)
        val total = 3 + (g.grade + 1) / 2 + 1   // 일반 방들 + 보스방
        val r = Run(g, p, atkMul(), total)
        r.forced = forced
        run = r
        enterRoom(RoomType.NORMAL)
    }

    private fun enterRoom(t: RoomType) {
        val r = run ?: return
        val p = r.player
        var ambush = false
        var msg = ""
        when (t) {
            RoomType.REST -> {
                p.hp = min(p.maxHp, p.hp + p.maxHp * 0.35f); p.ne = p.maxNe
                msg = "잠시 숨을 고른다. 체력 35% 회복"
            }
            RoomType.EVENT -> when (rnd.nextInt(4)) {
                0 -> { val s = 1 + rnd.nextInt(2); r.scrolls += s; p.atkBuff += 0.1f; msg = "고수의 유해를 발견! 비급 조각 +$s, 임시 공격 +10%" }
                1 -> { p.ne = p.maxNe; p.hp = min(p.maxHp, p.hp + p.maxHp * 0.15f); msg = "은거 고수의 가르침 — 내공 충전, 체력 15% 회복" }
                2 -> { ambush = true; msg = "함정이다! 매복한 정예 요괴가 덮쳐온다" }
                else -> { val m = 8f * r.grade.rewardMul; r.maseok += m; p.hp = max(1f, p.hp - p.maxHp * 0.15f); msg = "마석이 변질되어 폭주 — 마석 +${m.toInt()}, 체력 15% 손실" }
            }
            else -> {}
        }
        // 방 상태 초기화
        p.x = 120f; p.z = 0f; p.vz = 0f; p.act = 0f; p.pending = null; p.dodgeT = 0f
        p.blocking = false; p.talisman = 0f; p.stunned = 0f; p.invuln = 0.5f
        r.combat = Combat(r.grade, t, p, r.atkMul, ambush)
        r.roomNo++
        r.collected = false; r.clearDelay = 0f
        r.banner = t.label + if (msg.isNotEmpty()) "\n$msg" else ""
        r.bannerT = 3f
        held.clear()
        scr = Scr.COMBAT
    }

    private fun updateCombat(dt: Float) {
        val r = run ?: return
        val cb = r.combat ?: return
        r.bannerT = max(0f, r.bannerT - dt)
        var mv = 0
        var blk = false
        for (v in held.values) { if (v == 0) mv -= 1; if (v == 1) mv += 1; if (v == 2) blk = true }
        mv = mv.coerceIn(-1, 1)
        cb.update(dt, mv, blk)

        if (cb.dead) { finishRun(dead = true); return }
        if (cb.escaped) { finishRun(dead = false, escapedWounded = r.player.hp < r.player.maxHp * 0.3f); return }
        if (cb.cleared) {
            if (!r.collected) { r.collected = true; r.maseok += cb.maseok; r.scrolls += cb.scrolls }
            r.clearDelay += dt
            if (r.clearDelay > 1.2f) {
                if (r.roomNo >= r.totalRooms) { finishRun(dead = false, cleared = true); return }
                // 다음 경로 선택 (보스 직전에는 선택지 없이 보스방)
                if (r.roomNo == r.totalRooms - 1) { enterRoom(RoomType.BOSS); return }
                val pool = mutableListOf(RoomType.NORMAL, RoomType.ELITE, RoomType.REST, RoomType.EVENT)
                pool.shuffle(rnd)
                r.options = pool.take(2)
                r.buffTaken = false
                held.clear()
                scr = Scr.PATH
            }
        }
    }

    /** 기획서 13·31장: 귀환 / 사망 / 클리어 결과 정산 */
    private fun finishRun(dead: Boolean, escapedWounded: Boolean = false, cleared: Boolean = false) {
        val r = run ?: return
        val lines = mutableListOf<String>()
        var m = r.maseok
        var s = r.scrolls
        when {
            dead -> {
                lines.add("치명상을 입고 쓰러졌다… 귀환부를 쓸 틈조차 없었다.")
                lines.add("획득한 마석을 모두 잃었다. (비급·기록은 유지)")
                m = 0f
            }
            cleared -> {
                lines.add("${r.grade.label} 게이트 보스를 처치했다!")
                m *= 1.2f; lines.add("클리어 보너스: 마석 +20%")
                meta.clearedMax = max(meta.clearedMax, r.grade.grade)
                val rep = r.grade.grade * 8
                meta.reputation += rep; lines.add("평판 +$rep")
            }
            escapedWounded -> {
                lines.add("위급한 순간 귀환부를 찢고 간신히 탈출했다.")
                m *= 0.7f; lines.add("대가: 마석 30% 유실, 다음 출정 시 체력 -20%")
                meta.injuryNext = true
            }
            else -> lines.add("귀환부를 사용해 무사히 거점으로 복귀했다.")
        }
        resultMaseok = m.toInt(); resultScrolls = s
        meta.maseok += resultMaseok; meta.scrolls += resultScrolls
        lines.add("획득: 마석 $resultMaseok / 비급 조각 $resultScrolls")
        resultLines = lines
        run = null
        persist()
        scr = Scr.RESULT
    }

    private fun drawPath(c: Canvas) {
        val r = run ?: return
        menuBg(c, r.grade.color)
        title(c, "경로 선택 — ${r.grade.label} (${r.roomNo}/${r.totalRooms} 구역 완료)")
        txt(c, "지금까지 획득: 마석 ${r.maseok.toInt()} / 비급 조각 ${r.scrolls}   체력 ${r.player.hp.toInt()}/${r.player.maxHp.toInt()}", 20f, 58f, 14f, Color.rgb(160, 225, 255))

        txt(c, "임시 강화 (1회):", 20f, 92f, 14f, Color.rgb(240, 220, 170), bold = true)
        val p = r.player
        val bw = 150f
        btn(c, 20f, 100f, bw, 40f, "공격 +10%", null, !r.buffTaken) { p.atkBuff += 0.1f; r.buffTaken = true }
        btn(c, 20f + bw + 8f, 100f, bw, 40f, "체력 회복 25%", null, !r.buffTaken) { p.hp = min(p.maxHp, p.hp + p.maxHp * 0.25f); r.buffTaken = true }
        btn(c, 20f + (bw + 8f) * 2, 100f, bw, 40f, "내공 충전·기세 +40", null, !r.buffTaken) { p.ne = p.maxNe; p.qi = min(100f, p.qi + 40f); r.buffTaken = true }

        txt(c, "다음 구역:", 20f, 176f, 14f, Color.rgb(240, 220, 170), bold = true)
        for ((i, o) in r.options.withIndex()) {
            btn(c, 20f + i * 258f, 186f, 250f, 60f, o.label, o.desc) { enterRoom(o) }
        }
        btn(c, 20f, 268f, 250f, 44f, "귀환부로 철수", "전리품을 안전하게 확보", true, Color.rgb(60, 90, 70)) {
            finishRun(dead = false)
        }
        txt(c, "(철수하지 않고 더 깊이 들어갈수록 위험과 보상이 커집니다)", 20f, 336f, 12f, Color.LTGRAY)
    }

    private fun drawResult(c: Canvas) {
        menuBg(c)
        title(c, "공략 결과")
        var y = 80f
        for (l in resultLines) { txt(c, l, 30f, y, 16f); y += 28f }
        btn(c, 30f, 300f, 200f, 44f, "객잔으로 돌아가기") { scr = Scr.TOWN }
    }

    private fun drawMsg(c: Canvas) {
        menuBg(c)
        var y = 80f
        for (l in msgLines) { txt(c, l, 30f, y, 16f); y += 28f }
        btn(c, 30f, 300f, 160f, 44f, "확인") { scr = msgBack }
    }

    // ------------------------------------------------------------------ 전투 화면
    private data class CB(val id: Int, val cx: Float, val cy: Float, val r: Float, val label: String)

    private fun combatButtons(): List<CB> = listOf(
        CB(0, 48f, 310f, 34f, "◀"), CB(1, 128f, 310f, 34f, "▶"), CB(2, 208f, 310f, 28f, "막기"),
        CB(3, vw - 62f, 292f, 40f, "공격"), CB(4, vw - 146f, 312f, 28f, "무공1"), CB(5, vw - 138f, 244f, 28f, "무공2"),
        CB(6, vw - 62f, 206f, 28f, "필살"), CB(7, vw - 222f, 300f, 28f, "점프"), CB(8, vw - 220f, 236f, 28f, "회피"),
        CB(9, vw - 34f, 40f, 24f, "귀환부")
    )

    private fun hitCombat(x: Float, y: Float): Int {
        for (b in combatButtons()) {
            val dx = x - b.cx; val dy = y - b.cy
            if (dx * dx + dy * dy <= (b.r + 8f) * (b.r + 8f)) return b.id
        }
        return -1
    }

    private fun drawCombat(c: Canvas) {
        val r = run ?: return
        val cb = r.combat ?: return
        val p = r.player

        // 배경: 산수화풍 + 게이트 색상 기운
        rect(c, 0f, 0f, vw, 360f, Color.rgb(222, 218, 204))
        rect(c, 0f, 0f, vw, 360f, Color.argb(60, Color.red(r.grade.color), Color.green(r.grade.color), Color.blue(r.grade.color)))
        val camX = (p.x - vw * 0.4f).coerceIn(0f, max(0f, ROOM_W - vw))
        mountains(c, camX * 0.2f, 230f, 100f, Color.argb(110, 110, 120, 115), 1f)
        mountains(c, camX * 0.5f, 270f, 80f, Color.argb(150, 70, 80, 78), 4f)
        rect(c, 0f, GROUND, vw, 360f - GROUND, Color.rgb(48, 42, 36))

        c.save()
        c.translate(-camX, 0f)

        // 적
        for (e in cb.enemies) {
            if (!e.alive) continue
            val bx = e.x - e.type.w / 2; val by = GROUND - e.type.h
            val base = when (e.type) { EType.GRUNT -> Color.rgb(100, 70, 120); EType.ELITE -> Color.rgb(140, 40, 50); EType.BOSS -> Color.rgb(25, 25, 30) }
            rect(c, bx, by, e.type.w, e.type.h, if (e.flash > 0f) Color.WHITE else base)
            if (e.type == EType.BOSS) {
                fp.style = Paint.Style.STROKE; fp.strokeWidth = 3f; fp.color = if (e.phase2) Color.RED else Color.rgb(150, 40, 40)
                c.drawRect(bx, by, bx + e.type.w, by + e.type.h, fp)
            }
            rect(c, e.x + e.facing * e.type.w * 0.2f - 3f, by + 10f, 6f, 6f, Color.RED) // 눈
            if (e.state == EState.WINDUP) {   // 공격 예고 (기획서 14장)
                val reach = if (e.type == EType.BOSS && e.pattern == 0) e.type.range * 1.2f else e.type.range
                val zx = if (e.facing > 0) e.x else e.x - reach
                if (e.pattern == 2) txt(c, "탄막!", e.x, by - 18f, 16f, Color.RED, Paint.Align.CENTER, true)
                else {
                    val w = if (e.pattern == 1) 300f else reach
                    val zx2 = if (e.facing > 0) e.x else e.x - w
                    rect(c, zx2, GROUND - 14f, w, 14f, Color.argb(110, 255, 40, 40))
                    txt(c, if (e.pattern == 1) "돌진!" else "!", e.x, by - 18f, 20f, Color.RED, Paint.Align.CENTER, true)
                }
            }
            val ratio = e.hp / e.maxHp
            bar(c, e.x - e.type.w / 2, by - 10f, e.type.w, 5f, ratio, Color.rgb(220, 60, 60))
            if (e.stagger > 0f) txt(c, "★", e.x, by - 24f, 14f, Color.YELLOW, Paint.Align.CENTER)
        }

        // 효과 / 투사체
        for (f in cb.fx) rect(c, f.x, f.y, f.w, f.h, f.color)
        for (pr in cb.projs) {
            fp.style = Paint.Style.FILL
            fp.color = if (pr.fromPlayer) Color.rgb(120, 220, 255) else Color.rgb(255, 80, 80)
            c.drawCircle(pr.x, GROUND - pr.z - 6f, 9f, fp)
        }

        // 플레이어
        val blink = p.invuln > 0f && ((cb.time * 20f).toInt() % 2 == 0)
        val schoolCol = when (p.kit.school) { School.SWORD -> Color.rgb(70, 120, 200); School.BLADE -> Color.rgb(190, 110, 50); School.FIST -> Color.rgb(60, 150, 90) }
        if (!blink) {
            rect(c, p.x - 13f, GROUND - p.z - 54f, 26f, 54f, if (p.blocking) Color.rgb(230, 210, 90) else schoolCol)
            rect(c, p.x + p.face * 6f - 3f, GROUND - p.z - 44f, 6f, 6f, Color.WHITE)
            fp.style = Paint.Style.STROKE; fp.strokeWidth = 3f; fp.color = Color.rgb(230, 230, 240)
            val wl = when (p.kit.school) { School.SWORD -> 34f; School.BLADE -> 30f; School.FIST -> 12f }
            c.drawLine(p.x + p.face * 14f, GROUND - p.z - 30f, p.x + p.face * (14f + wl), GROUND - p.z - 40f, fp)
        }
        if (p.talisman > 0f) {
            val ratio = 1f - p.talisman / 1.8f
            bar(c, p.x - 25f, GROUND - p.z - 72f, 50f, 6f, ratio, Color.rgb(255, 230, 120))
        }
        for (t in cb.texts) txt(c, t.text, t.x, t.y, 15f, t.color, Paint.Align.CENTER, true)
        c.restore()

        // HUD
        bar(c, 14f, 12f, 160f, 10f, p.hp / p.maxHp, Color.rgb(210, 50, 50))
        txt(c, "체력 ${p.hp.toInt()}", 180f, 21f, 11f, Color.DKGRAY)
        bar(c, 14f, 26f, 160f, 7f, p.ne / p.maxNe, Color.rgb(70, 130, 230))
        txt(c, "내공", 180f, 33f, 10f, Color.DKGRAY)
        bar(c, 14f, 37f, 160f, 7f, p.st / p.maxSt, Color.rgb(80, 190, 110))
        txt(c, "기력", 180f, 44f, 10f, Color.DKGRAY)
        bar(c, 14f, 48f, 160f, 7f, p.qi / 100f, Color.rgb(235, 190, 50))
        txt(c, if (p.qi >= 100f) "기세 MAX" else "기세", 180f, 55f, 10f, Color.DKGRAY)
        txt(c, "${r.grade.label}  구역 ${r.roomNo}/${r.totalRooms}  마석 ${(r.maseok + cb.maseok).toInt()}",
            vw / 2, 18f, 13f, Color.rgb(40, 30, 20), Paint.Align.CENTER, true)
        val left = cb.enemies.count { it.alive }
        if (left > 0) txt(c, "남은 적 $left", vw / 2, 34f, 12f, Color.DKGRAY, Paint.Align.CENTER)
        else txt(c, "구역 정리 완료", vw / 2, 34f, 13f, Color.rgb(20, 110, 40), Paint.Align.CENTER, true)

        if (r.bannerT > 0f) {
            val lines = r.banner.split("\n")
            var y = 120f
            for (l in lines) { txt(c, l, vw / 2, y, if (y == 120f) 22f else 14f, Color.argb((min(1f, r.bannerT) * 255).toInt(), 30, 20, 10), Paint.Align.CENTER, true); y += 26f }
        }

        // 조작 버튼
        for (b in combatButtons()) {
            var enabled = true
            var cdText = ""
            when (b.id) {
                4 -> { val s = p.kit.skill1; if (p.cd[1] > 0f) { enabled = false; cdText = "%.1f".format(p.cd[1]) } else if (p.ne < s.cost) enabled = false }
                5 -> { val s = p.kit.skill2; if (p.cd[2] > 0f) { enabled = false; cdText = "%.1f".format(p.cd[2]) } else if (p.ne < s.cost) enabled = false }
                6 -> enabled = p.qi >= 100f
                8 -> enabled = p.st >= 25f
            }
            val pressed = held.values.contains(b.id)
            fp.style = Paint.Style.FILL
            fp.color = if (pressed) Color.argb(200, 255, 230, 150)
            else if (b.id == 9) Color.argb(170, 90, 60, 20)
            else if (enabled) Color.argb(150, 40, 34, 28) else Color.argb(90, 40, 40, 40)
            c.drawCircle(b.cx, b.cy, b.r, fp)
            fp.style = Paint.Style.STROKE; fp.strokeWidth = 2f; fp.color = Color.argb(200, 220, 190, 130)
            c.drawCircle(b.cx, b.cy, b.r, fp)
            val label = when (b.id) { 4 -> p.kit.skill1.name; 5 -> p.kit.skill2.name; 6 -> p.kit.ultimate.name; 3 -> p.kit.basic.name; else -> b.label }
            txt(c, if (cdText.isNotEmpty()) cdText else label, b.cx, b.cy + 5f, if (label.length > 3) 11f else 13f,
                if (enabled || b.id == 9) Color.WHITE else Color.GRAY, Paint.Align.CENTER, true)
        }
    }

    // ------------------------------------------------------------------ 터치 입력
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                onDown(e.getPointerId(i), e.getX(i) / sc, e.getY(i) / sc)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                onUp(e.getPointerId(i), e.getX(i) / sc, e.getY(i) / sc)
            }
            MotionEvent.ACTION_MOVE -> if (scr == Scr.COMBAT) {
                for (i in 0 until e.pointerCount) {
                    val pid = e.getPointerId(i)
                    val cur = held[pid] ?: continue
                    if (cur in 0..2) {
                        val h = hitCombat(e.getX(i) / sc, e.getY(i) / sc)
                        if (h in 0..2) held[pid] = h else held.remove(pid)
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> held.clear()
        }
        return true
    }

    private fun onDown(pid: Int, x: Float, y: Float) {
        if (scr != Scr.COMBAT) return
        val id = hitCombat(x, y)
        if (id < 0) return
        held[pid] = id
        val cb = run?.combat ?: return
        when (id) {
            3 -> cb.pressAttack()
            4 -> cb.pressSkill(1)
            5 -> cb.pressSkill(2)
            6 -> cb.pressUltimate()
            7 -> cb.pressJump()
            8 -> cb.pressDodge()
            9 -> cb.pressTalisman()
        }
    }

    private fun onUp(pid: Int, x: Float, y: Float) {
        if (scr == Scr.COMBAT) { held.remove(pid); return }
        for (b in btns.toList()) {
            if (b.r.contains(x, y)) { b.act(); persistIfNeeded(); break }
        }
    }

    private fun persistIfNeeded() { /* 각 동작에서 필요 시 저장 */ }
}
